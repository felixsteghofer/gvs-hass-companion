package org.example.dahoam;

import java.io.IOException;

/** Fixed-purpose authenticated lease; contains no shell execution or configurable paths. */
final class BacklightLease {
    interface Port {
        int read() throws IOException;
        void write(int value) throws IOException;
    }

    private final Port port;
    private final int uid;
    private final long deadline;
    private boolean off;
    private long heldUntil;
    BacklightLease(Port port, int uid, long deadline) throws IOException {
        this.port=port;
        this.uid=uid;
        this.deadline=deadline;
        if (port.read()!=0) throw new IOException("Backlight already externally off");
    }

    synchronized String command(int peer, String command, long now) throws IOException {
        if (peer!=uid) return "DENIED";
        tick(now);
        if (now>=deadline) return "EXPIRED";
        switch (command) {
            case "status":
                return "READY";
            case "off":
                off=true;
                port.write(1);
                if (port.read()!=1) {
                restore();
                return "ERROR";
                }
                heldUntil=Math.min(deadline, now+10000);
                return "OFF";
            case "hold":
                if (!off) return "ON";
                heldUntil=Math.min(deadline, now+10000);
                return "OFF";
            case "on":
                restore();
                return "ON";
            default:
                return "INVALID";
        }
    }

    synchronized void tick(long now) throws IOException {
        if (off&&(now>=heldUntil||now>=deadline)) restore();
    }

    synchronized void restore() throws IOException {
        // GVS or a previous owner may have blanked the panel without this lease.
        // An authenticated wake/release must reconcile the hardware, not just our flag.
        if (!off&&port.read()==0) return;
        port.write(0);
        if (port.read()!=0) throw new IOException("Restore failed");
        off=false;
    }
}
