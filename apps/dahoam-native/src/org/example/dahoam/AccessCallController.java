package org.example.dahoam;

import android.content.Context;
import android.os.SystemClock;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Dispatches only the current live press, never queued calls after reconnection. */
final class AccessCallController {
    static volatile String status="Noch kein Access-Aufruf";
    private final Context context;
    private final AccessCallGate gate=new AccessCallGate();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile AccessCallPrefs prefs;
    private volatile boolean closed;
    AccessCallController(Context c) {
        context=c.getApplicationContext();
        reload();
    }

    void reload() {
        try {
            prefs=new AccessCallStore(context).load();
        } catch (Exception error) {
            prefs=null;
            status="Access-Einstellungen können nicht entschlüsselt werden";
        }
    }

    boolean enabled() {
        AccessCallPrefs p=prefs;
        return p!=null&&p.enabled;
    }

    void trigger(BooleanSupplier live) {
        AccessCallPrefs p=prefs;
        if (p==null||!p.enabled||closed||!live.getAsBoolean()) return;
        if (SipService.test(context)) {
            status="Testmodus · Access-Anruf unterdrückt";
            return;
        }
        SipService sip=SipService.instance;
        if (sip!=null&&!sip.key().isEmpty()) {
            status="SIP-Anruf bereits aktiv";
            return;
        }
        if (!gate.acquire(SystemClock.elapsedRealtime(), p.cooldown)) return;
        try {
            worker.execute(()->{
                try {
                    status=new AccessCallClient(p)
                            .execute(true, ()->!closed&&prefs==p&&!SipService.test(context)&&live.getAsBoolean()
                            &&(SipService.instance==null||SipService.instance.key().isEmpty()));
                } catch (javax.net.ssl.SSLException error) {
                    status="TLS-Zertifikat nicht bestätigt (Access-Einstellungen prüfen)";
                } catch (Exception error) {
                    status="Access nicht erreichbar · kein automatischer Wiederholungsversuch";
                } finally {
                    gate.release();
                }
            });
        } catch (RejectedExecutionException stopped) {
            gate.release();
        }
    }

    void close() {
        closed=true;
        prefs=null;
        worker.shutdownNow();
    }
}
