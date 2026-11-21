package org.example.dahoam;
import static org.example.dahoam.ModelTest.check;
final class TimeZoneTest {
    static class Port implements TimeZonePolicy.Port {
        String zone="Europe/Berlin";
        boolean automatic=true, failZone, failAuto, ignoreZone;
        String events="";
        public String zone() {
            return zone;
        }

        public boolean automatic() {
            return automatic;
        }

        public void automatic(boolean value) throws Exception {
            events+="auto:"+value+";";
            if (failAuto&& !value) throw new Exception();
            automatic=value;
        }

        public void zone(String id) throws Exception {
            events+="zone:"+id+";";
            if (failZone&&id.equals("America/New_York")) throw new Exception();
            if (!ignoreZone) zone=id;
        }
    }

    static void run() throws Exception {
        check(TimeZonePolicy.valid("Europe/Berlin")&&TimeZonePolicy.valid("America/Argentina/ComodRivadavia"),
                "Exact known time-zone identifiers including long IDs accepted");
        for (String invalid:new String[]{"", "Fake/Zone", "Europe/Berlin;reboot", "Europe/Berlin\n", "../../UTC",
                "GMT+99:99"}) check(!TimeZonePolicy.valid(invalid), "Unknown/malformed zones cannot silently become GMT");
        Port p=new Port();
        check(TimeZonePolicy.apply("America/New_York", false, p).equals("DENIED")&&p.events.isEmpty(),
                "Unauthorized or test-mode request never changes settings");
        check(TimeZonePolicy.apply("Invalid", true, p).equals("INVALID")&&p.events.isEmpty(), "Invalid request has no effects");
        check(TimeZonePolicy.apply("America/New_York", true, p).equals("TIME_SET")&&p.zone.equals("America/New_York")&&!p.automatic,
                "Successful manual timezone disables only automatic timezone selection");
        Port failed=new Port();
        failed.failZone=true;
        check(TimeZonePolicy.apply("America/New_York", true, failed).equals("FAILED")&&failed.zone.equals("Europe/Berlin")
                &&failed.automatic, "Rejected zone restores previous zone and automatic policy");
        Port auto=new Port();
        auto.failAuto=true;
        check(TimeZonePolicy.apply("America/New_York", true, auto).equals("FAILED")&&auto.automatic&&auto.zone.equals("Europe/Berlin"),
                "Automatic-policy failure rolls back without claiming success");
        Port ignored=new Port();
        ignored.ignoreZone=true;
        check(TimeZonePolicy.apply("America/New_York", true, ignored).equals("FAILED")&&ignored.automatic,
                "Readback rejects silently ignored writes");
        Port broken=new Port() {
            @Override public void zone(String id) throws Exception {
                zone="UTC";
                throw new Exception();
            }
        };
        check(TimeZonePolicy.apply("America/New_York", true, broken).equals("CHECK_TIME"),
                "Incomplete recovery has distinct actionable result");
        String wire="time-zone:America/Argentina/ComodRivadavia\n";
        check(BacklightHelper.line(new java.io.ByteArrayInputStream(wire.getBytes("US-ASCII")), 96).equals(wire.trim()),
                "Hardware broker can read full time-zone IDs without expanding backlight-only protocol");
    }
}
