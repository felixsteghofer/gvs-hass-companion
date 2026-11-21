package org.example.dahoam;
import org.json.*;
import java.util.*;
final class RelativeDimmingTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() throws Exception {
        for (String f:Arrays.asList("3", "5")) {
            JSONObject o=new JSONObject().put("ofun", f);
            for (String v:Arrays.asList("0", "1", "2")) check(Capabilities.allowed(o, "c02", v, 0), "Verified relative payload");
            for (String v:Arrays.asList("-1", "3", "NaN", "1.0")) check(!Capabilities.allowed(o, "c02", v, 0),
                    "Reject other relative payloads");
        }
        check(!Capabilities.brightness("3"), "Relative-only dimmer has no percentage slider");
        check(!Capabilities.allowed(new JSONObject().put("ofun", "4"), "c02", "0", 0), "Absolute dimmer is distinct");
        List<String> sent=new ArrayList<>();
        List<Runnable> scheduled=new ArrayList<>();
        RelativeDimming relative=new RelativeDimming((id, value)->sent.add(id+":"+value), (ms, action)->{
            check(ms==250, "Bounded pulse");
            scheduled.add(action);
        });
        check(relative.pulse("1.1", true)&&relative.busy("1.1"), "Brighter starts");
        check(!relative.pulse("1.1", false), "Overlapping pulse blocked");
        check(sent.equals(Arrays.asList("1.1:0")), "No fabricated absolute brightness");
        scheduled.remove(0).run();
        check(sent.equals(Arrays.asList("1.1:0", "1.1:1"))&&!relative.busy("1.1"), "Pulse always stops");
        relative.pulse("1.1", false);
        Runnable stale=scheduled.remove(0);
        relative.cancel();
        check(sent.get(sent.size()-1).equals("1.1:1"), "Cancel sends stop");
        relative.pulse("1.1", true);
        int count=sent.size();
        stale.run();
        check(sent.size()==count&&relative.busy("1.1"), "Stale callback cannot stop a new pulse");
        relative.cancel();
        scheduled.remove(0).run();
        check(sent.size()==count+1, "Cancelled callback cannot send twice");
        List<String> failures=new ArrayList<>();
        RelativeDimming failed=new RelativeDimming((id, value)->{
            failures.add(value);
            throw new Exception("write failure");
        }, (ms, action)->{
            throw new AssertionError("No scheduling after failed start");
        });
        check(!failed.pulse("1.1", true)&&!failed.busy("1.1")&&failures.equals(Arrays.asList("0", "1")),
                "Failed start attempts stop and clears state");
        failures.clear();
        RelativeDimming scheduleFailed=new RelativeDimming((id, value)->failures.add(value), (ms, action)->{
            throw new RuntimeException("scheduler failure");
        });
        check(!scheduleFailed.pulse("1.1", false)&&failures.equals(Arrays.asList("2", "1")), "Scheduler failure stops immediately");
    }
}
