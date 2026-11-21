package org.example.dahoam;
import java.time.*;
import java.util.*;
import static org.example.dahoam.ModelTest.check;
final class HaClockZoneTest {
    static void run() throws Exception {
        check(ClockModel.validZone("Europe/Berlin")!=null, "HA IANA timezone accepted");
        for (String invalid:new String[]{null, "", "Bogus/Zone", " Europe/Berlin", "GMT+03:00",
                "+03:00"}) check(ClockModel.validZone(invalid)==null, "Unsupported HA timezone cannot silently become GMT");
        TimeZone original=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            ClockModel clock=new ClockModel();
            ZoneId[] ha={ClockModel.validZone("Europe/Berlin")};
            clock.homeAssistantZone(()->ha[0]);
            long wall=Instant.parse("2026-07-10T12:00:00Z").toEpochMilli();
            check(clock.source(1000, false, true)==ClockModel.Source.HA_ZONE, "HA default works without KNX");
            check(clock.time(wall, 1000, false, true).getHour()==14, "HA region applies summer time");
            check(clock.time(Instant.parse("2026-01-10T12:00:00Z").toEpochMilli(), 1000, false, true).getHour()==13,
                    "HA region applies winter time");
            check(clock.syncPayload(wall, false, true).equals("2026071005140000"), "Existing sync uses same HA fallback zone");
            clock.configure(KnxTimeZoneTest.fields("15", "0", null, null));
            check(clock.source(1000, true, true)==ClockModel.Source.KNX_ZONE&&clock.time(wall, 1000, true, true).getHour()==13,
                    "ETS outranks HA even when zones differ");
            clock.receive(ClockTest.sample("2030010102123456"), 1000);
            check(clock.source(1001, true, true)==ClockModel.Source.KNX_TIME, "Fresh KNX sample outranks HA");
            check(clock.source(1001, true, false)==ClockModel.Source.ANDROID&&clock.time(wall, 1001, true, false).getHour()==20,
                    "Explicit Android ignores automatic HA and KNX sources");
            check(clock.syncPayload(wall, true, false).equals("2026071005200000"), "Explicit Android sync ignores HA");
            clock.reset();
            check(clock.source(1001, false, true)==ClockModel.Source.HA_ZONE,
                    "KNX disconnect does not discard independent HA configuration");
            ha[0]=null;
            check(clock.source(1001, false, true)==ClockModel.Source.ANDROID, "HA unavailable returns to Android without stale timezone");
            ha[0]=ClockModel.validZone("Asia/Kathmandu");
            check(clock.time(wall, 1001, false, true).getMinute()==45&&clock.homeAssistantZoneId().equals("Asia/Kathmandu"),
                    "HA reconnect accepts fractional timezone");
            check(TimeZone.getDefault().getID().equals("Asia/Shanghai"), "HA defaults never mutate Android/process timezone");
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
