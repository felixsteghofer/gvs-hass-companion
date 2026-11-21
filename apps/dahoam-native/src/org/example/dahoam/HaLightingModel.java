package org.example.dahoam;
import org.json.*;
import java.util.*;

/** 34 independent RGB channels; effects/fades are software timed, never native c04 units. */
final class HaLightingModel {
    static final List<String> EFFECTS=Arrays.asList("off", "Panel default", "Breathing", "Twinkle", "Color cycle", "Rainbow",
            "White gradient");
    private final JSONObject overrides;
    private final int[] start=new int[34], last=new int[34];
    private final long[] since=new long[34];
    private final boolean[] adopted=new boolean[6];
    private final long[] revisions=new long[6];
    private long revision;
    HaLightingModel(JSONObject prefs) throws JSONException {
        validate(prefs);
        overrides=prefs==null?new JSONObject()
                :new JSONObject(prefs.optJSONObject("overrides")==null?"{}":prefs.getJSONObject("overrides").toString());
        JSONArray managed=prefs==null?null:prefs.optJSONArray("managed");
        if (managed!=null) for (int i=0;i<6;i++) adopted[i]=managed.getBoolean(i);
    }

    static String id(int i) {
        return i<4?"button_"+(i+1):"pixel_"+(i-3);
    }

    static int index(String id) {
        for (int i=0;i<34;i++) if (id(i).equals(id)) return i;
        return -1;
    }

    static int group(int i) {
        return i<4?i:i<19?4:5;
    }

    static void integer(Object raw, int lo, int hi) throws JSONException {
        if (!(raw instanceof Number)||!Double.isFinite(((Number) raw).doubleValue())||((Number) raw).doubleValue()!=((Number) raw)
                .intValue()||((Number) raw).intValue()<lo||((Number) raw).intValue()>hi) throw new JSONException("Invalid integer");
    }

    static void validate(JSONObject p) throws JSONException {
        if (p==null) return;
        Iterator<String> keys=p.keys();
        while (keys.hasNext()) if (!Arrays.asList("overrides", "managed")
                .contains(keys.next())) throw new JSONException("Invalid LED preferences");
        if (p.has("managed")) {
            JSONArray managed=p.getJSONArray("managed");
            if (managed.length()!=6) throw new JSONException("Invalid LED management");
            for (int i=0;i<6;i++) if (!(managed.get(i) instanceof Boolean)) throw new JSONException("Invalid LED management");
        }
        JSONObject values=p.optJSONObject("overrides");
        if (p.has("overrides")&&values==null) throw new JSONException("Invalid LED overrides");
        if (values==null) return;
        keys=values.keys();
        while (keys.hasNext()) {
            String key=keys.next();
            if (index(key)<0) throw new JSONException("Invalid LED identity");
            JSONObject v=values.getJSONObject(key);
            Iterator<String> fields=v.keys();
            while (fields.hasNext()) if (!Arrays.asList("on", "rgb", "brightness", "effect", "transition")
                    .contains(fields.next())) throw new JSONException("Invalid LED field");
            if (!(v.get("on") instanceof Boolean)) throw new JSONException("Invalid LED switch");
            integer(v.get("rgb"), 0, 0xffffff);
            integer(v.get("brightness"), 0, 255);
            if (!EFFECTS.contains(v.getString("effect"))||v.getString("effect")
                    .equals("Panel default")) throw new JSONException("Invalid effect");
            Object raw=v.opt("transition");
            double n=raw instanceof Number?((Number) raw).doubleValue():Double.NaN;
            if (!Double.isFinite(n)||n<0||n>300) throw new JSONException("Invalid fade");
        }
    }

    synchronized JSONObject json() throws JSONException {
        return new JSONObject().put("overrides", new JSONObject(overrides.toString())).put("managed", new JSONArray(adopted));
    }

    synchronized long[] revisions() {
        return revisions.clone();
    }

