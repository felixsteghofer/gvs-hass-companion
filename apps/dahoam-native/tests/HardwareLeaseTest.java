package org.example.dahoam;
import java.io.IOException;
import static org.example.dahoam.ModelTest.check;
final class HardwareLeaseTest {
    static final class Port implements HardwareLease.Port {
        String events="";
        boolean failIsolate, failRestore, failStop;
        public void isolate() throws IOException {
            events+="isolate;";
            if (failIsolate) throw new IOException();
        }

        public void stopOwner() throws IOException {
            events+="stop;";
            if (failStop) throw new IOException();
        }

        public void restore(boolean launch) throws IOException {
            events+=launch?"restore-launch;":"restore;";
            if (failRestore) throw new IOException();
        }
    }

    static void run() throws Exception {
        check(BacklightHelper.line(new java.io.ByteArrayInputStream("acquire:12345678\n".getBytes("US-ASCII"))).equals("acquire:12345678"),
                "Wire accepts a full session claim");
        boolean oversized=false;
        try {
            BacklightHelper.line(new java.io.ByteArrayInputStream(new byte[64]));
        } catch (IOException expected) {
            oversized=true;
        }
        check(oversized, "Malformed wire input rejected");
        check(HardwareHelper.timeoutSeconds("pm", "disable-user", "--user", "0", "com.gvs.touchpanel")>=10
                &&HardwareHelper.timeoutSeconds("am", "force-stop", "x")>=5&&HardwareHelper.timeoutSeconds("monkey")==3,
                "Package manager gets a realistic timeout");
        Port p=new Port();
        HardwareLease h=new HardwareLease(10040, p);
        check(h.command(10041, "acquire:12345678", 0).equals("DENIED")&&p.events.isEmpty(), "Foreign UID cannot claim");
        check(h.command(10040, "acquire", 0).equals("INVALID"), "Claims require a session token");
        check(h.command(10040, "acquire:12345678", 0).equals("OWNED")&&h.owned(9999), "Exclusive claim after isolation");
        check(h.command(10040, "acquire:87654321", 1).equals("BUSY"), "New activity waits for previous owner");
        check(h.command(10040, "release:87654321", 2).equals("STALE")&&h.owned(2), "Stale activity cannot revoke owner");
        check(h.command(10040, "hold:12345678", 9000).equals("OWNED"), "Heartbeat renews");
        h.tick(10000);
        check(h.owned(18999), "Session exceeds old fixed duration when healthy");
        h.tick(19000);
        check(!h.owned(19000)&&p.events.equals("isolate;stop;restore-launch;"), "Heartbeat loss stops owner BEFORE vendor restoration");
        h.command(10040, "acquire:87654321", 20000);
        h.command(10040, "release:87654321", 20001);
        check(p.events.endsWith("isolate;restore;"), "Clean release does not kill owner or launch GVS before caller is ready");
        h.command(10040, "acquire:12345678", 21000);
        p.failStop=true;
        try {
            h.tick(31000);
            throw new AssertionError();
        } catch (IOException expected) {}
        check(!p.events.endsWith("restore-launch;"), "Failed owner termination forbids vendor restoration");
        p.failStop=false;
        h.tick(31001);
        check(p.events.endsWith("stop;restore-launch;"), "Recovery retries");
        Port longPort=new Port();
        HardwareLease continuous=new HardwareLease(10040, longPort);
        continuous.command(10040, "acquire:12345678", 0);
        for (long now=9000;now<=900000;now+=9000) check(continuous.command(10040, "hold:12345678", now).equals("OWNED"),
                "Healthy session renews beyond five minutes");
        check(continuous.owned(900001)&&longPort.events.equals("isolate;"), "Healthy ownership has no fixed test-session expiry");
        Port q=new Port();
        HardwareLease other=new HardwareLease(10040, q);
        q.failIsolate=true;
        check(other.command(10040, "acquire:12345678", 0).equals("RETRY"), "Slow isolation is retried, not fatal");
        check(!other.owned(0)&&q.events.equals("isolate;restore;"),
                "Partial claim never grants UART access and re-enables GVS without launching it");
        check(other.command(10040, "acquire:12345678", 1000).equals("RETRY")&&q.events.equals("isolate;restore;"),
                "Retry waits for the back-off window");
        other.tick(1001);
        check(q.events.equals("isolate;restore;"), "A retriable isolation failure is not a durable rollback");
        check(other.command(10040, "acquire:12345678", HardwareLease.ISOLATION_RETRY_MS).equals("RETRY"), "Second failure retries");
        try {
            other.command(10040, "acquire:12345678", 2*HardwareLease.ISOLATION_RETRY_MS);
            throw new AssertionError();
        } catch (IOException expected) {}
        check(!other.owned(2*HardwareLease.ISOLATION_RETRY_MS), "Repeated isolation failure never grants access");
        q.failIsolate=false;
        other.tick(2*HardwareLease.ISOLATION_RETRY_MS+1);
        check(q.events.endsWith("isolate;stop;restore-launch;"), "Repeated isolation failures roll back durably");
        Port r=new Port();
        HardwareLease recovering=new HardwareLease(10040, r);
        r.failIsolate=true;
        check(recovering.command(10040, "acquire:12345678", 0).equals("RETRY"), "First failure retries");
        r.failIsolate=false;
        check(recovering.command(10040, "acquire:12345678", HardwareLease.ISOLATION_RETRY_MS).equals("OWNED"),
                "Later isolation succeeds after a slow attempt");
        other.command(10040, "acquire:12345678", 2*HardwareLease.ISOLATION_RETRY_MS+2);
        q.failRestore=true;
        try {
            other.command(10040, "release:12345678", 2*HardwareLease.ISOLATION_RETRY_MS+3);
            throw new AssertionError();
        } catch (IOException expected) {}
        check(!other.owned(2*HardwareLease.ISOLATION_RETRY_MS+3), "Failed release revokes access");
        q.failRestore=false;
        other.tick(2*HardwareLease.ISOLATION_RETRY_MS+4);
        check(q.events.endsWith("stop;restore-launch;"), "Failed release retains recovery obligation");
    }
}
