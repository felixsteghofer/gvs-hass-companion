package org.example.dahoam;

import android.net.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** UID-authenticated root broker; neither intent extras nor a stored flag grant ownership. */
final class HardwareClient {
    interface Host {
        void acquired();
        void lost();
        void retry();
    }

    static final String SOCKET="org.example.dahoam.hardware.v1";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Host host;
    private ScheduledExecutorService worker;
    private volatile long until;
    private volatile int generation;
    private volatile boolean granted;
    private String token;
    private long retryAt;
    private volatile long uiAt;
    HardwareClient(Host host) {
        this.host=host;
    }

    boolean owned() {
        return SystemClock.elapsedRealtime()<until;
    }

    private static volatile boolean timeSetting;
    static String command(String value) {
        boolean changing=value.startsWith("time-zone:");
        if (changing) timeSetting=true;
        try (LocalSocket socket=new LocalSocket()) {
            socket.connect(new LocalSocketAddress(SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            socket.setSoTimeout(value.startsWith("acquire:")||value.startsWith("release:")?10000:(changing||timeSetting)?8000:500);
            if (socket.getPeerCredentials().getUid()!=0) return "UNTRUSTED";
            socket.getOutputStream().write((value+"\n").getBytes(StandardCharsets.US_ASCII));
            return BacklightHelper.line(socket.getInputStream());
        } catch (IOException|SecurityException e) {
            return "UNAVAILABLE";
        } finally {
            if (changing) timeSetting=false;
        }
    }

    synchronized void start() {
        if (worker!=null) return;
        token=java.util.UUID.randomUUID().toString().substring(0, 8);
        final String session=token;
        final int gen=++generation;
        retryAt=0;
        uiAt=SystemClock.elapsedRealtime();
        worker=Executors.newSingleThreadScheduledExecutor();
        worker.scheduleWithFixedDelay(()->{
            boolean before=owned();
            String result=SystemClock.elapsedRealtime()-uiAt>4000?"UI_STALLED":!before&&!command("protocol")
                    .equals("2")?"INCOMPATIBLE":command((before?"hold:":"acquire:")+session);
            boolean ok=result.equals("OWNED");
            synchronized (this) {
                if (gen!=generation) return;
                until=ok?SystemClock.elapsedRealtime()+4000:0;
                if (ok) granted=true;
            }
            ui.post(()->{
                if (gen!=generation) return;
                uiAt=SystemClock.elapsedRealtime();
                if (ok&&!before) host.acquired();
                else if (!ok&&before) host.lost();
                if (ok&&SystemClock.elapsedRealtime()>=retryAt) {
                    retryAt=SystemClock.elapsedRealtime()+15000;
                    host.retry();
                }
            });
        }, 0, 2, TimeUnit.SECONDS);
    }

    /** Caller closes both serial transports synchronously before entering this method. */
    synchronized void release(Runnable done) {
        release(done, host::lost);
    }

    synchronized void release(Runnable done, Runnable failed) {
        final String session=token;
        generation++;
        until=0;
        final boolean hadGrant=granted;
        granted=false;
        ScheduledExecutorService old=worker;
        worker=null;
        if (old==null) {
            ui.post(done);
            return;
        }
        old.execute(()->{
            String result=command("release:"+session);
            ui.post(()->{
                if (result.equals("RELEASED")||!hadGrant&&result.equals("UNAVAILABLE")) done.run();
                else failed.run();
            });
        });
        old.shutdown();
    }
}
