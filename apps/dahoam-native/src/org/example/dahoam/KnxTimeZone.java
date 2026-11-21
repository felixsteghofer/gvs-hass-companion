package org.example.dahoam;

import java.time.LocalDateTime;
import java.util.*;

/** Only the module's UTC-index/DST fields, never its other global configuration. */
final class KnxTimeZone {
    private static final String[] KEYS={"utc", "summer", "ustarttime", "uendtime"};
    // GVS 4.6.4 ETS index table; includes duplicate -04:00 entries and fractional offsets.
    private static final int[] MINUTES={-720, -660, -600, -540, -480, -420, -360, -300, -240, -240, -210, -180, -120, -60, 0, 60, 120, 180,
            210, 240, 270, 300, 330, 345, 360, 390, 420, 480, 540, 570, 600, 660, 720};
    private final Map<String, String> fields=new HashMap<>();
    private SimpleTimeZone zone;
    synchronized boolean receive(Map<String, String> values) {
        boolean changed=false;
        for (String key:KEYS) if (values.containsKey(key)) {
            fields.put(key, values.get(key));
            changed=true;
        }
        if (changed) zone=parse(fields);
        return changed;
    }

    synchronized void clear() {
        fields.clear();
        zone=null;
    }

    synchronized boolean available() {
        return zone!=null;
    }

    synchronized LocalDateTime time(long wall) {
        if (zone==null) throw new IllegalStateException("No KNX zone");
        Calendar c=Calendar.getInstance((TimeZone) zone.clone(), Locale.ROOT);
        c.setTimeInMillis(wall);
        return LocalDateTime.of(c.get(Calendar.YEAR), c.get(Calendar.MONTH)+1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY),
                c.get(Calendar.MINUTE), c.get(Calendar.SECOND), c.get(Calendar.MILLISECOND)*1000000);
    }

    synchronized String description(long wall) {
        if (zone==null) return "";
        int m=zone.getOffset(wall)/60000;
        return String.format(Locale.ROOT, "UTC%s%02d:%02d", m<0?"−":"+", Math.abs(m)/60, Math.abs(m)%60);
    }

    static SimpleTimeZone parse(Map<String, String> fields) {
        String raw=fields.get("utc"), summer=fields.get("summer");
        if (raw==null||!raw.matches("0|[1-9][0-9]?")||!("0".equals(summer)||"1".equals(summer))) return null;
        try {
            int index=Integer.parseInt(raw);
            if (index>=MINUTES.length) return null;
            SimpleTimeZone zone=new SimpleTimeZone(MINUTES[index]*60000, "KNX/ETS/"+index);
            if ("1".equals(summer)) {
                int[] start=rule(fields.get("ustarttime")), end=rule(fields.get("uendtime"));
                if (start==null||end==null||Arrays.equals(start, end)) return null;
                zone.setStartRule(start[0], start[1], start[2], start[3]);
                zone.setEndRule(end[0], end[1], end[2], end[3]);
            }
            return zone;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static int[] rule(String raw) {
        if (raw==null||!raw.matches("[0-9]{1,2}:[0-9]:[0-9]:[0-9]{1,2}:[0-9]{1,2}")) return null;
        String[] parts=raw.split(":", -1);
        int month=Integer.parseInt(parts[0]), week=Integer.parseInt(parts[1]), day=Integer.parseInt(parts[2]),
                hour=Integer.parseInt(parts[3]), minute=Integer.parseInt(parts[4]);
        if (month>11||week>4||day>6||hour>24||minute>59||hour==24&&minute!=0) return null;
        return new int[]{month, week==4?-1:week+1, day==6?Calendar.SUNDAY:day+2, (hour*60+minute)*60000};
    }
}
