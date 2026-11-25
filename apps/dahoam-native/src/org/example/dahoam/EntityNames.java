package org.example.dahoam;

import org.json.JSONObject;

/** Resolve presentation names without changing HA identity or KNX route metadata. */
final class EntityNames {
    /** Placeholder names such as "..." from ETS are no names; use the fallback instead. */
    /** Short label inside a room: "KNX Büro Felix Licht an" in Büro Felix reads "Licht an". Never returns an empty label. */
    static String inRoom(String name, String room) {
        String full=name==null?"":name.trim(), n=full;
        if (n.regionMatches(true, 0, "KNX ", 0, 4)) n=n.substring(4).trim();
        String r=room==null?"":room.trim();
        if (!r.isEmpty()&&n.length()>r.length()&&n.regionMatches(true, 0, r, 0, r.length())
                &&!Character.isLetterOrDigit(n.charAt(r.length()))) n=n.substring(r.length()).replaceAll("^[\\s:·\\-–]+", "");
        return n.isEmpty()?full:n;
    }

    static String readable(String name, String fallback) {
        String n=name==null?"":name.trim();
        return n.replaceAll("[.…·\\-_\\s]", "").isEmpty()?fallback:n;
    }

    /** Icon by HA device class for sensors, or "" to keep the domain icon. */
    static String sensorIcon(String deviceClass) {
        switch (deviceClass==null?"":deviceClass) {
            case "door": case "window": case "opening": case "garage_door": return "door";
            case "temperature": case "humidity": return "climate";
            case "power": case "energy": case "current": case "voltage": return "energy";
            case "battery": return "battery";
            case "motion": case "occupancy": case "presence": return "person";
            case "illuminance": return "sun";
            case "smoke": case "gas": case "carbon_monoxide": case "safety": case "problem": case "tamper": case "moisture": return "shield";
            case "wind_speed": return "wind";
            case "power_factor": case "apparent_power": case "reactive_power": return "energy";
            default: return "";
        }
    }

    static String name(Config config, String entity, JSONObject state, String fallback) {
        JSONObject model=config.haEntities().optJSONObject(entity);
        if (model!=null) {
            String local=model.optString("name").trim();
            if (model.optBoolean("name_override")&&!local.isEmpty()) return local;
            if (EntitySync.source(model).equals("knx")) {
                String binding=config.binding(model.optString("knx_uid")).optString("name").trim();
                if (!binding.isEmpty()) return binding;
            }
        }
        JSONObject attrs=state==null?null:state.optJSONObject("attributes");
        String live=attrs==null?"":attrs.optString("friendly_name").trim();
        if (!live.isEmpty()) return live;
        String saved=model==null?"":model.optString("name").trim();
        if (!saved.isEmpty()) return saved;
        return fallback==null||fallback.trim().isEmpty()?entity:fallback;
    }
}
