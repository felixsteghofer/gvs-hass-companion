package org.example.dahoam;
import java.util.*;

/** App timer owns long press. MCU long notifications never produce a second action. */
final class ButtonPress {
    static final int DOWN=0, SHORT=1, LONG=2, UP=3;
    static final class Event {
        final int number, kind;
        Event(int number, int kind) {
            this.number=number;
            this.kind=kind;
        }
    }

    private final boolean[] down=new boolean[4], longFired=new boolean[4];
    private final long[] since=new long[4];
    List<Event> advance(long now) {
        List<Event> out=new ArrayList<>();
        for (int i=0;i<4;i++) if (down[i]&&!longFired[i]&&now-since[i]>=500) {
            longFired[i]=true;
            out.add(new Event(i+1, LONG));
        }
        return out;
    }

    List<Event> accept(Protocol.Frame frame, long now) {
        List<Event> out=advance(now);
        if (!frame.command.equals("octrl")||!"1".equals(frame.values.get("ofun"))) return out;
        String uid=frame.values.get("uid"), raw=frame.values.get("a01");
        if (uid==null||!uid.matches("1\\.[1-4]")) return out;
        int i=uid.charAt(2)-'1';
        if ("1".equals(raw)) {
            if (!down[i]) {
                down[i]=true;
                longFired[i]=false;
                since[i]=now;
                out.add(new Event(i+1, DOWN));
            }
        } else if (("2".equals(raw)||"4".equals(raw))&&down[i]) {
            if (!longFired[i]) out.add(new Event(i+1, SHORT));
            down[i]=false;
            longFired[i]=false;
            out.add(new Event(i+1, UP));
        }
        return out;
    }

    void clear() {
        Arrays.fill(down, false);
        Arrays.fill(longFired, false);
        Arrays.fill(since, 0);
    }
}
