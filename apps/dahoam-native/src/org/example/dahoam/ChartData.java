package org.example.dahoam;

import org.json.*;
import java.time.*;
import java.util.*;

/** Bounded chart data decoded off the UI thread. Missing values remain gaps. */
final class ChartData {
    static final class Point {
        final long time;
        final double value;
        Point(long t, double v) {
            time=t;
            value=v;
        }
    }

    static final class Series {
        final String entity, label;
        final List<Point> points;
        Series(String e, String l, List<Point> p) {
            entity=e;
            label=l;
            points=bounded(p, 512);
        }
    }

    final List<Series> series;
    ChartData(List<Series> series) {
        this.series=series;
    }

    boolean hasValues() {
        for (Series s:series) for (Point p:s.points) if (Double.isFinite(p.value)) return true;
        return false;
    }

    static long time(Object value) {
        if (value instanceof Number) return (long)(((Number) value).doubleValue()*1000);
        if (value==null) return 0;
        try {
            return Instant.parse(value.toString()).toEpochMilli();
        } catch (Exception e) {
            try {
                return OffsetDateTime.parse(value.toString()).toInstant().toEpochMilli();
            } catch (Exception ignored) {
                return 0;
            }
        }
    }

    static double numeric(Object value) {
        if (value==null) return Double.NaN;
        try {
            double n=Double.parseDouble(value.toString());
            return Double.isFinite(n)?n:Double.NaN;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static ChartData history(Object response, List<String> entities) {
        List<Series> out=new ArrayList<>();
        if (!(response instanceof JSONArray)) return new ChartData(out);
        JSONArray list=(JSONArray) response;
        for (int i=0;i<list.length()&&i<8;i++) {
            JSONArray rows=list.optJSONArray(i);
            if (rows==null) continue;
            String entity=i<entities.size()?entities.get(i):"";
            List<Point> points=new ArrayList<>();
            for (int k=0;k<rows.length();k++) {
                JSONObject r=rows.optJSONObject(k);
                if (r==null) continue;
                if (r.has("entity_id")) entity=r.optString("entity_id");
                long t=time(r.opt("last_changed"));
                if (t==0) t=time(r.opt("last_updated"));
                if (t==0) t=time(r.opt("lc"));
                if (t>0) points.add(new Point(t, numeric(r.has("state")?r.opt("state"):r.opt("s"))));
            }
            points.sort(Comparator.comparingLong(p->p.time));
            out.add(new Series(entity, entity, points));
        }
        return new ChartData(out);
    }

    static ChartData statistics(Object response, List<String> entities, List<String> types) {
        List<Series> out=new ArrayList<>();
        if (!(response instanceof JSONObject)) return new ChartData(out);
        JSONObject data=(JSONObject) response;
        for (String entity:entities) {
            JSONArray rows=data.optJSONArray(entity);
            if (rows==null) continue;
            for (String type:types) {
                List<Point> points=new ArrayList<>();
                for (int i=0;i<rows.length();i++) {
                    JSONObject r=rows.optJSONObject(i);
                    if (r==null) continue;
                    long t=time(r.opt("start"));
                    if (t>0) points.add(new Point(t, numeric(r.opt(type))));
                }
                points.sort(Comparator.comparingLong(p->p.time));
                out.add(new Series(entity, entity+(types.size()>1?" · "+type:""), points));
            }
        }
        return new ChartData(out);
    }

    static List<Point> bounded(List<Point> input, int limit) {
        if (input.size()<=limit) return input;
        List<Point> out=new ArrayList<>();
        out.add(input.get(0));
        int buckets=Math.max(1, (limit-2)/3);
        for (int b=0;b<buckets;b++) {
            int start=1+(int)((long) b*(input.size()-2)/buckets), end=1+(int)((long)(b+1)*(input.size()-2)/buckets);
            Point min=null, max=null, gap=null;
            for (int i=start;i<end;i++) {
                Point p=input.get(i);
                if (!Double.isFinite(p.value)) {
                    gap=p;
                    continue;
                }
                if (min==null||p.value<min.value) min=p;
                if (max==null||p.value>max.value) max=p;
            }
            List<Point> selected=new ArrayList<>(3);
            if (min!=null) selected.add(min);
            if (max!=null&&max!=min) selected.add(max);
            if (gap!=null) selected.add(gap);
            selected.sort(Comparator.comparingLong(p->p.time));
            out.addAll(selected);
        }
        out.add(input.get(input.size()-1));
        return out;
    }
}
