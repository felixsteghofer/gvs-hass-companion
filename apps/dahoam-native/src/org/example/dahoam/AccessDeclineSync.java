package org.example.dahoam;

import android.content.Context;
import android.os.SystemClock;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Only explicit local rejection of the configured reader cancels its ringing group. */
final class AccessDeclineSync {
    private final Context context;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean();
    private volatile boolean closed;
    AccessDeclineSync(Context c) {
        context=c.getApplicationContext();
    }

    void rejected(String peer, BooleanSupplier sameCall) {
        if (closed||SipService.test(context)||!busy.compareAndSet(false, true)) return;
        final long at=SystemClock.elapsedRealtime();
        try {
            worker.execute(()->{
                try {
                    AccessCallPrefs p=new AccessCallStore(context).load();
                    if (!p.syncDeclineFor(peer)) return;
                    AccessCallController.status=new AccessCallClient(p)
                            .cancel(()->!closed&&sameCall.getAsBoolean()&&!SipService.test(context)&&SystemClock.elapsedRealtime()-at<2000
                            &&unchanged(p));
                } catch (javax.net.ssl.SSLException error) {
                    AccessCallController.status="G3-Klingeln konnte nicht beendet werden · TLS prüfen";
                } catch (Exception error) {
                    AccessCallController.status="G3-Klingeln konnte nicht beendet werden · Access-Verbindung prüfen";
                } finally {
                    busy.set(false);
                }
            });
        } catch (RejectedExecutionException stopped) {
            busy.set(false);
        }
    }

    private boolean unchanged(AccessCallPrefs p) {
        try {
            AccessCallPrefs n=new AccessCallStore(context).load();
            return n.syncDecline&&n.server.equals(p.server)&&n.reader.equals(p.reader)&&n.sipPeer.equals(p.sipPeer)&&n.token.equals(p.token)
                    &&n.certificate.equals(p.certificate);
        } catch (Exception invalid) {
            return false;
        }
    }

    void close() {
        closed=true;
        worker.shutdownNow();
    }
}
