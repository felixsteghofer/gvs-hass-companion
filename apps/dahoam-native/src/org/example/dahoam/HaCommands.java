package org.example.dahoam;
import org.json.*;
import java.util.*;

/** A bounded command vocabulary shared by UI and transport validation. */
final class HaCommands {
    static JSONObject attrs(JSONObject state) {
        JSONObject a=state==null?null:state.optJSONObject("attributes");
        return a==null?new JSONObject():a;
    }

    static boolean has(JSONObject a, String key, String value) {
        JSONArray list=a.optJSONArray(key);
        if (list==null) return false;
        for (int i=0;i<list.length();i++) if (value.equals(list.optString(i))) return true;
        return false;
    }

    static boolean feature(JSONObject a, int bit) {
        return (a.optInt("supported_features")&bit)!=0;
    }

    static boolean finite(double n) {
        return Double.isFinite(n);
    }

    static boolean range(JSONObject data, String key, double min, double max) {
        double n=data.optDouble(key, Double.NaN);
        return finite(n)&&n>=min&&n<=max;
    }

    static boolean keys(JSONObject data, String... allowed) {
        Set<String> allowedKeys=new HashSet<>(Arrays.asList(allowed));
        Iterator<String> keys=data.keys();
        while (keys.hasNext()) if (!allowedKeys.contains(keys.next())) return false;
        return true;
    }

