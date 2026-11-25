package org.example.dahoam;

import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** 24-hour sensor history for the detail view: numeric statistics, binary timelines and relative times. */
final class SensorHistory {
    static final long DAY=24*3600_000L;

    /** Time-weighted statistics of a numeric series over [start, end]; NaN fields when there is no value. */
    static final class Stats {
        final double min, max, mean;
        Stats(double min, double max, double mean) {
            this.min=min;
            this.max=max;
            this.mean=mean;
        }

        boolean known() {
            return Double.isFinite(mean);
        }
    }

    /** Each value holds until the next point; gaps (NaN) are left out of the mean. */
    static Stats stats(List<ChartData.Point> points, long start, long end) {
        double min=Double.POSITIVE_INFINITY, max=Double.NEGATIVE_INFINITY, area=0;
        long covered=0;
        for (int i=0;i<points.size();i++) {
            ChartData.Point p=points.get(i);
            if (!Double.isFinite(p.value)) continue;
            long from=Math.max(start, p.time), to=Math.min(end, i+1<points.size()?points.get(i+1).time:end);
            min=Math.min(min, p.value);
            max=Math.max(max, p.value);
            if (to>from) {
                area+=p.value*(to-from);
                covered+=to-from;
            }
        }
        if (min==Double.POSITIVE_INFINITY) return new Stats(Double.NaN, Double.NaN, Double.NaN);
        return new Stats(min, max, covered>0?area/covered:(min+max)/2);
    }

    /** An "on" interval of a binary sensor, clipped to the window. */
    static final class Segment {
        final long start, end;
        Segment(long start, long end) {
            this.start=start;
            this.end=end;
        }
    }

    static final class Timeline {
        final long start, end;
        final List<Segment> on=new ArrayList<>();
        /** Off→on changes inside the window (an "on" state already running at the start does not count). */
        int activations;
        boolean known;
        /** Last on↔off change in the window; 0 when none (restarts and unavailable gaps are not changes). */
        long lastChange;

        Timeline(long start, long end) {
            this.start=start;
            this.end=end;
        }

        long onMillis() {
            long total=0;
            for (Segment s:on) total+=s.end-s.start;
            return total;
        }
    }

    /** Binary timeline from /api/history/period rows (minimal response) for one entity. */
    static Timeline binary(Object response, long start, long end) {
        Timeline t=new Timeline(start, end);
        if (!(response instanceof JSONArray)||((JSONArray) response).length()==0) return t;
        JSONArray rows=((JSONArray) response).optJSONArray(0);
        if (rows==null) return t;
        List<long[]> changes=new ArrayList<>(); // {time, 1 on / 0 off / -1 unknown}
        for (int i=0;i<rows.length();i++) {
            JSONObject r=rows.optJSONObject(i);
            if (r==null) continue;
            long time=ChartData.time(r.opt("last_changed"));
            if (time==0) time=ChartData.time(r.opt("lc"));
            if (time==0) time=ChartData.time(r.opt("last_updated"));
            if (time==0) continue;
            String s=r.has("state")?r.optString("state"):r.optString("s");
            changes.add(new long[]{Math.max(start, time), s.equals("on")?1:s.equals("off")?0:-1});
        }
        changes.sort(Comparator.comparingLong(c->c[0]));
        long previous=-1, lastKnown=-1;
        Long since=null;
        for (long[] c:changes) {
            if (c[0]>end) break;
            if (c[1]>=0) {
                t.known=true;
                if (lastKnown>=0&&c[1]!=lastKnown) {
                    t.lastChange=c[0];
                    if (c[1]==1) t.activations++;
                }
                lastKnown=c[1];
            }
            if (c[1]==1&&previous!=1) {
                since=c[0];
            } else if (c[1]!=1&&previous==1&&since!=null) {
                if (c[0]>since) t.on.add(new Segment(since, c[0]));
                since=null;
            }
            previous=c[1];
        }
        if (previous==1&&since!=null&&end>since) t.on.add(new Segment(since, end));
        return t;
    }

    /** {counted event, state while on} for a binary sensor class, e.g. {"geöffnet", "offen"}. */
    static String[] words(String deviceClass) {
        switch (deviceClass==null?"":deviceClass) {
            case "door":
            case "garage_door":
            case "window":
            case "opening":
                return new String[]{"geöffnet", "offen"};
            case "motion":
            case "moving":
            case "occupancy":
            case "presence":
                return new String[]{"erkannt", "aktiv"};
            case "problem":
            case "smoke":
            case "gas":
            case "moisture":
            case "safety":
            case "tamper":
            case "carbon_monoxide":
                return new String[]{"ausgelöst", "Warnung"};
            default:
                return new String[]{"eingeschaltet", "ein"};
        }
    }

    /** Whether "on" is the state that needs attention (open, detected, warning) rather than the normal one. */
    static boolean alerting(String deviceClass) {
        return Arrays.asList("door", "garage_door", "window", "opening", "motion", "moving", "problem", "smoke", "gas", "moisture",
                "safety", "tamper", "carbon_monoxide", "battery", "vibration", "sound", "heat", "cold").contains(deviceClass);
    }

    /** "3× geöffnet · 12 Min offen" for the last 24 hours. */
    static String summary(Timeline t, String deviceClass) {
        if (!t.known) return "Keine Daten in den letzten 24 Stunden";
        String[] w=words(deviceClass);
        long on=t.onMillis();
        String count=t.activations==0?"Nicht "+w[0]:t.activations+"× "+w[0];
        return on==0?count:count+" · "+duration(on)+" "+w[1];
    }

    static String duration(long millis) {
        long minutes=Math.max(1, Math.round(millis/60000.));
        if (minutes<60) return minutes+" Min";
        long h=minutes/60, m=minutes%60;
        return m==0?h+" Std":h+" Std "+m+" Min";
    }

    /** "vor 3 Min", "vor 2 Std", "vor 3 Tagen"; "gerade eben" under a minute. */
    static String ago(Instant then, Instant now) {
        long minutes=Duration.between(then, now).toMinutes();
        if (minutes<1) return "gerade eben";
        if (minutes<60) return "vor "+minutes+" Min";
        long hours=minutes/60;
        if (hours<24) return "vor "+hours+" Std";
        long days=hours/24;
        return "vor "+days+(days==1?" Tag":" Tagen");
    }

    /** "seit 08:57", "seit gestern 21:10", "seit 23.11. 06:05". */
    static String since(Instant then, Instant now, ZoneId zone) {
        LocalDateTime t=LocalDateTime.ofInstant(then, zone);
        LocalDate today=LocalDateTime.ofInstant(now, zone).toLocalDate();
        String clock=t.format(DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN));
        if (t.toLocalDate().equals(today)) return "seit "+clock;
        if (t.toLocalDate().equals(today.minusDays(1))) return "seit gestern "+clock;
        return "seit "+t.format(DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN))+" "+clock;
    }

    static Instant instant(String value) {
        long t=ChartData.time(value);
        return t>0?Instant.ofEpochMilli(t):null;
    }
}