    static boolean[] affected(String id) {
        boolean[] result=new boolean[6];
        if (id.equals("ambient")) {
            result[4]=result[5]=true;
        } else {
            int i=index(id);
            if (i<0) throw new IllegalArgumentException();
            result[group(i)]=true;
        }
        return result;
    }

    synchronized void command(JSONObject event, int[] baseline, long now) throws JSONException {
        Iterator<String> keys=event.keys();
        while (keys.hasNext()) if (!Arrays.asList("kind", "command_id", "light_id", "action", "rgb", "brightness", "transition", "effect")
                .contains(keys.next())) throw new JSONException("Invalid command field");
        String light=event.getString("light_id"), action=event.getString("action");
        if (index(light)<0&&!light.equals("ambient")||!Arrays.asList("turn_on", "turn_off", "restore")
                .contains(action)) throw new JSONException("Invalid LED action");
        JSONArray rgb=event.optJSONArray("rgb");
        if (event.has("rgb")) {
            if (rgb==null||rgb.length()!=3) throw new JSONException("Invalid RGB");
            for (int i=0;i<3;i++) integer(rgb.get(i), 0, 255);
        }
        if (event.has("brightness")) integer(event.get("brightness"), 0, 255);
        Object duration=event.opt("transition");
        double seconds=duration==null?0:duration instanceof Number?((Number) duration).doubleValue():Double.NaN;
        if (!Double.isFinite(seconds)||seconds<0||seconds>300) throw new JSONException("Invalid fade");
        String effect=event.optString("effect", "off");
        if (!EFFECTS.contains(effect)||effect.equals("Panel default")) throw new JSONException("Invalid effect");
        int[] current=render(baseline, now);
        revision++;
        for (int i=0;i<34;i++) if (light.equals(id(i))||light.equals("ambient")&&i>=4) {
            int g=group(i);
            adopted[g]=true;
            revisions[g]=revision;
            start[i]=current[i];
            since[i]=now;
            if (action.equals("restore")) {
                overrides.remove(id(i));
                continue;
            }
            JSONObject old=overrides.optJSONObject(id(i));
            int prior=current[i], max=Math.max((prior>>16)&255, Math.max((prior>>8)&255, prior&255));
            int color=old==null?(max==0?0xffffff:normalize(prior, max)):old.getInt("rgb"), level=old==null?(max==0?51:max)
                    :old.getInt("brightness");
            if (rgb!=null) color=rgb.getInt(0)<<16|rgb.getInt(1)<<8|rgb.getInt(2);
            if (event.has("brightness")) level=event.getInt("brightness");
            overrides.put(id(i), new JSONObject().put("on", action.equals("turn_on")&&level>0).put("rgb", color).put("brightness", level)
                    .put("effect", effect).put("transition", seconds));
        }
    }

    static int normalize(int color, int max) {
        if (max==0) return 0xffffff;
        return (((color>>16)&255)*255/max)<<16|(((color>>8)&255)*255/max)<<8|(color&255)*255/max;
    }

    static int scaled(int color, double scale) {
        return ((int) Math.round(((color>>16)&255)*scale))<<16|((int) Math.round(((color>>8)&255)*scale))<<8|(int) Math.round((color&255)*scale);
    }

    static int mix(int a, int b, double f) {
        int out=0;
        for (int shift:new int[]{0, 8, 16}) out|=((int) Math.round(((a>>shift)&255)*(1-f)+((b>>shift)&255)*f))<<shift;
        return out;
    }

    static int rainbow(double turns) {
        double h=(turns-Math.floor(turns))*6;
        int x=(int) Math.round(255*(1-Math.abs(h%2-1)));
        switch ((int) h) {
            case 0:
                return 0xff0000|x<<8;
            case 1:
                return x<<16|0xff00;
            case 2:
                return 0xff00|x;
            case 3:
                return x<<8|255;
            case 4:
                return x<<16|255;
            default:
                return 0xff0000|x;
        }
    }

