package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Local knob assignments; only enumerated numeric actions, never arbitrary services. */
final class RotaryPrefs {
    static final List<String> ACTIONS=Arrays.asList("brightness", "white", "position", "tilt", "temperature", "volume", "percentage",
            "value");
    final JSONObject data;
    RotaryPrefs(JSONObject value) {
        data=value==null?new JSONObject():value;
    }

    int counts() {
        return data.optInt("counts_per_step", 1);
    }

    int multiplier() {
        return data.optInt("step_multiplier", 1);
    }

    boolean reverse() {
        return data.optBoolean("reverse", false);
    }

    String generalTarget() {
        JSONObject g=data.optJSONObject("general");
        return g==null?"":g.optString("target");
    }

    String generalAction() {
        JSONObject g=data.optJSONObject("general");
        return g==null?"none":g.optString("action", "none");
    }

    String focused(String target) {
        JSONObject d=data.optJSONObject("devices");
        return d==null?"auto":d.optString(target, "auto");
    }

    static boolean target(String value) {
        return value.matches("ha:[a-z_]+\\.[a-z0-9_]+")||value.matches("knx:[0-9]+\\.[0-9]+");
    }

    static void validate(JSONObject value) throws JSONException {
        if (value==null) return;
        for (String key:Arrays.asList("counts_per_step", "step_multiplier")) if (value.has(key)
                &&(!(value.opt(key) instanceof Number)
                ||value.optDouble(key)!=value.optInt(key))) throw new JSONException("Invalid rotary step");
        RotaryPrefs p=new RotaryPrefs(value);
        if (!Arrays.asList(1, 2, 4, 8).contains(p.counts())||!Arrays.asList(1, 2, 5).contains(p.multiplier())||value.has("reverse")
                &&!(value.opt("reverse") instanceof Boolean)) throw new JSONException("Invalid rotary calibration");
        if (value.has("general")) {
            JSONObject general=value.optJSONObject("general");
            if (general==null) throw new JSONException("Invalid general rotary mapping");
            String target=general.optString("target"), action=general.optString("action", "none");
            if (!target.isEmpty()&&!target(target)||!action.equals("none")
                    &&(!ACTIONS.contains(action)||target.isEmpty())) throw new JSONException("Invalid general rotary action");
        }
        if (value.has("devices")) {
            JSONObject devices=value.optJSONObject("devices");
            if (devices==null||devices.length()>2000) throw new JSONException("Invalid rotary device mappings");
            Iterator<String> ids=devices.keys();
            while (ids.hasNext()) {
                String id=ids.next(), action=devices.optString(id);
                if (!target(id)||!ACTIONS.contains(action)&&!Arrays.asList("auto", "general", "none")
                        .contains(action)) throw new JSONException("Invalid focused rotary action");
            }
        }
    }
}
