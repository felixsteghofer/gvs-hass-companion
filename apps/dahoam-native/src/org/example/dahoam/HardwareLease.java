package org.example.dahoam;

import java.io.IOException;

/** Exclusive, renewable session. Recovery stops the app before returning the UARTs. */
final class HardwareLease {
    static final long TIMEOUT=10000;
    /** A slow or failed vendor isolation is retried this often before a durable rollback. */
    static final int MAX_ISOLATION_FAILURES=3;
    static final long ISOLATION_RETRY_MS=30000;
    interface Port {
        void isolate() throws IOException;
        void stopOwner() throws IOException;
        void restore(boolean launch) throws IOException;
    }

    private final int uid;
    private final Port port;
    private boolean owned, recovery;
    private long until;
    private String session="";
    private int isolationFailures;
    private long retryAfter=Long.MIN_VALUE;
    HardwareLease(int uid, Port port) {
        this.uid=uid;
        this.port=port;
    }

    synchronized String command(int peer, String command, long now) throws IOException {
        if (peer!=uid) return "DENIED";
        tick(now);
        if (command.equals("status")) return owned?"OWNED":"IDLE";
        int colon=command.indexOf(':');
        if (colon<0) return "INVALID";
        String token=command.substring(colon+1);
        command=command.substring(0, colon);
        if (!token.matches("[0-9a-f]{8}")) return "INVALID";
        if (command.equals("acquire")) {
            if (owned&&!session.equals(token)) return "BUSY";
            if (recovery) return "RECOVERY";
            if (!owned) {
                if (now<retryAfter) return "RETRY";
                recovery=true;
                try {
                    port.isolate();
                } catch (IOException failed) {
                    // UART access was never granted. A single slow `pm disable-user` must not
                    // permanently disable takeover: re-enable GVS, back off and let the owner retry.
                    if (++isolationFailures>=MAX_ISOLATION_FAILURES) throw failed; // tick() -> durable rollback
                    port.restore(false);
                    recovery=false;
                    retryAfter=now+ISOLATION_RETRY_MS;
                    return "RETRY";
                }
                isolationFailures=0;
                retryAfter=Long.MIN_VALUE;
                owned=true;
                recovery=false;
            }
            session=token;
            until=now+TIMEOUT;
            return "OWNED";
        }
        if (owned&&!session.equals(token)) return "STALE";
        if (command.equals("hold")) {
            if (!owned) return "IDLE";
            until=now+TIMEOUT;
            return "OWNED";
        }
        if (command.equals("release")) {
            if (owned||recovery) {
                owned=false;
                recovery=true;
                port.restore(false);
                recovery=false;
            }
            return "RELEASED";
        }
        return "INVALID";
    }

    synchronized boolean owned(long now) {
        return owned&&now<until&&!recovery;
    }

    synchronized void tick(long now) throws IOException {
        if (recovery||owned&&now>=until) recover();
    }

    synchronized void recover() throws IOException {
        if (!owned&&!recovery) return;
        owned=false;
        recovery=true;
        isolationFailures=0;
        port.stopOwner();
        port.restore(true);
        recovery=false;
    }
}