    static boolean supported(String entity, JSONObject state, JSONObject services, String action, JSONObject data) {
        if (state==null||data==null) return false;
        String domain=EntitySync.domain(entity);
        boolean nav=Arrays.asList("navimower.mow", "navimower.continue_task").contains(action);
        boolean dreame=DREAME.contains(action);
        String actionDomain=nav?"navimower":dreame?"dreame_vacuum":domain,
                service=domain.equals("media_player")&&action.equals("browse_favorites")?"play_media":nav
                ?action.substring("navimower.".length()):dreame?action.substring("dreame_vacuum.".length()):action;
        JSONObject offered=services.optJSONObject(actionDomain);
        if (offered==null||!offered.has(service)) return false;
        JSONObject a=attrs(state);
        String value=state.optString("state");
        if (value.equals("unavailable")||value.equals("unknown")&&!Arrays.asList("scene", "button", "input_button")
                .contains(domain)) return false;
        if (nav) {
            if (!domain.equals("lawn_mower")) return false;
            if (action.equals("navimower.continue_task")) return data.length()==0;
            if (!keys(data, "zones", "reset", "expected_revision")||!(data.opt("reset") instanceof Boolean)
                    ||data.optString("expected_revision").isEmpty()) return false;
            JSONArray zones=data.optJSONArray("zones");
            if (zones==null||zones.length()==0||zones.length()>128) return false;
            Set<Integer> ids=new HashSet<>();
            for (int i=0;i<zones.length();i++) {
                double id=zones.optDouble(i, Double.NaN);
                if (!Double.isFinite(id)||id<1||id>Integer.MAX_VALUE||id!=Math.rint(id)||!ids.add((int) id)) return false;
            }
            return true;
        }
        if (action.equals("dreame_vacuum.vacuum_set_cleaning_sequence")) {
            if (!domain.equals("vacuum")||!keys(data, "cleaning_sequence", "expected_map")||!sameMap(a, data)||running(value, a)) return false;
            Set<Integer> valid=roomIds(a), seen=new HashSet<>();
            JSONArray order=data.optJSONArray("cleaning_sequence");
            if (order==null||order.length()!=valid.size()) return false;
            for (int i=0;i<order.length();i++) {
                int id=wholeNumber(order.opt(i));
                if (!valid.contains(id)||!seen.add(id)) return false;
            }
            return true;
        }
        if (action.equals("dreame_vacuum.vacuum_set_custom_cleaning")) {
            // One room per call; values within the ranges the Dreame integration accepts.
            if (!domain.equals("vacuum")||!keys(data, "segment_id", "suction_level", "repeats", "cleaning_mode", "wetness_level", "expected_map")
                    ||!sameMap(a, data)||running(value, a)) return false;
            if (!single(data, "segment_id", 1, Integer.MAX_VALUE)||!roomIds(a).contains(wholeNumber(data.optJSONArray("segment_id").opt(0)))
                    ||!single(data, "suction_level", 0, 3)||!single(data, "repeats", 1, 3)) return false;
            if (data.has("cleaning_mode")&&!single(data, "cleaning_mode", 0, 2)) return false;
            return !data.has("wetness_level")||single(data, "wetness_level", 1, 32);
        }
        if (action.equals("dreame_vacuum.vacuum_clean_segment")) {
            if (!domain.equals("vacuum")||!keys(data, "segments", "repeats", "expected_map")||!range(data, "repeats", 1, 3)
                    ||data.optDouble("repeats")!=Math.rint(data.optDouble("repeats"))
                    // With per-room ("customized") settings the robot uses each room's stored passes; only 1 is sent.
                    ||a.optBoolean("customized_cleaning")&&data.optDouble("repeats")!=1
                    ||!a.optString("selected_map").equals(data.optString("expected_map"))||data.optString("expected_map")
                    .isEmpty()) return false;
            JSONArray selected=data.optJSONArray("segments");
            JSONObject maps=a.optJSONObject("rooms");
            JSONArray rooms=maps==null?null:maps.optJSONArray(a.optString("selected_map"));
            if (selected==null||selected.length()==0||selected.length()>64||rooms==null) return false;
            Set<Integer> valid=new HashSet<>(), unique=new HashSet<>();
            for (int i=0;i<rooms.length();i++) {
                JSONObject room=rooms.optJSONObject(i);
                if (room!=null&&room.optInt("id")>0) valid.add(room.optInt("id"));
            }
            for (int i=0;i<selected.length();i++) {
                double number=selected.optDouble(i, Double.NaN);
                if (!Double.isFinite(number)||number!=Math.rint(number)||!valid.contains((int) number)
                        ||!unique.add((int) number)) return false;
            }
            return true;
        }
        if (Arrays.asList("light", "switch", "input_boolean").contains(domain)&&Arrays.asList("turn_on", "turn_off").contains(action)) {
            if (!domain.equals("light")||action.equals("turn_off")) return data.length()==0;
            if (!keys(data, "brightness_pct", "color_temp_kelvin", "rgb_color")) return false;
            if (data.has("brightness_pct")&&(!range(data, "brightness_pct", 0, 100)||!dimmable(a))) return false;
            if (data.has("color_temp_kelvin")
                    &&(!has(a, "supported_color_modes", "color_temp")
                    ||!range(data, "color_temp_kelvin", a.optDouble("min_color_temp_kelvin", 2000),
                    a.optDouble("max_color_temp_kelvin", 6500)))) return false;
            if (data.has("rgb_color")) {
                if (!(has(a, "supported_color_modes", "rgb")||has(a, "supported_color_modes", "rgbw")
                        ||has(a, "supported_color_modes", "rgbww")||has(a, "supported_color_modes", "hs")
                        ||has(a, "supported_color_modes", "xy"))) return false;
                JSONArray rgb=data.optJSONArray("rgb_color");
                if (rgb==null||rgb.length()!=3) return false;
                for (int i=0;i<3;i++) {
                    double n=rgb.optDouble(i, Double.NaN);
                    if (!finite(n)||n<0||n>255||n!=Math.rint(n)) return false;
                }
            }
            return true;
        }
        if (domain.equals("camera")) return Arrays.asList("turn_on", "turn_off").contains(action)&&feature(a, 1)&&data.length()==0;
        if (domain.equals("cover")) {
            if (action.equals("open_cover")) return feature(a, 1)&&data.length()==0;
            if (action.equals("close_cover")) return feature(a, 2)&&data.length()==0;
            if (action.equals("stop_cover")) return feature(a, 8)&&data.length()==0;
            if (action.equals("set_cover_position")) return feature(a, 4)&&keys(data, "position")&&range(data, "position", 0, 100);
            if (action.equals("set_cover_tilt_position")) return feature(a, 128)&&keys(data, "tilt_position")
                    &&range(data, "tilt_position", 0, 100);
        }
        if (domain.equals("climate")) {
            if (action.equals("set_fan_mode")) return feature(a, 8)&&keys(data, "fan_mode")&&data.length()==1
                    &&has(a, "fan_modes", data.optString("fan_mode"));
            if (action.equals("set_temperature")) return !(value.equals("heat_cool")&&feature(a, 2)&&data.has("temperature"))
                    &&ClimateModel.target(a, data);
            if (action.equals("set_hvac_mode")) return keys(data, "hvac_mode")&&data.length()==1
                    &&has(a, "hvac_modes", data.optString("hvac_mode"));
            if (action.equals("set_preset_mode")) return feature(a, 16)&&keys(data, "preset_mode")&&data.length()==1
                    &&has(a, "preset_modes", data.optString("preset_mode"));
        }
        if (Arrays.asList("select", "input_select").contains(domain)) return action.equals("select_option")&&keys(data, "option")
                &&data.length()==1&&has(a, "options", data.optString("option"));
        if (Arrays.asList("number", "input_number").contains(domain)) {
            double step=a.optDouble("step", 1), n=data.optDouble("value", Double.NaN), min=a.optDouble("min", 0);
            return action.equals("set_value")&&keys(data, "value")&&range(data, "value", min, a.optDouble("max", 100))&&step>0
                    &&Math.abs((n-min)/step-Math.rint((n-min)/step))<.001;
        }
        if (domain.equals("media_player")) {
            if (action.equals("browse_favorites")) return feature(a, 512)&&data.length()==0;
            if (action.equals("play_media")) return feature(a, 512)&&keys(data, "media_content_type", "media_content_id")&&data.length()==2
                    &&data.optString("media_content_type").equals("favorite_item_id")
                    &&SonosFavorites.id(data.optString("media_content_id"));
            if (action.equals("volume_set")) return feature(a, 4)&&keys(data, "volume_level")&&range(data, "volume_level", 0, 1);
            if (action.equals("media_play")) return feature(a, 16384)&&data.length()==0;
            if (action.equals("media_pause")) return feature(a, 1)&&data.length()==0;
            if (action.equals("media_next_track")) return feature(a, 32)&&data.length()==0;
            if (action.equals("media_previous_track")) return feature(a, 16)&&data.length()==0;
            if (action.equals("media_stop")) return feature(a, 4096)&&data.length()==0;
        }
        if (domain.equals("vacuum")) {
            Map<String, Integer> bits=new HashMap<>();
            bits.put("start", 8192);
            bits.put("pause", 4);
            bits.put("stop", 8);
            bits.put("return_to_base", 16);
            bits.put("locate", 512);
            bits.put("clean_spot", 1024);
            if (bits.containsKey(action)) return feature(a, bits.get(action))&&data.length()==0;
            if (action.equals("set_fan_speed")) return feature(a, 32)&&keys(data, "fan_speed")&&data.length()==1
                    &&has(a, "fan_speed_list", data.optString("fan_speed"));
        }
        if (domain.equals("lawn_mower")) {
            int bit=action.equals("start_mowing")?1:action.equals("pause")?2:action.equals("dock")?4:action.equals("stop")?8:0;
            return bit!=0&&feature(a, bit)&&data.length()==0;
        }
        if (domain.equals("media_player")) {
            if (action.equals("volume_mute")) return feature(a, 8)&&keys(data, "is_volume_muted")&&data.length()==1
                    &&data.opt("is_volume_muted") instanceof Boolean;
            if (action.equals("select_source")) return feature(a, 2048)&&keys(data, "source")&&data.length()==1
                    &&has(a, "source_list", data.optString("source"));
            if (action.equals("select_sound_mode")) return feature(a, 65536)&&keys(data, "sound_mode")&&data.length()==1
                    &&has(a, "sound_mode_list", data.optString("sound_mode"));
            if (action.equals("repeat_set")) return feature(a, 262144)&&keys(data, "repeat")&&data.length()==1
                    &&Arrays.asList("off", "all", "one").contains(data.optString("repeat"));
            if (action.equals("shuffle_set")) return feature(a, 32768)&&keys(data, "shuffle")&&data.length()==1
                    &&data.opt("shuffle") instanceof Boolean;
        }
        if (domain.equals("fan")) {
            if (action.equals("set_preset_mode")) return feature(a, 8)&&keys(data, "preset_mode")&&data.length()==1
                    &&has(a, "preset_modes", data.optString("preset_mode"));
            if (action.equals("oscillate")) return feature(a, 2)&&keys(data, "oscillating")&&data.length()==1
                    &&data.opt("oscillating") instanceof Boolean;
            if (action.equals("set_direction")) return feature(a, 4)&&keys(data, "direction")&&data.length()==1
                    &&Arrays.asList("forward", "reverse").contains(data.optString("direction"));
            if (action.equals("set_percentage")) return feature(a, 1)&&keys(data, "percentage")&&range(data, "percentage", 0, 100);
            if (action.equals("turn_on")) return feature(a, 32)&&data.length()==0;
            if (action.equals("turn_off")) return feature(a, 16)&&data.length()==0;
        }
        return domain.equals("scene")&&action.equals("turn_on")&&data.length()==0||Arrays.asList("button", "input_button").contains(domain)
                &&action.equals("press")&&data.length()==0;
    }

