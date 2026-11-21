package org.example.dahoam;
import android.os.*;
import org.json.*;
import java.util.*;

/** Capture assignments on press; navigation, dialogs or pause revoke held input. */
final class ButtonController {
    static final class Capture {
        final String scope, shortRoute, longRoute;
        final JSONObject shortAction, longAction;
        Capture(String scope, JSONObject shortAction, String shortRoute, JSONObject longAction, String longRoute) {
            this.scope=scope;
            this.shortAction=shortAction;
            this.shortRoute=shortRoute;
            this.longAction=longAction;
            this.longRoute=longRoute;
        }
    }

    interface Host {
        Capture capture(int number);
        void fire(Capture capture, boolean hold);
    }

    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Host host;
    private final ButtonPress model=new ButtonPress();
    private final Capture[] captures=new Capture[4];
    private final Runnable[] timers=new Runnable[4];
    ButtonController(Host host) {
        this.host=host;
        for (int i=0;i<4;i++) timers[i]=new Runnable() {
            public void run() {
                events(model.advance(SystemClock.elapsedRealtime()));
            }
        };
    }

    void frame(Protocol.Frame frame) {
        events(model.accept(frame, SystemClock.elapsedRealtime()));
    }

    private void events(List<ButtonPress.Event> events) {
        for (ButtonPress.Event event:events) {
            int i=event.number-1;
            if (event.kind==ButtonPress.DOWN) {
                captures[i]=host.capture(event.number);
                handler.removeCallbacks(timers[i]);
                handler.postDelayed(timers[i], 500);
            } else if (event.kind==ButtonPress.UP) {
                handler.removeCallbacks(timers[i]);
                captures[i]=null;
            } else {
                Capture capture=captures[i];
                if (capture!=null) host.fire(capture, event.kind==ButtonPress.LONG);
            }
        }
    }

    void cancel() {
        for (Runnable timer:timers) handler.removeCallbacks(timer);
        model.clear();
        Arrays.fill(captures, null);
    }
}
