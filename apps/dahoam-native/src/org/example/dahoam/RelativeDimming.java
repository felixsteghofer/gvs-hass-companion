package org.example.dahoam;
import java.util.*;

/** A bounded relative pulse. Its owner serializes calls and scheduled callbacks. */
final class RelativeDimming {
    interface Output {
        void send(String uid, String value) throws Exception;
    }

    interface Scheduler {
        void after(int milliseconds, Runnable action);
    }

    private final Output output;
    private final Scheduler scheduler;
    private final Map<String, Object> active=new HashMap<>();
    RelativeDimming(Output output, Scheduler scheduler) {
        this.output=output;
        this.scheduler=scheduler;
    }

    boolean pulse(String uid, boolean brighter) {
        if (active.containsKey(uid)) return false;
        Object token=new Object();
        active.put(uid, token);
        try {
            output.send(uid, brighter?"0":"2");
            scheduler.after(250, ()->stop(uid, token));
            return true;
        }
        catch (Exception failed) {
            stop(uid, token);
            return false;
        }
    }

    private void stop(String uid, Object token) {
        if (active.get(uid)!=token) return;
        try {
            output.send(uid, "1");
        } catch (Exception ignored) {
            Logs.ignored("RelativeDimming.stop", ignored);
        } finally {
            active.remove(uid);
        }
    }

    void cancel() {
        for (String uid:new ArrayList<>(active.keySet())) stop(uid, active.get(uid));
    }

    boolean busy(String uid) {
        return active.containsKey(uid);
    }
}
