package org.example.dahoam;

import java.time.*;
import java.time.format.*;
import java.util.*;

/** Strict module clock sample. Never adjusts Android time or sends bus commands. */
final class ClockModel {
    static final long FRESH_MS=30000;
    enum Source {
        KNX_TIME, KNX_ZONE, HA_ZONE, ANDROID
    }

    private final KnxTimeZone zone=new KnxTimeZone();
    private volatile java.util.function.Supplier<ZoneId> homeZone=()->null;
    void homeAssistantZone(java.util.function.Supplier<ZoneId> provider) {
        homeZone=Objects.requireNonNull(provider);
    }

    static ZoneId validZone(String id) {
        if (id==null||!ZoneId.getAvailableZoneIds().contains(id)) return null;
        try {
            return ZoneId.of(id);
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    String homeAssistantZoneId() {
        ZoneId z=homeZone.get();
        return z==null?"":z.getId();
    }

    private LocalDateTime defaultTime(long wall) {
        ZoneId z=homeZone.get();
        return z==null?androidTime(wall):LocalDateTime.ofInstant(Instant.ofEpochMilli(wall), z);
    }

    private LocalDateTime sample;
    private long receivedAt;
    synchronized boolean receive(Map<String, String> values, long elapsed) {
        if (!"0.1".equals(values.get("uid"))||!"0".equals(values.get("ofun"))||!values.containsKey("a01")) return false;
        LocalDateTime parsed=parse(values.get("a01"));
        if (parsed==null) {
            clear();
            return true;
        }
        sample=parsed;
        receivedAt=elapsed;
        return true;
    }

    static LocalDateTime parse(String wire) {
        if (wire==null||!wire.matches("[0-9]{8}0[1-7][0-9]{6}")) return null;
        try {
            LocalDateTime result=LocalDateTime.parse(wire.substring(0, 8)+wire.substring(10),
                    DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT));
            return result.getYear()>=2000&&result.getYear()<=2199&&result.getDayOfWeek().getValue()==wire.charAt(9)-'0'?result:null;
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    synchronized boolean configure(Map<String, String> fields) {
        return zone.receive(fields);
    }

    synchronized void clear() {
        sample=null;
        receivedAt=0;
    }

    synchronized void reset() {
        clear();
        zone.clear();
    }

    synchronized boolean fresh(long elapsed, boolean live) {
        return live&&sample!=null&&elapsed>=receivedAt&&elapsed-receivedAt<FRESH_MS;
    }

    synchronized boolean zoneAvailable(boolean live) {
        return live&&zone.available();
    }

    synchronized Source source(long elapsed, boolean live, boolean automatic) {
        return !automatic?Source.ANDROID:fresh(elapsed, live)?Source.KNX_TIME:zoneAvailable(live)?Source.KNX_ZONE:homeZone.get()!=null
                ?Source.HA_ZONE:Source.ANDROID;
    }

    synchronized String zoneDescription(long wall) {
        return zone.description(wall);
    }

    private static LocalDateTime androidTime(long wall) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(wall), ZoneId.systemDefault());
    }

    synchronized LocalDateTime time(long wall, long elapsed, boolean live, boolean automatic) {
        switch (source(elapsed, live, automatic)) {
            case KNX_TIME:
                return sample.plusNanos((elapsed-receivedAt)*1000000);
            case KNX_ZONE:
                return zone.time(wall);
            case HA_ZONE:
                return defaultTime(wall);
            default:
                return androidTime(wall);
        }
    }

    /** Existing module sync uses Android UTC and the selected zone, never echoes received time. */
    synchronized String syncPayload(long wall, boolean live, boolean automatic) {
        LocalDateTime now=automatic&&zoneAvailable(live)?zone.time(wall):automatic?defaultTime(wall):androidTime(wall);
        return now.format(DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT))+"0"+now.getDayOfWeek()
                .getValue()+now.format(DateTimeFormatter.ofPattern("HHmmss", Locale.ROOT));
    }
}
