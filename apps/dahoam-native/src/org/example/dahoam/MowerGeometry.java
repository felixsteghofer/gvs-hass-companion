package org.example.dahoam;
import org.json.*;
import java.util.*;
import java.util.regex.*;

/** Decodes only the documented prepared map XY geometry, never geographic coordinates. */
final class MowerGeometry {
    static final class Shape {
        final String layer, name;
        final int id;
        final float[] xy;
        final float cx, cy;
        Shape(String layer, String name, int id, float[] xy, float cx, float cy) {
            this.layer=layer;
            this.name=name;
            this.id=id;
            this.xy=xy;
            this.cx=cx;
            this.cy=cy;
        }
    }

    final List<Shape> shapes=new ArrayList<>();
    float minX=Float.POSITIVE_INFINITY, minY=Float.POSITIVE_INFINITY, maxX=Float.NEGATIVE_INFINITY, maxY=Float.NEGATIVE_INFINITY;
    float stationX=Float.NaN, stationY=Float.NaN;
    static MowerGeometry decode(Object response) {
        if (!(response instanceof JSONObject)) throw new IllegalArgumentException("Invalid map");
        JSONObject data=(JSONObject) response;
        if (data.optInt("schema_version")!=1||!data.optString("scope").equals("static_map_render_model")
                ||!data.optString("coordinate_space").equals("map_xy_m")
                ||(data.optJSONObject("geometry_summary")==null||!data.optJSONObject("geometry_summary")
                .optBoolean("parity_ok"))) throw new IllegalArgumentException("Unsupported geometry");
        MowerGeometry out=new MowerGeometry();
        JSONObject layers=data.optJSONObject("layers");
        int total=0;
        if (layers!=null) for (String kind:Arrays.asList("zones", "off_limit_areas", "vf_off_areas", "channels", "gate_areas",
                "custom_areas")) {
            JSONArray list=layers.optJSONArray(kind);
            if (list==null) continue;
            for (int i=0;i<list.length()&&i<128;i++) {
                JSONObject shape=list.optJSONObject(i);
                if (shape==null) continue;
                float[] points=path(shape.optString("path_d"));
                total+=points.length;
                if (total>100000) throw new IllegalArgumentException("Map too large");
                if (points.length<4) continue;
                JSONArray centroid=shape.optJSONArray("centroid");
                out.shapes.add(new Shape(kind, shape.optString("name"), shape.optInt("id"), points, centroid==null?points[0]
                        :(float) centroid.optDouble(0), centroid==null?points[1]:(float) centroid.optDouble(1)));
                for (int p=0;p<points.length;p+=2) {
                    out.minX=Math.min(out.minX, points[p]);
                    out.maxX=Math.max(out.maxX, points[p]);
                    out.minY=Math.min(out.minY, points[p+1]);
                    out.maxY=Math.max(out.maxY, points[p+1]);
                }
            }
        }
        JSONObject station=data.optJSONObject("station");
        if (station!=null) {
            out.stationX=(float) station.optDouble("x", Double.NaN);
            out.stationY=(float) station.optDouble("y", Double.NaN);
        }
        if (out.shapes.isEmpty()||out.maxX<=out.minX||out.maxY<=out.minY) throw new IllegalArgumentException("Empty map");
        return out;
    }

    static float[] path(String path) {
        if (path.length()>500000||path.replaceAll("[-+0-9.eE,\\sMLZ]", "")
                .length()!=0) throw new IllegalArgumentException("Unsupported path");
        Matcher tokens=Pattern.compile("[MLZ]|[-+]?(?:\\d*\\.\\d+|\\d+)(?:[eE][-+]?\\d+)?").matcher(path);
        List<Float> points=new ArrayList<>();
        boolean started=false;
        int count=0;
        while (tokens.find()) {
            String t=tokens.group();
            if (t.equals("M")) {
                if (started) throw new IllegalArgumentException("Compound path unsupported");
                started=true;
                continue;
            }
            if (t.equals("L")||t.equals("Z")) continue;
            if (!started||++count>20000) throw new IllegalArgumentException("Invalid path");
            float n=Float.parseFloat(t);
            if (!Float.isFinite(n)||Math.abs(n)>10000000) throw new IllegalArgumentException("Invalid coordinate");
            points.add(n);
        }
        if (points.size()%2!=0) throw new IllegalArgumentException("Incomplete point");
        float[] out=new float[points.size()];
        for (int i=0;i<out.length;i++) out[i]=points.get(i);
        return out;
    }

    static float[] trail(JSONObject payload) {
        JSONArray segments=payload.optJSONArray("trail_segments");
        List<Float> points=new ArrayList<>();
        if (segments!=null) for (int s=0;s<segments.length()&&s<128;s++) {
            JSONArray segment=segments.optJSONArray(s);
            if (segment==null) continue;
            points.add(Float.NaN);
            points.add(Float.NaN);
            int stride=Math.max(1, (int) Math.ceil(segment.length()/1024.0));
            for (int i=0;i<segment.length()&&points.size()<16000;i+=stride) {
                JSONArray p=segment.optJSONArray(i);
                if (p==null) continue;
                float x=(float) p.optDouble(0, Double.NaN), y=(float) p.optDouble(1, Double.NaN);
                if (Float.isFinite(x)&&Float.isFinite(y)) {
                    points.add(x);
                    points.add(y);
                }
            }
        }
        float[] result=new float[points.size()];
        for (int i=0;i<result.length;i++) result[i]=points.get(i);
        return result;
    }

    static boolean mowMapMatches(Object response, JSONObject data) {
        if (!(response instanceof JSONObject)) return false;
        JSONObject map=((JSONObject) response).optJSONObject("map");
        if (map==null||!map.optString("revision").equals(data.optString("expected_revision"))) return false;
        JSONArray zones=map.optJSONArray("zones"), selected=data.optJSONArray("zones");
        if (zones==null||selected==null) return false;
        Set<Integer> valid=new HashSet<>();
        for (int i=0;i<zones.length();i++) {
            JSONObject zone=zones.optJSONObject(i);
            if (zone!=null) valid.add(zone.optInt("id"));
        }
        for (int i=0;i<selected.length();i++) if (!valid.contains(selected.optInt(i))) return false;
        return true;
    }

}
