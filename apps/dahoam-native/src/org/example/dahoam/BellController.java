package org.example.dahoam;
import android.content.Context;
import android.os.*;
import java.io.File;
import java.util.function.Supplier;
import org.json.*;

/** Consumes individual UART indications, never cached state or HA state changes. */
final class BellController {
    private final Context context;
    private final Supplier<Config> config;
    private final Supplier<Knx> knx;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final BellTrigger trigger=new BellTrigger();
    private volatile BellPrefs prefs;
    private long count;
    private final AccessCallController access;
    BellController(Context c, Supplier<Config> config, Supplier<Knx> knx) {
        context=c;
        this.config=config;
        this.knx=knx;
        access=new AccessCallController(c);
        reload();
    }

    synchronized void reload() {
        access.reload();
        try {
            prefs=AudioReceiverService.bell(context);
        } catch (Exception missing) {
            try {
                prefs=new BellPrefs(null);
            } catch (Exception impossible) {
                Logs.ignored("BellController.reload", impossible);
            }
        }
        trigger.reset();
    }

    synchronized void reset() {
        trigger.reset();
    }

    synchronized void feedback(String uid, int frame, String value, boolean initialSync) {
        BellPrefs p=prefs;
        Knx k=knx.get();
        if (p==null||!uid.equals(p.uid)) return;
        boolean route=p.matches(config.get().data.optJSONObject("knx_channels"), k.metadata(uid)),
                file=new File(context.getFilesDir(), p.file).isFile();
        android.util.Log.i("DahoamBell",
                "frame="+frame+" value="+value+" initial="+initialSync+" enabled="+p.enabled+" route="+route+" file="+file+" live="+k.live());
        if (!route||!(p.enabled&&file||access.enabled())) return;
        if (!trigger.accept(frame, value, initialSync, k.live(), SystemClock.elapsedRealtime())) return;
        long event=++count;
        boolean test=k.interactionTest;
        ui.post(()->{
            if (prefs!=p||!k.live()||!p.matches(config.get().data.optJSONObject("knx_channels"), k.metadata(uid))) return;
            try {
                new Store(context)
                        .write("bell-event.json", new JSONObject().put("count", event).put("uid", uid).put("address", p.address)
                        .put("frame", frame).put("value", value).put("suppressed", test||k.interactionTest)
                        .put("elapsed", SystemClock.elapsedRealtime()));
            } catch (Exception ignored) {
                Logs.ignored("BellController.feedback", ignored);
            }
            if (!test&&!k.interactionTest) {
                if (p.enabled&&file) AudioReceiverService.ring(context, p.fingerprint);
                access.trigger(()->prefs==p&&k.live()&&!k.interactionTest
                        &&p.matches(config.get().data.optJSONObject("knx_channels"), k.metadata(uid)));
            }
        });
    }

    void close() {
        access.close();
    }
}
