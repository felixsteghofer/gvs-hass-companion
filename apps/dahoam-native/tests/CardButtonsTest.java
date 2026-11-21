package org.example.dahoam;
import org.json.*;
import java.util.*;
final class CardButtonsTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        JSONObject raw=new JSONObject("{id:'living',type:'room_lighting',name:'Living lights',room:'living',favorite:true,scene_on:'scene.on',scene_off:'scene.off',revision:'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',scene_on_allowed:true,scene_off_allowed:true,lights:['light.a','light.b'],controllable:['light.a','light.b']}");
        JSONObject card=RoomLighting.parse(new JSONArray().put(raw)).getJSONObject(0).put("profile_id", "profile_a");
        Config config=Config.empty();
        config.data.put("ha_cards", new JSONArray().put(card));
        String target=CardButtons.target(card);
        check(CardButtons.target(target)&&CardButtons.find(config, target)==card, "Virtual target resolves its exact card");
        String captured=CardButtons.route(card, 100);
        card.put("name", "Renamed").put("room", "other");
        check(CardButtons.target(card).equals(target), "Rename/move preserve saved button identity");
        card.put("revision", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        check(!CardButtons.route(card, 100).equals(captured), "Held press rejects edited card revision");
        check(!CardButtons.route(card, 101).equals(CardButtons.route(card, 100)), "Held press cannot cross HA sessions");
        Map<String, JSONObject> states=new HashMap<>();
        check(CardButtons.action(card, states, "toggle").isEmpty(), "Unknown aggregate cannot toggle");
        states.put("light.a", new JSONObject("{state:'off'}"));
        states.put("light.b", new JSONObject("{state:'off'}"));
        check(CardButtons.action(card, states, "toggle").equals("on"), "All off selects On scene");
        states.put("light.b", new JSONObject("{state:'on'}"));
        check(CardButtons.action(card, states, "toggle").equals("off"), "Any on selects Off scene");
        states.remove("light.a");
        check(CardButtons.action(card, states, "toggle").equals("off"), "One known on selects Off despite other missing feedback");
        card.put("scene_off_allowed", false);
        check(CardButtons.action(card, states, "toggle").isEmpty()&&CardButtons.action(card, states, "off").isEmpty(),
                "Scene permission enforced for toggle and explicit action");
        check(CardButtons.action(card, states, "on").equals("on"), "Explicit On is independent of aggregate feedback");
        check(CardButtons.action(card, states, "brightness_up").isEmpty(), "Virtual mapping cannot invent a dimming route");
        JSONObject prefs=new JSONObject()
                .put("general", new JSONObject()
                .put("1_short", new JSONObject().put("type", "command").put("target", target).put("action", "toggle")))
                .put("devices", new JSONObject().put(target, new JSONObject().put("2_long", ButtonPrefs.object("general"))));
        ButtonPrefs.validate(prefs);
        check(new ButtonPrefs(prefs).resolve(target, 1, false).optString("target").equals(target),
                "Virtual context inherits general mapping");
        prefs.getJSONObject("general").getJSONObject("1_short").put("action", "brightness_up");
        boolean rejected=false;
        try {
            ButtonPrefs.validate(prefs);
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Stored virtual actions are bounded to power commands");
        check(!RotaryPrefs.target(target), "Virtual button support does not invent rotary numeric controls");
        card.put("profile_id", "profile_b");
        check(CardButtons.find(config, target)==null&&!CardButtons.target(card).equals(target),
                "Same card ID in another profile cannot hijack binding");
        config.data.put("ha_cards", new JSONArray());
        check(CardButtons.find(config, target)==null, "Deleted card cannot resolve");
        check(!CardButtons.target("card:short")&&!CardButtons.target("card:"+String.join("", Collections.nCopies(64, "g"))),
                "Malformed virtual identity rejected");
    }
}
