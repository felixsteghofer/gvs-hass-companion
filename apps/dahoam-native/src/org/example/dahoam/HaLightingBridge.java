package org.example.dahoam;
import org.json.*;
import android.os.*;
import java.util.function.BooleanSupplier;

/** Main-thread bridge using the existing authenticated dashboard socket, independent of audio. */
final class HaLightingBridge implements Ha.LedListener {
    interface Host {
        boolean test();
        boolean resumed();
        void save(JSONObject prefs) throws Exception;
    }

    private final Ha ha;
    private final RotaryInput input;
    private final Host host;
    private final Handler handler=new Handler(Looper.getMainLooper());
    final HaLightingModel model;
    private int pendingId;
    private long deadline;
    private boolean[] affected;
    private long[] revisions;
    private BooleanSupplier valid=()->false;
    private boolean closed;
    HaLightingBridge(Ha ha, RotaryInput input, Host host, JSONObject prefs) throws Exception {
        this.ha=ha;
        this.input=input;
        this.host=host;
        model=new HaLightingModel(prefs);
        input.remoteLighting(model);
        ha.leds(this);
        handler.post(tick);
    }

    private final Runnable tick=new Runnable() {
        public void run() {
            if (closed) return;
            if (pendingId!=0) {
                boolean error=!valid.getAsBoolean()||!host.resumed()||host.test()||!input.ledReady()
                        ||SystemClock.elapsedRealtime()>deadline;
                if (error||input.ledAccepted(affected, revisions)) {
                    int id=pendingId;
                    pendingId=0;
                    report(id, error);
                }
            } else report(0, false);
            handler.postDelayed(this, pendingId==0?1000:100);
        }
    };
    private long lastReport;
    private void report(int id, boolean error) {
        if (!ha.ledsReady()) return;
        long now=SystemClock.elapsedRealtime();
        if (id==0&&now-lastReport<3000) return;
        lastReport=now;
        try {
            JSONObject report=new JSONObject().put("ready", host.resumed()&&input.ledReady()).put("test_mode", host.test())
                    .put("error", input.lightingReport().optBoolean("blocked")).put("lights", input.ledStates())
                    .put("command_error", error);
            if (id>0) report.put("command_id", id);
            ha.ledsStatus(report);
        } catch (Exception ignored) {
            Logs.ignored("HaLightingBridge.report", ignored);
        }
    }

    public void command(JSONObject event, BooleanSupplier current) {
        int id=event.optInt("command_id", 0);
        if (id<1) return;
        if (pendingId!=0||!current.getAsBoolean()||!host.resumed()||host.test()||!input.ledReady()) {
            report(id, true);
            return;
        }
        try {
            if (!event.optString("kind").equals("led_command")) throw new JSONException("Unexpected command");
            HaLightingModel candidate=new HaLightingModel(model.json());
            candidate.command(event, input.lightingBaseline(), SystemClock.elapsedRealtime());
            JSONObject saved=candidate.json();
            if (!current.getAsBoolean()||host.test()) throw new IllegalStateException();
            host.save(saved);
            model.command(event, input.lightingBaseline(), SystemClock.elapsedRealtime());
            affected=HaLightingModel.affected(event.getString("light_id"));
            revisions=model.revisions();
            pendingId=id;
            deadline=SystemClock.elapsedRealtime()+8000;
            valid=current;
            handler.removeCallbacks(tick);
            handler.post(tick);
        } catch (Exception error) {
            report(id, true);
        }
    }

    public void disconnected() {
        pendingId=0;
        valid=()->false;
    }

    void close() {
        closed=true;
        pendingId=0;
        handler.removeCallbacksAndMessages(null);
    }
}
