package org.example.dahoam;
import org.json.*;
import java.time.*;
import java.util.*;

public final class SensorHistoryTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static JSONObject row(String state, long time) throws Exception {
        return new JSONObject().put("state", state).put("last_changed", Instant.ofEpochMilli(time).toString());
    }

    public static void main(String[] args) throws Exception {
        run();
    }

    static void run() throws Exception {
        long h=3600_000L, start=0, end=24*h;
        // 20 °C for 12 h, 22 °C for 12 h: time-weighted mean 21, even though there are three points.
        List<ChartData.Point> points=Arrays.asList(new ChartData.Point(0, 20), new ChartData.Point(12*h, 22),
                new ChartData.Point(23*h, Double.NaN), new ChartData.Point(23*h+1, 22));
        SensorHistory.Stats s=SensorHistory.stats(points, start, end);
        check(s.min==20&&s.max==22&&Math.abs(s.mean-21)<.01, "Time-weighted stats skip gaps: "+s.mean);
        check(!SensorHistory.stats(new ArrayList<>(), start, end).known(), "No points, no stats");
        check(SensorHistory.stats(Arrays.asList(new ChartData.Point(-5*h, 18)), start, end).mean==18, "Value from before the window counts");

        // Window open 02:00–02:30 and 10:00–11:00; already on at the start until 00:10.
        JSONArray rows=new JSONArray().put(row("on", -2*h)).put(row("off", h/6)).put(row("on", 2*h)).put(row("off", 2*h+h/2))
                .put(row("unavailable", 5*h)).put(row("off", 6*h)).put(row("on", 10*h)).put(row("off", 11*h));
        SensorHistory.Timeline t=SensorHistory.binary(new JSONArray().put(rows), start, end);
        check(t.known&&t.activations==2&&t.on.size()==3, "Two openings counted, three on-segments drawn");
        check(t.onMillis()==h/6+h/2+h, "Total open time");
        check(t.lastChange==11*h, "Last real change");
        SensorHistory.Timeline gap=SensorHistory.binary(new JSONArray().put(new JSONArray().put(row("off", -h)).put(row("unavailable", 3*h))
                .put(row("off", 3*h+60_000))), start, end);
        check(gap.lastChange==0&&gap.activations==0, "A restart (unavailable → same state) is not a change");
        SensorHistory.Timeline across=SensorHistory.binary(new JSONArray().put(new JSONArray().put(row("off", -h)).put(row("unavailable", 3*h))
                .put(row("on", 4*h))), start, end);
        check(across.activations==1&&across.lastChange==4*h, "Opened while unavailable still counts");
        check(SensorHistory.summary(t, "window").equals("2× geöffnet · 1 Std 40 Min offen"), SensorHistory.summary(t, "window"));
        SensorHistory.Timeline still=SensorHistory.binary(new JSONArray().put(new JSONArray().put(row("on", 20*h))), start, end);
        check(still.on.size()==1&&still.on.get(0).end==end&&still.activations==0, "Running on-state reaches the end, no change seen");
        check(SensorHistory.summary(SensorHistory.binary(new JSONArray().put(new JSONArray().put(row("off", -h))), start, end), "door")
                .equals("Nicht geöffnet"), "Closed all day");
        check(SensorHistory.summary(SensorHistory.binary(new JSONArray(), start, end), "door").startsWith("Keine Daten"), "No history");
        check(SensorHistory.alerting("window")&&!SensorHistory.alerting("connectivity")&&!SensorHistory.alerting(""), "Alert classes");
        check(SensorHistory.words("motion")[0].equals("erkannt")&&SensorHistory.words("")[1].equals("ein"), "Words by class");

        Instant now=Instant.parse("2026-11-25T10:00:00Z");
        ZoneId zone=ZoneId.of("Europe/Berlin");
        check(SensorHistory.ago(now.minusSeconds(20), now).equals("gerade eben")&&SensorHistory.ago(now.minusSeconds(180), now).equals("vor 3 Min")
                &&SensorHistory.ago(now.minusSeconds(7300), now).equals("vor 2 Std")&&SensorHistory.ago(now.minusSeconds(90000), now).equals("vor 1 Tag"),
                "Relative ages");
        check(SensorHistory.since(Instant.parse("2026-11-25T07:57:00Z"), now, zone).equals("seit 08:57")
                &&SensorHistory.since(Instant.parse("2026-11-24T20:10:00Z"), now, zone).equals("seit gestern 21:10")
                &&SensorHistory.since(Instant.parse("2026-11-23T05:05:00Z"), now, zone).equals("seit 23.11. 06:05"), "Since labels in local time");
        check(SensorHistory.duration(90_000).equals("2 Min")&&SensorHistory.duration(2*h).equals("2 Std"), "Durations");
    }
}
