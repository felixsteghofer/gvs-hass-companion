package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Read-only cache of cards owned by the selected HA profile. */
final class RoomLighting {
    static String error(JSONObject error) {
        String code=error.optString("code"), message=error.optString("message");
        if (code.equals("busy")) return "Eine Dimmaktion läuft bereits. Bitte kurz warten.";
        if (message.equals("No currently lit compatible lights")) return "Keine eingeschaltete dimmbare Leuchte verfügbar.";
        if (message.contains("configured KNX relative route")) return "KNX-Dimmzuordnung ist nicht mehr gültig. Bitte in HA prüfen.";
        if (message.startsWith("Card changed")||message.startsWith("Profile changed")) return "Karte wurde geändert. Bitte erneut öffnen.";
        if (code.equals("card_action_failed")
                ||code.equals("knx_send_failed")) return "KNX-Dimmen konnte nicht bestätigt werden. Bitte HA-Verbindung prüfen.";
        return "Home Assistant hat die Kartenaktion abgelehnt.";
    }

    static boolean is(JSONObject card) {
        return "native:room_lighting".equals(card.optString("native_type"));
    }

    static JSONArray parse(JSONArray cards) throws JSONException {
        JSONArray result=new JSONArray();
        if (cards==null) return result;
        if (cards.length()>32) throw new JSONException("Too many cards");
        Set<String> ids=new HashSet<>();
        for (int i=0;i<cards.length();i++) {
            JSONObject c=cards.getJSONObject(i);
            if (!"room_lighting".equals(c.getString("type"))||!c.getString("id").matches("[a-z0-9_]{1,64}")
                    ||!ids.add(c.getString("id"))) throw new JSONException("Invalid card");
            if (!c.getString("scene_on").matches("scene\\.[a-z0-9_]+")||!c.getString("scene_off").matches("scene\\.[a-z0-9_]+")
                    ||!c.getString("revision").matches("[a-f0-9]{64}")) throw new JSONException("Invalid card reference");
            c.getString("name");
            c.getString("room");
            c.getBoolean("favorite");
            c.getBoolean("scene_on_allowed");
            c.getBoolean("scene_off_allowed");
            JSONArray lights=c.getJSONArray("lights"), controls=c.getJSONArray("controllable");
            Set<String> seen=new HashSet<>();
            for (int n=0;n<lights.length();n++) if (!lights.getString(n).matches("light\\.[a-z0-9_]+")
                    ||!seen.add(lights.getString(n))) throw new JSONException("Invalid card light");
            for (int n=0;n<controls.length();n++) if (!seen.contains(controls.getString(n))) throw new JSONException("Control outside card");
            result.put(new JSONObject(c.toString()).put("native_type", "native:room_lighting").put("source_card", c.getString("id")));
        }
        return result;
    }

    static List<JSONObject> in(Config config, String room, boolean favorites) {
        List<JSONObject> result=new ArrayList<>();
        JSONArray cards=config.data.optJSONArray("ha_cards");
        if (cards!=null) for (int i=0;i<cards.length();i++) {
            JSONObject c=cards.optJSONObject(i);
            if (c!=null&&(favorites?c.optBoolean("favorite"):room.equals("ha:"+c.optString("room")))) result.add(c);
        }
        return result;
    }

    static String power(JSONObject card, Map<String, JSONObject> states) {
        JSONArray lights=card.optJSONArray("lights");
        boolean all=lights!=null&&lights.length()>0;
        for (int i=0;lights!=null&&i<lights.length();i++) {
            JSONObject s=states.get(lights.optString(i));
            String value=s==null?"unknown":s.optString("state");
            if (value.equals("on")) return "on";
            if (!value.equals("off")) all=false;
        }
        return all?"off":"unknown";
    }

    static double temperature(JSONObject card, Map<String, JSONObject> states) {
        double value=Double.NaN;
        JSONArray lights=card.optJSONArray("controllable");
        for (int i=0;lights!=null&&i<lights.length();i++) {
            JSONObject state=states.get(lights.optString(i)), a=HaCommands.attrs(state);
            if (state==null||!state.optString("state").equals("on")||!HaCommands.has(a, "supported_color_modes", "color_temp")) continue;
            double next=a.optDouble("color_temp_kelvin", Double.NaN);
            if (!Double.isFinite(next)||Double.isFinite(value)&&Math.abs(value-next)>1) return Double.NaN;
            value=next;
        }
        return value;
    }

    static double[] temperatures(JSONObject card, Map<String, JSONObject> states) {
        double min=0, max=10000;
        boolean found=false;
        JSONArray lights=card.optJSONArray("controllable");
        for (int i=0;lights!=null&&i<lights.length();i++) {
            JSONObject s=states.get(lights.optString(i));
            JSONObject a=HaCommands.attrs(s);
            if (s==null||!s.optString("state").equals("on")||!HaCommands.has(a, "supported_color_modes", "color_temp")) continue;
            min=Math.max(min, a.optDouble("min_color_temp_kelvin", 2000));
            max=Math.min(max, a.optDouble("max_color_temp_kelvin", 6500));
            found=true;
        }
        return found&&max>min?new double[]{min, max}:null;
    }
}
