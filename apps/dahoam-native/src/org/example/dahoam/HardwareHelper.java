package org.example.dahoam;

import android.net.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Explicitly provisioned root broker. No boot installation, shell API or configurable device paths. */
public final class HardwareHelper {
    private static final File MAINTENANCE=new File("/data/local/dahoam-installer/maintenance");
    private static final String VENDOR="com.gvs.touchpanel", APP="org.example.dahoam";
    // Root-only installer folder: /data/local/tmp is writable by the ADB shell user, and the
    // watchdog below evaluates this file in a root shell.
    private static final File HEARTBEAT=new File("/data/local/dahoam-installer/dahoam-hardware-heartbeat");
    /** The heartbeat stops (and the watchdog recovers) only if the safety loop stalls this long. */
    private static final long SAFETY_STALL_MS=60000;
    /** Package manager operations on this RK3326 can take several seconds. */
    private static final int PM_TIMEOUT_S=10, AM_TIMEOUT_S=5, DEFAULT_TIMEOUT_S=3;
    private static void heartbeat() throws IOException {
        File next=new File(HEARTBEAT.getPath()+".new");
        try (FileOutputStream out=new FileOutputStream(next)) {
            out.write((SystemClock.elapsedRealtime()/1000+"\n").getBytes(StandardCharsets.US_ASCII));
        }
        if (!next.renameTo(HEARTBEAT)) throw new IOException("Watchdog heartbeat failed");
    }

    static int timeoutSeconds(String... command) {
        if (command.length>0&&command[0].equals("pm")) return PM_TIMEOUT_S;
        if (command.length>0&&command[0].equals("am")) return AM_TIMEOUT_S;
        return DEFAULT_TIMEOUT_S;
    }

