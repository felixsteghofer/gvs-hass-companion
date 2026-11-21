package org.example.dahoam;
import java.util.*;
final class PressRepeatTest {
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    static void run() {
        List<Runnable> work=new ArrayList<>();
        List<PressRepeat.Reply> replies=new ArrayList<>();
        PressRepeat repeat=new PressRepeat(new PressRepeat.Scheduler() {
            public void after(int delay, Runnable r) {
                check(delay==150, "Repeat spacing");
                work.add(r);
            }
            public void remove(Runnable r) {
                work.remove(r);
            }
        }, reply->replies.add(reply));
        check(repeat.start()&&replies.size()==1, "Press begins one bounded request");
        check(!repeat.start(), "No overlap while held");
        PressRepeat.Reply first=replies.remove(0);
        first.done(true);
        first.done(true);
        check(work.size()==1, "Only successful acknowledgement schedules repeat");
        work.remove(0).run();
        check(replies.size()==1, "Hold repeats");
        repeat.stop();
        check(!repeat.start(), "Release does not overlap an outstanding pulse");
        replies.remove(0).done(true);
        check(work.isEmpty(), "Late ACK cannot restart a released button");
        check(repeat.start(), "Next press works");
        replies.remove(0).done(false);
        check(!repeat.held()&&work.isEmpty(), "Error cancels continuous requests");
        check(repeat.start(), "Recover after error");
        replies.remove(0).done(true);
        repeat.stop();
        check(work.isEmpty(), "Release removes scheduled repeat");
    }
}