    synchronized int[] render(int[] baseline, long now) {
        if (baseline.length!=34) throw new IllegalArgumentException();
        int[] out=baseline.clone();
        for (int i=0;i<34;i++) {
            JSONObject v=overrides.optJSONObject(id(i));
            if (v==null) continue;
            int color=v.optInt("rgb"), brightness=v.optInt("brightness");
            double seconds=Math.max(0, now-since[i])/1000.0;
            String effect=v.optString("effect");
            double factor=1;
            if (effect.equals("Breathing")) factor=.1+.9*(1-Math.cos(seconds*Math.PI/8))/2;
            if (effect.equals("Twinkle")) factor=((long)(seconds*2)%2==0)?1:0;
            if (effect.equals("Color cycle")
                    ||effect.equals("Rainbow")) color=rainbow(seconds/3+(effect.equals("Rainbow")&&i>=4?(i-4)/30.0:0));
            if (effect.equals("White gradient")) {
                color=0xffffff;
                factor=i<4?1:.1+.9*(1+Math.cos((i-4)*Math.PI/15))/2;
            }
            int target=v.optBoolean("on")?scaled(color, brightness/255.0*factor):0;
            double fade=v.optDouble("transition");
            out[i]=fade>0&&seconds<fade?mix(start[i], target, seconds/fade):target;
            last[i]=out[i];
        }
        return out;
    }

    synchronized String[] frames(int[] baseline, boolean localManaged, long now) {
        int[] values=render(baseline, now);
        String[] frames=new String[6];
        boolean ambient=localManaged||adopted[4]||adopted[5];
        for (int i=4;i<34;i++) ambient|=overrides.has(id(i));
        for (int g=0;g<6;g++) {
            boolean owned=localManaged||adopted[g]||(g<4?overrides.has(id(g)):ambient);
            if (!owned) continue;
            if (g<4) frames[g]=LightingPrefs.command(g, values[g]);
            else {
                StringBuilder s=new StringBuilder("uid=3."+(g-3)+",ofun=3,c03=");
                for (int i=0;i<15;i++) {
                    if (i>0) s.append(',');
                    s.append(values[4+(g-4)*15+i]);
                }
                frames[g]=s.toString();
            }
        }
        return frames;
    }

    synchronized JSONArray status(int[] actual, boolean[] known) throws JSONException {
        JSONArray rows=new JSONArray();
        for (int output=0;output<35;output++) {
            boolean aggregate=output==4;
            int index=output<4?output:output-1;
            String id=aggregate?"ambient":id(index);
            int begin=aggregate?4:index, end=aggregate?34:index+1;
            boolean applied=true, on=false, mixed=false;
            long r=0, g=0, b=0;
            String effect=null;
            int first=actual[begin];
            for (int i=begin;i<end;i++) {
                applied&=known[i];
                on|=actual[i]!=0;
                r+=(actual[i]>>16)&255;
                g+=(actual[i]>>8)&255;
                b+=actual[i]&255;
                JSONObject v=overrides.optJSONObject(id(i));
                String e=v==null?"Panel default":v.optString("effect", "off");
                if (effect==null) effect=e;
                else if (!effect.equals(e)) {
                    effect="off";
                    mixed=true;
                }
                mixed|=actual[i]!=first;
            }
            int color=(int)(r/(end-begin))<<16|(int)(g/(end-begin))<<8|(int)(b/(end-begin)),
                    level=Math.max((color>>16)&255, Math.max((color>>8)&255, color&255)), rgb=normalize(color, level);
            rows.put(new JSONObject().put("light_id", id).put("on", applied?on:JSONObject.NULL).put("brightness", level)
                    .put("rgb", new JSONArray().put(rgb>>16&255).put(rgb>>8&255).put(rgb&255)).put("effect", effect).put("applied", applied)
                    .put("mixed", mixed));
        }
        return rows;
    }
}
