package org.example.dahoam;
import org.json.*;
import java.util.*;
final class RoomLightingTest {
    static void check(boolean yes, String message) {
        if (!yes) throw new AssertionError(message);
    }

    static void run() throws Exception {
        JSONObject c=new JSONObject("{id:'living',type:'room_lighting',name:'Lights',room:'living',favorite:true,scene_on:'scene.on',scene_off:'scene.off',revision:'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',scene_on_allowed:true,scene_off_allowed:true,lights:['light.a','light.b'],controllable:['light.a','light.b']}");
        check(RoomLighting.error(new JSONObject("{code:busy}")).contains("bereits"), "Busy error is actionable");
        check(!RoomLighting.error(new JSONObject("{code:knx_send_failed}")).contains("geladen"), "Card errors do not masquerade as reads");
        JSONArray parsed=RoomLighting.parse(new JSONArray().put(c));
        Config config=Config.empty();
        config.data.put("ha_cards", parsed);
        check(RoomLighting.in(config, "ha:living", false).size()==1&&RoomLighting.in(config, "ha:other", false).isEmpty()
                &&RoomLighting.in(config, "", true).size()==1, "HA placement");
        Map<String, JSONObject> states=new HashMap<>();
        check(RoomLighting.power(c, states).equals("unknown"), "Missing feedback stays unknown");
        states.put("light.a", new JSONObject("{state:'off'}"));
        states.put("light.b", new JSONObject("{state:'off'}"));
        check(RoomLighting.power(c, states).equals("off"), "All-off feedback");
        states.put("light.a",
                new JSONObject("{state:'on',attributes:{supported_color_modes:['color_temp'],min_color_temp_kelvin:2000,max_color_temp_kelvin:6000}}"));
        check(RoomLighting.power(c, states).equals("on"), "Any-on feedback");
        check(RoomLighting.temperatures(c, states)[0]==2000, "Actual temperature capability");
        JSONObject stable=parsed.getJSONObject(0).put("profile_id", "p");
        String key=PanelLayout.card(stable);
        stable.put("name", "Renamed").put("room", "other")
                .put("revision", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        check(PanelLayout.card(stable).equals(key), "Card identity survives HA edits");
        boolean invalid=false;
        try {
            RoomLighting.parse(new JSONArray().put(c.put("controllable", new JSONArray().put("light.outside"))));
        } catch (JSONException expected) {
            invalid=true;
        }
        check(invalid, "No control outside card");
    }
}
