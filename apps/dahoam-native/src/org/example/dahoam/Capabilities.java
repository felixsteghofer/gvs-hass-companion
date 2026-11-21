package org.example.dahoam;
import java.util.*;
import org.json.*;

/** Only commands corroborated against vendor conversion code; no arbitrary writes. */
final class Capabilities {
    static boolean light(String f) {
        return Arrays.asList("1", "2", "3", "4", "5", "6", "7", "8", "9").contains(f);
    }

    static boolean brightness(String f) {
        return Arrays.asList("4", "5", "9").contains(f);
    }

    static boolean relativeBrightness(String f) {
        return f.equals("3")||f.equals("5");
    }

    static boolean cover(String f) {
        return Arrays.asList("10", "11", "12", "13", "14").contains(f);
    }

    static boolean stop(JSONObject object, String key, String value) {
        return cover(object.optString("ofun"))&&key.equals("c02")&&value.equals("33");
    }

    static boolean climate(String f) {
        return Arrays.asList("17", "18", "19", "20", "21", "22", "23", "24").contains(f);
    }

    static String category(String f) {
        return light(f)?"Licht":cover(f)?"Beschattung":climate(f)?"Raumklima":f.equals("44")?"Szenen":KnxTypes.category(f);
    }

    static double number(JSONObject o, String k, double fallback) {
        try {
            double n=Double.parseDouble(o.optString(k));
            return Double.isFinite(n)?n:fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    static double min(JSONObject o, String key) {
        String f=o.optString("ofun");
        if (KnxTypes.music(f)&&key.equals("c05")) return KnxTypes.minimum(o);
        if (key.equals("c04")&&f.equals("9")) return number(o, "ospmin", 0);
        if (key.equals("c03")&&f.equals("19")) return number(o, "ospmin", 16);
        if (key.equals("c03")&&brightness(f)&&!f.equals("9")) return number(o, "ospmin", 0);
        return 0;
    }

    static double max(JSONObject o, String key) {
        String f=o.optString("ofun");
        if (KnxTypes.music(f)&&key.equals("c05")) return KnxTypes.maximum(o);
        if (key.equals("c04")&&f.equals("9")) return number(o, "ospmax", 10000);
        if (key.equals("c03")&&f.equals("19")) return number(o, "ospmax", 32);
        if (key.equals("c03")&&brightness(f)&&!f.equals("9")) return number(o, "ospmax", 100);
        return 100;
    }

    static boolean allowed(JSONObject o, String key, String value, int protection) {
        String f=o.optString("ofun");
        double n;
        try {
            n=Double.parseDouble(value);
        } catch (Exception e) {
            return false;
        }
        if (!Double.isFinite(n)) return false;
        if (KnxTypes.supported(f)) return KnxTypes.allowed(o, key, value);
        if (light(f)&&key.equals("c01")) return value.equals("0")||value.equals("1");
        if (relativeBrightness(f)&&key.equals("c02")) return Arrays.asList("0", "1", "2").contains(value);
        if (brightness(f)&&key.equals("c03")) return n==Math.rint(n)&&n>=min(o, key)&&n<=max(o, key);
        if (f.equals("9")&&key.equals("c04")) return n==Math.rint(n)&&n>=min(o, key)&&n<=max(o, key);
        if (f.equals("44")&&key.equals("c02")) return value.equals("1");
        if (cover(f)&&key.equals("c02")) return Arrays.asList("17", "18", "33", "65", "66").contains(value);
        if (CoverCommands.position(f)&&key.equals("c03")||f.equals("14")&&key.equals("c04")) return n==Math.rint(n)&&n>=0&&n<=100;
        if (f.equals("19")&&key.equals("c04")) {
            int bits=(int) number(o, "ocfg", 0);
            return (bits&4)!=0&&(protection&4)==0&&((value.equals("1")&&(bits&1024)!=0)||(value.equals("2")&&(bits&2048)!=0));
        }
        if (f.equals("19")&&key.equals("c05")) {
            int bits=(int) number(o, "ocfg", 0);
            return (bits&8)!=0&&(protection&8)==0&&Arrays.asList("0", "1", "2", "3").contains(value);
        }
        if (f.equals("19")&&key.equals("c03")) {
            int bits=(int) number(o, "ocfg", 0);
            double step=(bits&32768)!=0?1:.5;
            return (bits&16384)!=0&&(protection&2)==0&&n>=min(o, key)&&n<=max(o, key)
                    &&Math.abs((n-min(o, key))/step-Math.rint((n-min(o, key))/step))<.001;
        }
        return false;
    }
}
