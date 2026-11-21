package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Four local short/long assignments, optionally overridden for an open entity. */
final class ButtonPrefs {
    final JSONObject data;
    ButtonPrefs(JSONObject value) {
        data=value==null?new JSONObject():value;
    }

    static String slot(int number, boolean hold) {
        if (number<1||number>4) throw new IllegalArgumentException("Button index");
        return number+(hold?"_long":"_short");
    }

    JSONObject local(String focus, int number, boolean hold) {
        JSONObject group=focus.isEmpty()?data.optJSONObject("general"):data.optJSONObject("devices")==null?null
                :data.optJSONObject("devices").optJSONObject(focus);
        JSONObject binding=group==null?null:group.optJSONObject(slot(number, hold));
        return binding==null?object(focus.isEmpty()?"none":"general"):binding;
    }

    JSONObject resolve(String focus, int number, boolean hold) {
        JSONObject binding=local(focus, number, hold);
        return binding.optString("type").equals("general")?local("", number, hold):binding;
    }

    static JSONObject object(String type) {
        JSONObject result=new JSONObject();
        try {
            result.put("type", type);
        } catch (Exception ignored) {
            Logs.ignored("ButtonPrefs.object", ignored);
        }
        return result;
    }

    static boolean target(String value) {
        return RotaryPrefs.target(value)||CardButtons.target(value);
    }

    static void validate(JSONObject data) throws JSONException {
        if (data==null) return;
        if (data.has("general")) group(data.getJSONObject("general"), false);
        if (data.has("devices")) {
            JSONObject devices=data.getJSONObject("devices");
            if (devices.length()>2000) throw new JSONException("Too many button contexts");
            Iterator<String> keys=devices.keys();
            while (keys.hasNext()) {
                String key=keys.next();
                if (!target(key)) throw new JSONException("Invalid button context");
                group(devices.getJSONObject(key), true);
            }
        }
    }

    private static void group(JSONObject group, boolean focused) throws JSONException {
        Iterator<String> keys=group.keys();
        while (keys.hasNext()) {
            String slot=keys.next();
            if (!slot.matches("[1-4]_(short|long)")) throw new JSONException("Invalid button slot");
            JSONObject binding=group.getJSONObject(slot);
            String type=binding.optString("type"), target=binding.optString("target");
            if (!Arrays.asList("none", "general", "home", "back", "open_entity", "open_room", "command").contains(type)
                    ||type.equals("general")&&!focused) throw new JSONException("Invalid button action");
            if (Arrays.asList("open_entity", "command").contains(type)&&!target(target)) throw new JSONException("Invalid button device");
            if (type.equals("open_room")
                    &&(target.isEmpty()||target.length()>256||target.contains("\n")
                    ||target.contains("\r"))) throw new JSONException("Invalid button room");
            if (type.equals("command")
                    &&(!ButtonActions.valid(binding.optString("action"))||CardButtons.target(target)
                    &&!CardButtons.powerAction(binding.optString("action")))) throw new JSONException("Invalid button command");
        }
    }
}
