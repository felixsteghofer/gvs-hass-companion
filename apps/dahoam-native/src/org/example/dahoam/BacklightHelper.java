package org.example.dahoam;

import android.net.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded root app_process helper. Only the supplied app UID can control this one node. */
public final class BacklightHelper {
    static final String SOCKET="org.example.dahoam.backlight.v1";
    static final String NODE="/sys/class/backlight/backlight/bl_power";
    public static void main(String[] args) throws Exception {
        if (android.os.Process.myUid()!=0||!Build.MODEL.equals("rk3326_32bit_GE2218")
                ||args.length!=2) throw new SecurityException("Authorized root S7 runner required");
        int uid=Integer.parseInt(args[0]);
        long deadline=Long.parseLong(args[1]);
        long remaining=deadline-SystemClock.elapsedRealtime();
        if (uid<10000||remaining<1000||remaining>300000) throw new SecurityException("Invalid bounded app lease");
        BacklightLease lease=new BacklightLease(new BacklightLease.Port() {
            public int read() throws IOException {
                try (BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(NODE), StandardCharsets.US_ASCII))) {
                    try {
                        return Integer.parseInt(in.readLine().trim());
                    } catch (RuntimeException e) {
                        throw new IOException("Invalid backlight value");
                    }
                }
            }
            public void write(int value) throws IOException {
                try (FileOutputStream out=new FileOutputStream(NODE)) {
                    out.write((value+"\n").getBytes(StandardCharsets.US_ASCII));
                }
            }
        }, uid, deadline);
        AtomicBoolean stopped=new AtomicBoolean();
        try (LocalServerSocket server=new LocalServerSocket(SOCKET)) {
            Thread safety=new Thread(()->{
                try {
                    while (SystemClock.elapsedRealtime()<deadline) {
                        lease.tick(SystemClock.elapsedRealtime());
                        Thread.sleep(250);
                    }
                } catch (Exception e) {
                    System.err.println("Helper recovery: "+e.getClass().getSimpleName());
                } finally {
                    stopped.set(true);
                    try {
                        lease.restore();
                    } catch (IOException e) {
                        System.err.println("External recovery required");
                    }
                    try {
                        server.close();
                    } catch (IOException ignored) {
                        Logs.ignored("BacklightHelper.write", ignored);
                    }
                    System.exit(0);
                }
            }, "backlight-safety");
            safety.start();
            System.out.println("READY uid="+uid);
            try {
                while (!stopped.get()&&SystemClock.elapsedRealtime()<deadline) {
                    try (LocalSocket socket=server.accept()) {
                        socket.setSoTimeout(300);
                        int peer=socket.getPeerCredentials().getUid();
                        String command=peer==uid?line(socket.getInputStream()):"";
                        String result=lease.command(peer, command, SystemClock.elapsedRealtime());
                        socket.getOutputStream().write((result+"\n").getBytes(StandardCharsets.US_ASCII));
                    } catch (IOException e) {
                        if (stopped.get()||SystemClock.elapsedRealtime()>=deadline) break;
                        System.err.println("Request failed: "+e.getClass().getSimpleName());
                    }
                }
            } finally {
                lease.restore();
            }
        }
    }

    static String line(InputStream in) throws IOException {
        return line(in, 32);
    }

    static String line(InputStream in, int limit) throws IOException {
        StringBuilder out=new StringBuilder();
        for (int i=0;i<limit;i++) {
            int b=in.read();
            if (b=='\n') return out.toString();
            if (b<32||b>126) throw new IOException("Invalid request");
            out.append((char) b);
        }
        throw new IOException("Request too long");
    }
}
