package org.example.dahoam;

/** One acknowledged step at a time; release/error invalidates every late repeat. */
final class PressRepeat {
    interface Scheduler {
        void after(int delay, Runnable action);
        void remove(Runnable action);
    }

    interface Reply {
        void done(boolean success);
    }

    interface Sender {
        void send(Reply reply);
    }

    private final Scheduler scheduler;
    private final Sender sender;
    private boolean held, inFlight;
    private int generation;
    private final Runnable next=()->{
        if (held&&!inFlight) send(generation);
    };
    PressRepeat(Scheduler scheduler, Sender sender) {
        this.scheduler=scheduler;
        this.sender=sender;
    }

    boolean start() {
        if (held||inFlight) return false;
        held=true;
        send(++generation);
        return true;
    }

    private void send(int token) {
        inFlight=true;
        final boolean[] replied={false};
        sender.send(success->{
            if (replied[0]) return;
            replied[0]=true;
            inFlight=false;
            if (token!=generation||!held) return;
            if (!success) {
                stop();
                return;
            }
            scheduler.after(150, next);
        });
    }

    void stop() {
        held=false;
        generation++;
        scheduler.remove(next);
    }

    boolean held() {
        return held;
    }
}