    static boolean dimmable(JSONObject a) {
        JSONArray modes=a.optJSONArray("supported_color_modes");
        if (modes==null) return false;
        for (int i=0;i<modes.length();i++) if (!Arrays.asList("onoff", "unknown").contains(modes.optString(i))) return true;
        return false;
    }

    static final Set<String> DREAME=new HashSet<>(Arrays.asList("dreame_vacuum.vacuum_clean_segment",
            "dreame_vacuum.vacuum_set_cleaning_sequence", "dreame_vacuum.vacuum_set_custom_cleaning"));

    private static boolean sameMap(JSONObject a, JSONObject data) {
        return !data.optString("expected_map").isEmpty()&&a.optString("selected_map").equals(data.optString("expected_map"));
    }

    /** Room settings and order can only change while the robot is not on a job. */
    private static boolean running(String state, JSONObject a) {
        return Arrays.asList("cleaning", "paused", "returning", "error").contains(state)||a.optBoolean("started");
    }

    private static Set<Integer> roomIds(JSONObject a) {
        Set<Integer> ids=new HashSet<>();
        JSONObject maps=a.optJSONObject("rooms");
        JSONArray rooms=maps==null?null:maps.optJSONArray(a.optString("selected_map"));
        for (int i=0;rooms!=null&&i<rooms.length();i++) {
            JSONObject room=rooms.optJSONObject(i);
            if (room!=null&&room.optInt("id")>0) ids.add(room.optInt("id"));
        }
        return ids;
    }

