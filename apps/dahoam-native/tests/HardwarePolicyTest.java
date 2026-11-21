package org.example.dahoam;
import java.io.File;
import static org.example.dahoam.ModelTest.check;
final class HardwarePolicyTest {
    static void run() throws Exception {
        File dir=new File(".local/dahoam/policy-tests/"+java.util.UUID.randomUUID());
        check(dir.mkdirs(), "Create isolated policy test storage");
        try {
            check(!HardwarePolicy.disabled(dir), "Takeover defaults enabled");
            HardwarePolicy.disable(dir);
            HardwarePolicy.disable(dir);
            check(HardwarePolicy.disabled(new File(dir.getPath())), "Rollback opt-out persists across new instances");
            File unrelated=new File(dir, "retained-config");
            check(unrelated.createNewFile(), "Unrelated data fixture");
            HardwarePolicy.enable(dir);
            HardwarePolicy.enable(dir);
            check(!HardwarePolicy.disabled(dir)&&unrelated.exists(), "Explicit re-enable preserves unrelated data");
            unrelated.delete();
        } finally {
            new File(dir, HardwarePolicy.MARKER).delete();
            dir.delete();
        }
    }
}
