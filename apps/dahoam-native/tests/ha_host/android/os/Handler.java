package android.os;
import java.util.*;
/** Deterministic main-loop clock; network IO still uses the real OkHttp worker. */
public class Handler {
    static long now;
    static final List<Task> tasks=new ArrayList<>();
    static class Task {
        Handler owner;
        Runnable run;
        long due;
        Task(Handler h, Runnable r, long d) {
            owner=h;
            run=r;
            due=d;
        }
    }

    public Handler(Looper l) {}

    public boolean post(Runnable r) {
        return postDelayed(r, 0);
    }

    public boolean postDelayed(Runnable r, long delay) {
        synchronized (tasks) {
            tasks.add(new Task(this, r, now+delay));
        }
        return true;
    }

    public void removeCallbacks(Runnable r) {
        synchronized (tasks) {
            tasks.removeIf(t->t.owner==this&&t.run==r);
        }
    }

    public void removeCallbacksAndMessages(Object o) {
        synchronized (tasks) {
            tasks.removeIf(t->t.owner==this);
        }
    }

    public static void advance(long ms) {
        synchronized (tasks) {
            now+=ms;
        }
        drain();
    }

    public static void drain() {
        while (true) {
            Task next;
            synchronized (tasks) {
                next=tasks.stream().filter(t->t.due<=now).min(Comparator.comparingLong(t->t.due)).orElse(null);
                if (next==null) return;
                tasks.remove(next);
            }
            next.run.run();
        }
    }
}
