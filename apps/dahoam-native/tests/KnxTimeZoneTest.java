package org.example.dahoam;
import java.time.*;
import java.util.*;
import static org.example.dahoam.ModelTest.check;

final class KnxTimeZoneTest {
    static Map<String, String> fields(String index, String summer, String start, String end) {
        Map<String, String> m=new HashMap<>();
        m.put("utc", index);
        m.put("summer", summer);
        if (start!=null) m.put("ustarttime", start);
        if (end!=null) m.put("uendtime", end);
        return m;
    }

    static long utc(String time) {
        return Instant.parse(time).toEpochMilli();
    }

    static void local(KnxTimeZone zone, String utc, String local) {
        check(zone.time(utc(utc)).equals(LocalDateTime.parse(local)), "ETS zone converts "+utc+" to "+local);
    }

    static void run() throws Exception {
        Map<String, String> eu=fields("15", "1", "2:4:6:02:00", "9:4:6:03:00");
        KnxTimeZone zone=new KnxTimeZone();
        check(zone.receive(eu)&&zone.available(), "Complete commissioned CET/DST metadata is available");
        local(zone, "2026-01-10T12:00:00Z", "2026-01-10T13:00:00");
        local(zone, "2026-07-10T12:00:00Z", "2026-07-10T14:00:00");
        local(zone, "2026-03-29T00:59:59Z", "2026-03-29T01:59:59");
        local(zone, "2026-03-29T01:00:00Z", "2026-03-29T03:00:00");
        local(zone, "2026-10-25T00:59:59Z", "2026-10-25T02:59:59");
        local(zone, "2026-10-25T01:00:00Z", "2026-10-25T02:00:00");
        zone.clear();
        zone.receive(Collections.singletonMap("utc", "15"));
        check(!zone.available(), "Partial metadata cannot invent DST policy");
        zone.receive(Collections.singletonMap("summer", "1"));
        zone.receive(Collections.singletonMap("ustarttime", "2:4:6:02:00"));
        check(!zone.available(), "Enabled DST needs both rules");
        zone.receive(Collections.singletonMap("uendtime", "9:4:6:03:00"));
        check(zone.available(), "Split global frames assemble the zone");
        check(!zone.receive(Collections.singletonMap("unrelated", "ignored"))&&zone.available(),
                "Unrelated global settings neither enter nor invalidate the clock model");
        zone.receive(Collections.singletonMap("utc", "99"));
        check(!zone.available(), "An invalid new zone invalidates old metadata");
        for (String index:new String[]{"-1", "33", "99", "15.0", " 15",
                "wrong"}) check(KnxTimeZone.parse(fields(index, "0", null, null))==null, "Invalid index rejected");
        check(KnxTimeZone.parse(fields("15", "maybe", null, null))==null, "Unknown DST enablement rejected");
        for (String rule:new String[]{"", "2:5:6:02:00", "12:4:6:02:00", "2:4:7:02:00", "2:4:6:24:01", "2:4:6:02:60", "2:4:6:02",
                "-1:4:6:02:00"}) check(KnxTimeZone.parse(fields("15", "1", rule, "9:4:6:03:00"))==null, "Invalid DST rule rejected: "+rule);
        check(KnxTimeZone.parse(fields("15", "1", "2:4:6:02:00", "2:4:6:02:00"))==null,
                "Identical transition rules are not treated as a known zone");
        zone.receive(fields("23", "0", null, null));
        local(zone, "2026-11-07T12:00:00Z", "2026-11-07T17:45:00");
        zone.receive(fields("10", "0", null, null));
        local(zone, "2026-11-07T12:00:00Z", "2026-11-07T08:30:00");
        zone.receive(fields("30", "1", "9:0:6:02:00", "2:0:6:03:00"));
        local(zone, "2026-01-10T12:00:00Z", "2026-01-10T23:00:00");
        local(zone, "2026-07-10T12:00:00Z", "2026-07-10T22:00:00");
        zone.receive(fields("15", "0", "broken", "broken"));
        local(zone, "2026-07-10T12:00:00Z", "2026-07-10T13:00:00");
        TimeZone before=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            ClockModel clock=new ClockModel();
            long wall=utc("2026-11-07T11:34:56Z");
            clock.configure(eu);
            check(clock.source(1000, true, true)==ClockModel.Source.KNX_ZONE, "ETS is available even without a live date/time sample");
            check(clock.time(wall, 1000, true, true).equals(LocalDateTime.of(2026, 11, 7, 12, 34, 56)),
                    "ETS display ignores an incorrect Android zone without setting it");
            check(TimeZone.getDefault().getID().equals("Asia/Shanghai"), "Reading ETS time never changes the process/system default zone");
            clock.receive(ClockTest.sample("2030010102123456"), 1000);
            check(clock.source(1001, true, true)==ClockModel.Source.KNX_TIME&&clock.time(wall, 1001, true, true).getYear()==2030,
                    "Fresh KNX date/time has priority over ETS and Android");
            check(clock.syncPayload(wall, true, true).equals("2026110706123456"),
                    "Existing sync uses Android UTC in the ETS zone, never echoes received time");
            check(clock.source(31000, true, true)==ClockModel.Source.KNX_ZONE&&clock.time(wall, 31000, true, true).getYear()==2026,
                    "Stale live sample falls back to the still-current ETS zone");
            check(clock.time(wall, 1001, false, true).getHour()==19&&clock.source(1001, false, true)==ClockModel.Source.ANDROID,
                    "Disconnected metadata cannot masquerade as live KNX");
            check(clock.time(wall, 1001, true, false).getHour()==19&&clock.syncPayload(wall, true, false).equals("2026110706193456"),
                    "Explicit Android choice preserves user override for display and existing sync");
            clock.clear();
            check(clock.zoneAvailable(true)&&!clock.fresh(1001, true),
                    "Clearing a date sample does not discard independently valid ETS metadata");
            clock.reset();
            check(!clock.zoneAvailable(true)&&clock.source(1001, true, true)==ClockModel.Source.ANDROID,
                    "Disconnect/reinitialization discards all old KNX clock data");
        } finally {
            TimeZone.setDefault(before);
        }
    }
}
