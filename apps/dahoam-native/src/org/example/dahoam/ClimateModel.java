package org.example.dahoam;
import org.json.*;
/** Bounded, exact single/range setpoints; an unavailable target is never invented. */
final class ClimateModel {
    static String unit(JSONObject attrs, String systemUnit) {
        return attrs.optString("temperature_unit", systemUnit);
    }

    static boolean isRange(JSONObject state) {
        JSONObject a=HaCommands.attrs(state);
        return HaCommands.feature(a, 2)
                &&(!HaCommands.feature(a, 1)||state!=null&&state.optString("state").equals("heat_cool")
                ||!Double.isFinite(a.optDouble("temperature", Double.NaN))&&Double.isFinite(a.optDouble("target_temp_low", Double.NaN))
                &&Double.isFinite(a.optDouble("target_temp_high", Double.NaN)));
    }

    static double step(JSONObject a) {
        return a.optDouble("target_temp_step", .5);
    }

    static boolean target(JSONObject a, JSONObject data) {
        double min=a.optDouble("min_temp", 7), max=a.optDouble("max_temp", 35), step=step(a);
        if (!Double.isFinite(min)||!Double.isFinite(max)||max<=min||!Double.isFinite(step)||step<=0) return false;
        if (data.has("temperature")) return HaCommands.feature(a, 1)&&data.length()==1&&number(data, "temperature", min, max, step);
        return HaCommands.feature(a, 2)&&data.length()==2&&HaCommands.keys(data, "target_temp_low", "target_temp_high")
                &&number(data, "target_temp_low", min, max, step)&&number(data, "target_temp_high", min, max, step)
                &&data.optDouble("target_temp_low")<=data.optDouble("target_temp_high");
    }

    private static boolean number(JSONObject data, String key, double min, double max, double step) {
        double n=data.optDouble(key, Double.NaN);
        return data.opt(key) instanceof Number&&Double.isFinite(n)&&n>=min&&n<=max&&Math.abs((n-min)/step-Math.rint((n-min)/step))<.001;
    }

    static JSONObject adjusted(JSONObject a, String key, int direction) {
        JSONObject result=new JSONObject();
        double value=a.optDouble(key, Double.NaN), step=step(a);
        if (!Double.isFinite(value)||!Double.isFinite(step)||step<=0) return result;
        try {
            if (key.equals("temperature")) result.put(key, Math.rint((value+direction*step)*1000000)/1000000);
            else {
                result.put("target_temp_low", a.optDouble("target_temp_low", Double.NaN));
                result.put("target_temp_high", a.optDouble("target_temp_high", Double.NaN));
                result.put(key, Math.rint((value+direction*step)*1000000)/1000000);
            }
        } catch (JSONException invalid) {
            return new JSONObject();
        }
        return result;
    }
}
