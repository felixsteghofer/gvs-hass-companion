package org.example.dahoam;
import java.io.IOException;
import static org.example.dahoam.ModelTest.check;
final class BacklightLeaseTest {
    static final class Port implements BacklightLease.Port {
        int value, writes;
        boolean failRestore;
        public int read() {
            return value;
        }

        public void write(int value) throws IOException {
            writes++;
            if (value==0&&failRestore) throw new IOException("Denied");
            this.value=value;
        }
    }

    static void run() throws Exception {
        Port p=new Port();
        BacklightLease lease=new BacklightLease(p, 10040, 30000);
        check(lease.command(10041, "off", 0).equals("DENIED")&&p.writes==0, "Foreign UID cannot blank");
        check(lease.command(10040, "shell", 0).equals("INVALID")&&p.writes==0, "Only fixed commands accepted");
        check(lease.command(10040, "off", 0).equals("OFF")&&p.value==1, "Backlight off acknowledged");
        lease.tick(9999);
        check(p.value==1, "Lease holds before timeout");
        lease.tick(10000);
        check(p.value==0, "Missing heartbeat restores light");
        lease.command(10040, "off", 11000);
        int writes=p.writes;
        lease.command(10040, "hold", 19000);
        check(p.writes==writes, "Heartbeat does not rewrite hardware");
        lease.tick(21000);
        check(p.value==1, "Heartbeat extends ownership");
        lease.tick(29000);
        check(p.value==0, "Heartbeat still bounded");
        lease.command(10040, "off", 29900);
        lease.tick(30000);
        check(p.value==0&&lease.command(10040, "off", 30000).equals("EXPIRED"), "Overall deadline cannot be renewed");
        Port retry=new Port();
        BacklightLease other=new BacklightLease(retry, 10040, 30000);
        other.command(10040, "off", 0);
        retry.failRestore=true;
        try {
            other.tick(10000);
            throw new AssertionError("Failure must propagate");
        } catch (IOException expected) {}
        retry.failRestore=false;
        other.tick(10250);
        check(retry.value==0, "Restore obligation retained after failure");
        Port external=new Port();
        BacklightLease handoff=new BacklightLease(external, 10040, 30000);
        external.value=1;
        check(handoff.command(10041, "on", 1).equals("DENIED")&&external.value==1&&external.writes==0,
                "Foreign peer cannot reconcile external blanking");
        check(handoff.command(10040, "on", 2).equals("ON")&&external.value==0, "Wake restores GVS blanking even when lease never blanked");
        writes=external.writes;
        handoff.command(10040, "on", 3);
        check(external.writes==writes, "Already visible hardware is not rewritten on approach");
        external.value=1;
        handoff.restore();
        check(external.value==0, "Fresh acquisition/release reconciles an externally blanked backlight");
        external.value=1;
        external.failRestore=true;
        try {
            handoff.command(10040, "on", 4);
            throw new AssertionError("Do not acknowledge a failed physical wake");
        } catch (IOException expected) {}
        external.failRestore=false;
        check(handoff.command(10040, "on", 5).equals("ON")&&external.value==0, "External wake can retry after hardware failure");
    }
}
