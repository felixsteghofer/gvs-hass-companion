package org.example.dahoam;

import org.json.*;
import java.util.*;

/** App-owned extension lighting; RGB is scaled before encoding, never a KNX command. */
final class LightingPrefs {
    final JSONObject data;
    final boolean indicators, ambient, follow, night;
    final int brightness, nightBrightness, standbyBrightness, nightStart, nightEnd, ambientColor, offColor, unknownColor;
    LightingPrefs(JSONObject value) {
        data=value==null?new JSONObject():value;
        indicators=data.optBoolean("indicators", false);
        ambient=data.optBoolean("ambient", false);
        follow=data.optBoolean("follow_state", true);
        night=data.optBoolean("night", true);
        brightness=data.optInt("brightness", 20);
        nightBrightness=data.optInt("night_brightness", 5);
        standbyBrightness=data.optInt("standby_brightness", 2);
        nightStart=data.optInt("night_start", 22);
        nightEnd=data.optInt("night_end", 7);
        ambientColor=data.optInt("ambient_color", 0xffa040);
        offColor=data.optInt("off_color", 0x202040);
        unknownColor=data.optInt("unknown_color", 0x604020);
    }

    int color(int button) {
        JSONArray colors=data.optJSONArray("button_colors");
        return colors==null?0x00c8a0:colors.optInt(button-1, 0x00c8a0);
    }

    int level(int hour, boolean standby) {
        int level=night&&inNight(hour)?nightBrightness:brightness;
        return standby?Math.min(level, standbyBrightness):level;
    }

    boolean inNight(int hour) {
        if (nightStart==nightEnd) return true;
        return nightStart<nightEnd?hour>=nightStart&&hour<nightEnd:hour>=nightStart||hour<nightEnd;
    }

    static int scale(int rgb, int percent) {
        if (rgb<0||rgb>0xffffff||percent<0||percent>100) throw new IllegalArgumentException("Invalid RGB/brightness");
        int r=((rgb>>16)&255)*percent/100, g=((rgb>>8)&255)*percent/100, b=(rgb&255)*percent/100;
        return r<<16|g<<8|b;
    }

    int[] colors(int hour, boolean standby, Boolean[] states) {
        int[] out=new int[6];
        int level=level(hour, standby);
        for (int i=0;i<4;i++) {
            int rgb=color(i+1);
            if (follow&&states!=null&&i<states.length) rgb=states[i]==null?unknownColor:states[i]?rgb:offColor;
            out[i]=indicators?scale(rgb, level):0;
        }
        out[4]=out[5]=ambient?scale(ambientColor, level):0;
        return out;
    }

    static String command(int index, int rgb) {
        if (index<0||index>5||rgb<0||rgb>0xffffff) throw new IllegalArgumentException("Invalid light output");
        if (index<4) return "uid=2."+(index+1)+",ofun=2,c03="+rgb+",c04=0";
        StringBuilder out=new StringBuilder("uid=3."+(index-3)+",ofun=3,c03=");
        for (int i=0;i<15;i++) {
            if (i>0) out.append(',');
            out.append(rgb);
        }
        return out.toString();
    }

    static void validate(JSONObject value) throws JSONException {
        if (value==null) return;
        for (String key:Arrays.asList("indicators", "ambient", "follow_state", "night")) if (value.has(key)
                &&!(value.opt(key) instanceof Boolean)) throw new JSONException("Invalid lighting switch");
        for (String key:Arrays.asList("brightness", "night_brightness", "standby_brightness")) integer(value, key, 0, 100);
        for (String key:Arrays.asList("night_start", "night_end")) integer(value, key, 0, 23);
        for (String key:Arrays.asList("ambient_color", "off_color", "unknown_color")) integer(value, key, 0, 0xffffff);
        if (value.has("button_colors")) {
            JSONArray colors=value.optJSONArray("button_colors");
            if (colors==null||colors.length()!=4) throw new JSONException("Four button colors required");
            for (int i=0;i<4;i++) {
                Object raw=colors.opt(i);
                if (!(raw instanceof Number)||!Double.isFinite(((Number) raw).doubleValue())||((Number) raw).doubleValue()!=((Number) raw)
                        .intValue()||((Number) raw).intValue()<0||((Number) raw)
                        .intValue()>0xffffff) throw new JSONException("Invalid button color");
            }
        }
    }

    private static void integer(JSONObject value, String key, int min, int max) throws JSONException {
        if (!value.has(key)) return;
        Object raw=value.opt(key);
        double n=raw instanceof Number?((Number) raw).doubleValue():Double.NaN;
        if (!Double.isFinite(n)||n!=Math.rint(n)||n<min||n>max) throw new JSONException("Invalid lighting "+key);
    }
}