    private static void run(String... command) throws IOException {
        java.lang.Process p=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
        try {
            if (!p.waitFor(timeoutSeconds(command), TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("System command timed out");
            }
            if (p.exitValue()!=0) throw new IOException("System command failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    private static BacklightLease.Port backlight() {
        return new BacklightLease.Port() {
            public int read() throws IOException {
                try (BufferedReader in=new BufferedReader(new FileReader(BacklightHelper.NODE))) {
                    return Integer.parseInt(in.readLine().trim());
                }
            }
            public void write(int value) throws IOException {
                try (FileOutputStream out=new FileOutputStream(BacklightHelper.NODE)) {
                    out.write((value+"\n").getBytes(StandardCharsets.US_ASCII));
                }
            }
        };
    }

    private static String systemZone() throws Exception {
        return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "persist.sys.timezone");
    }

    private static boolean automaticZone() throws Exception {
        java.lang.Process process=new ProcessBuilder("/system/bin/settings", "get", "global", "auto_time_zone")
                .redirectError(new File("/dev/null")).start();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Time settings unavailable");
            }
            try (BufferedReader reader=new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII))) {
                String value=reader.readLine();
                if (process.exitValue()!=0||!("0".equals(value)||"1".equals(value))) throw new IOException("Time settings unavailable");
                return "1".equals(value);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw error;
        }
    }

    private static String timeZone(String id, boolean allowed) {
        return TimeZonePolicy.apply(id, allowed, new TimeZonePolicy.Port() {
            public String zone() throws Exception {
                return systemZone();
            }
            public boolean automatic() throws Exception {
                return automaticZone();
            }
            public void automatic(boolean value) throws Exception {
                run("/system/bin/settings", "put", "global", "auto_time_zone", value?"1":"0");
            }
            public void zone(String zone) throws Exception {
                android.os.IBinder binder=(android.os.IBinder) Class.forName("android.os.ServiceManager")
                        .getMethod("getService", String.class).invoke(null, "alarm");
                Class<?> api=Class.forName("android.app.IAlarmManager");
                Object service=Class.forName("android.app.IAlarmManager$Stub").getMethod("asInterface", android.os.IBinder.class)
                        .invoke(null, binder);
                api.getMethod("setTimeZone", String.class).invoke(service, zone);
            }
        });
    }

    public static void main(String[] args) throws Exception {
        if (android.os.Process.myUid()!=0||!Build.MODEL.equals("rk3326_32bit_GE2218")
                ||(args.length!=2&&args.length!=3)) throw new SecurityException("Explicit root S7 provisioning required");
        int uid=Integer.parseInt(args[0]);
        String restore=args[1];
        if (uid<10000
                ||!(restore.equals("default-state")||restore.equals("enable"))) throw new SecurityException("Invalid owner identity/state");
        final long deadline=args.length==3?Long.parseLong(args[2]):Long.MAX_VALUE;
        if (deadline<=SystemClock.elapsedRealtime()) throw new SecurityException("Expired session");
        if (MAINTENANCE.exists()||HardwarePolicy.disabled(HardwarePolicy.PANEL_FILES)) {
            run("pm", restore, "--user", "0", VENDOR);
            return;
        }
        BacklightLease light=new BacklightLease(backlight(), uid, Long.MAX_VALUE);
        // Binding first prevents a second broker from starting another recovery watchdog.
        try (LocalServerSocket server=new LocalServerSocket(HardwareClient.SOCKET)) {
            HardwareLease lease=new HardwareLease(uid, new HardwareLease.Port() {
                public void isolate() throws IOException {
                    run("pm", "disable-user", "--user", "0", VENDOR);
                    run("am", "force-stop", VENDOR);
                    java.lang.Process probe=new ProcessBuilder("pidof", VENDOR).start();
                    try {
                        if (!probe.waitFor(1, TimeUnit.SECONDS)||probe.exitValue()==0) throw new IOException("GVS still running");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException(e);
                    }
                }
                public void stopOwner() throws IOException {
                    // Failure is a durable rollback, not a launch of GVS under a still-custom Home.
                    HardwarePolicy.disable(HardwarePolicy.PANEL_FILES);
                    try {
                        android.system.Os.chown(new File(HardwarePolicy.PANEL_FILES, HardwarePolicy.MARKER).getPath(), uid, uid);
                    } catch (android.system.ErrnoException e) {
                        throw new IOException(e);
                    }
                    run("am", "force-stop", APP);
                }
                public void restore(boolean launch) throws IOException {
                    light.restore();
                    run("pm", restore, "--user", "0", VENDOR);
                    if (launch) {
                        run("cmd", "package", "set-home-activity", "--user", "0", VENDOR+"/.base.activity.SplashActivity");
                        run("monkey", "-p", VENDOR, "-c", "android.intent.category.LAUNCHER", "1");
                    }
                }
            });
            // Independent recovery also covers kill -9, helper crashes and a stuck broker.
            // No claim is allowed until this watchdog has been started successfully.
            File folder=HEARTBEAT.getParentFile();
            if (!folder.isDirectory()&&!folder.mkdirs()) throw new IOException("Watchdog folder unavailable");
            heartbeat();
            String pid=String.valueOf(android.os.Process.myPid());
            // Only digits are ever evaluated arithmetically; anything else counts as a missed beat.
            String recovery="while kill -0 "+pid+" 2>/dev/null; do sleep 2; now=$(cut -d. -f1 /proc/uptime); last=$(cat "+HEARTBEAT+" 2>/dev/null); case \"$last\" in ''|*[!0-9]*) break ;; esac; [ $((now-last)) -gt 20 ] && break; done; kill -9 "+pid+" 2>/dev/null; touch "+HardwarePolicy.PANEL_FILES+"/"+HardwarePolicy.MARKER+"; chown "+uid+":"+uid+" "+HardwarePolicy.PANEL_FILES+"/"+HardwarePolicy.MARKER+"; until am force-stop "+APP+"; do sleep 1; done; echo 0 > "+BacklightHelper.NODE+"; until pm "+restore+" --user 0 "+VENDOR+"; do sleep 1; done; cmd package set-home-activity --user 0 "+VENDOR+"/.base.activity.SplashActivity; monkey -p "+VENDOR+" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1";
            new ProcessBuilder("/system/bin/sh", "-c", recovery).redirectInput(new File("/dev/null")).redirectOutput(new File("/dev/null"))
                    .redirectError(new File("/dev/null")).start();
            // The heartbeat has its own thread: a bounded lease operation (isolation plus a
            // GVS re-enable can take ~25 s) must not look like a dead broker to the watchdog.
            final java.util.concurrent.atomic.AtomicLong safetyAt=new java.util.concurrent.atomic.AtomicLong(SystemClock.elapsedRealtime());
            Thread beat=new Thread(()->{
                try {
                    while (SystemClock.elapsedRealtime()-safetyAt.get()<SAFETY_STALL_MS) {
                        heartbeat();
                        Thread.sleep(1000);
                    }
                } catch (Exception error) {
                    // Falls through: without beats the independent watchdog recovers GVS.
                }
                System.exit(1);
            }, "hardware-heartbeat");
            beat.setDaemon(true);
            beat.start();
            Thread safety=new Thread(()->{
                while (true) {
                    try {
                        safetyAt.set(SystemClock.elapsedRealtime());
                        if (MAINTENANCE.exists()||SystemClock.elapsedRealtime()>=deadline) {
                            lease.recover();
                            server.close();
                            System.exit(0);
                        }
                        lease.tick(SystemClock.elapsedRealtime());
                        light.tick(SystemClock.elapsedRealtime());
                        Thread.sleep(250);
                    } catch (Exception error) {
                        try {
                            lease.recover();
                        } catch (IOException ignored) {
                            Logs.ignored("HardwareHelper.restore", ignored);
                        }
                        try {
                            server.close();
                        } catch (IOException ignored) {
                            Logs.ignored("HardwareHelper.restore", ignored);
                        }
                        System.exit(1);
                    }
                }
            }, "hardware-recovery");
            safety.start();
            while (true) {
                try (LocalSocket socket=server.accept()) {
                    int peer=socket.getPeerCredentials().getUid();
                    if (peer!=uid) {
                        // Reject foreign apps before reading: they must not occupy this
                        // single-threaded loop for the read timeout and starve lease renewals.
                        socket.getOutputStream().write("DENIED\n".getBytes(StandardCharsets.US_ASCII));
                        continue;
                    }
                    socket.setSoTimeout(500);
                    String command=BacklightHelper.line(socket.getInputStream(), 96);
                    String result;
                    if (command.equals("protocol")) result="2";
                    else if (command.startsWith("time-zone:")) result=timeZone(command.substring(10),
                            lease.owned(SystemClock.elapsedRealtime())&&!HardwarePolicy.disabled(HardwarePolicy.PANEL_FILES)
                            &&!new File(HardwarePolicy.PANEL_FILES, "interaction-test").exists());
                    else if (HardwarePolicy.disabled(HardwarePolicy.PANEL_FILES)
                            &&(command.startsWith("acquire:")||command.startsWith("hold:"))) result="DISABLED";
                    else if (command.equals("off")||command.equals("on")||command.equals("light-status")
                            ||command.equals("light-hold")) result=lease.owned(SystemClock.elapsedRealtime())?light.command(peer,
                            command.equals("light-status")?"status":command.equals("light-hold")?"hold":command,
                            SystemClock.elapsedRealtime()):"IDLE";
                    else {
                        boolean previouslyOwned=lease.owned(SystemClock.elapsedRealtime());
                        result=lease.command(peer, command, SystemClock.elapsedRealtime());
                        // GVS has now stopped. Its screensaver may have left bl_power off.
                        if (result.equals("OWNED")&&command.startsWith("acquire:")&&!previouslyOwned) light.restore();
                        // Package-manager isolation can take seconds. Start the full renewal window at grant.
                        if (result.equals("OWNED")&&command.startsWith("acquire:")) result=lease.command(peer,
                                "hold:"+command.substring(8), SystemClock.elapsedRealtime());
                    }
                    socket.getOutputStream().write((result+"\n").getBytes(StandardCharsets.US_ASCII));
                } catch (IOException error) {
                    lease.tick(SystemClock.elapsedRealtime());
                }
            }
        }
    }
}