    private static int wholeNumber(Object value) {
        if (!(value instanceof Number)) return Integer.MIN_VALUE;
        double n=((Number) value).doubleValue();
        return n==Math.rint(n)&&n>=Integer.MIN_VALUE&&n<=Integer.MAX_VALUE?(int) n:Integer.MIN_VALUE;
    }

    private static boolean single(JSONObject data, String key, int min, int max) {
        JSONArray list=data.optJSONArray(key);
        if (list==null||list.length()!=1) return false;
        int n=wholeNumber(list.opt(0));
        return n!=Integer.MIN_VALUE&&n>=min&&n<=max;
    }

    static JSONObject request(int id, String entity, String action, JSONObject data) throws JSONException {
        return request(id, entity, action, data, null);
    }

    static JSONObject request(int id, String entity, String action, JSONObject data, JSONObject route) throws JSONException {
        boolean segment=DREAME.contains(action), nav=Arrays.asList("navimower.mow", "navimower.continue_task")
                .contains(action);
        JSONObject payload=new JSONObject(data.toString());
        payload.remove("expected_map");
        payload.remove("expected_revision");
        JSONObject request=new JSONObject().put("id", id).put("type", "call_service")
                .put("domain", nav?"navimower":segment?"dreame_vacuum":EntitySync.domain(entity))
                .put("service", nav?action.substring("navimower.".length()):segment?action.substring("dreame_vacuum.".length()):action)
                .put("service_data", payload);
        if (nav) {
            String device=route==null?"":route.optString("device_id");
            if (device.isEmpty()) throw new JSONException("Missing registered mower device");
            payload.put("device_id", device);
        } else request.put("target", new JSONObject().put("entity_id", entity));
        return request;
    }
}
