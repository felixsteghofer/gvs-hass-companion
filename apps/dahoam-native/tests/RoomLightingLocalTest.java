package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Offline room-lighting fallback: approved local routes only, never invented ones. */
final class RoomLightingLocalTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static final class Bus implements RoomLightingLocal.Bus {
        boolean live=true;
        final Map<String, JSONObject> meta=new HashMap<>();
        final Map<String, Map<String, String>> state=new HashMap<>();
        public boolean live() {
            return live;
        }
        public JSONObject metadata(String uid) {
            return meta.getOrDefault(uid, new JSONObject());
        }
        public String state(String uid, String key) {
            return live&&state.containsKey(uid)?state.get(uid).get(key):null;
        }
        Bus object(String uid, String fun, String... values) throws JSONException {
            meta.put(uid, new JSONObject().put("ofun", fun).put("ospmin", "0").put("ospmax", "100"));
            Map<String, String> s=new HashMap<>();
            for (int i=0;i+1<values.length;i+=2) s.put(values[i], values[i+1]);
            state.put(uid, s);
            return this;
        }
    }

    static void map(Config config, String entity, String uid) throws JSONException {
        config.haEntities().put(entity, new JSONObject().put("entity_id", entity).put("knx_uid", uid).put("source", "knx"));
    }

    static void run() throws Exception {
        JSONObject card=new JSONObject("{id:'wohn',scene_on:'scene.an',scene_off:'scene.aus',scene_on_allowed:true,scene_off_allowed:true,"
                +"lights:['light.rel','light.abs','light.switch','light.unmapped'],controllable:['light.rel','light.abs','light.switch','light.unmapped']}");
        Config config=Config.empty();
        map(config, "scene.an", "1.122");
        map(config, "scene.aus", "1.123");
        map(config, "light.rel", "1.1");
        map(config, "light.abs", "1.2");
        map(config, "light.switch", "1.3");
        config.haEntities().put("light.unmapped", new JSONObject().put("entity_id", "light.unmapped").put("source", "ha"));
        Bus bus=new Bus().object("1.122", "44").object("1.123", "44")
                .object("1.1", "3", "a01", "1").object("1.2", "4", "a01", "1", "a02", "40").object("1.3", "1", "a01", "0");

        check(RoomLightingLocal.power(card, config, bus).equals("on"), "Any local light on means on");
        bus.state.get("1.1").put("a01", "0");
        bus.state.get("1.2").put("a01", "0");
        check(RoomLightingLocal.power(card, config, bus).equals("unknown"), "An unmapped light makes all-off unknowable");
        check(RoomLightingLocal.toggle(card, config, bus).isEmpty(), "No guessed toggle with incomplete feedback");

        check(RoomLightingLocal.commands(card, config, bus, "on").toString().equals("[1.122:c02=1]"), "On recalls the local On scene");
        check(RoomLightingLocal.commands(card, config, bus, "off").toString().equals("[1.123:c02=1]"), "Off recalls the local Off scene");
        check(RoomLightingLocal.commands(card, config, bus, "brighter").isEmpty(), "Dimming never touches lights that are off");

        bus.state.get("1.1").put("a01", "1");
        bus.state.get("1.2").put("a01", "1");
        check(RoomLightingLocal.commands(card, config, bus, "brighter").toString().equals("[1.1:relative:up, 1.2:c03=50]"),
                "Relative dimmers step, absolute dimmers move 10 %, switches are skipped");
        bus.state.get("1.2").put("a02", "5");
        check(RoomLightingLocal.commands(card, config, bus, "darker").toString().equals("[1.1:relative:down, 1.2:c03=1]"),
                "Dimming down never switches an absolute light off");
        bus.state.get("1.2").put("a02", "1");
        check(RoomLightingLocal.commands(card, config, bus, "darker").toString().equals("[1.1:relative:down]"),
                "An absolute light at its lowest step is left alone");
        bus.state.get("1.2").put("a02", "98");
        check(RoomLightingLocal.commands(card, config, bus, "brighter").toString().equals("[1.1:relative:up, 1.2:c03=100]"),
                "Brightness is clamped to the object maximum");

        card.put("controllable", new JSONArray().put("light.rel"));
        check(RoomLightingLocal.commands(card, config, bus, "brighter").toString().equals("[1.1:relative:up]"),
                "Only lights HA last allowed the panel to control are used");

        card.put("scene_off_allowed", false);
        check(RoomLightingLocal.commands(card, config, bus, "off").isEmpty()&&!RoomLightingLocal.canPower(card, config, bus, false),
                "A scene HA did not allow stays unavailable offline");
        card.put("scene_off_allowed", true);
        map(config, "scene.aus", "1.3");
        check(RoomLightingLocal.commands(card, config, bus, "off").isEmpty(), "A route to a non-scene object is never used as a scene");
        map(config, "scene.aus", "1.123");
        config.haEntities().getJSONObject("scene.aus").put("removed", true);
        check(!RoomLightingLocal.canPower(card, config, bus, false), "Removed entities lose their local route");
        config.haEntities().getJSONObject("scene.aus").remove("removed");

        JSONObject allMapped=new JSONObject(card.toString()).put("lights", new JSONArray().put("light.rel").put("light.switch"))
                .put("controllable", new JSONArray().put("light.rel").put("light.switch"));
        bus.state.get("1.1").put("a01", "0");
        check(RoomLightingLocal.power(allMapped, config, bus).equals("off"), "All lights mapped and off means off");
        check(RoomLightingLocal.toggle(allMapped, config, bus).equals("on"), "Known all-off toggles to the On scene");
        bus.state.get("1.3").remove("a01");
        check(RoomLightingLocal.power(allMapped, config, bus).equals("unknown"), "Missing feedback is unknown, not off");

        bus.live=false;
        check(!RoomLightingLocal.usable(card, config, bus)&&RoomLightingLocal.commands(card, config, bus, "on").isEmpty()
                &&RoomLightingLocal.power(card, config, bus).equals("unknown"), "KNX offline disables everything");
        bus.live=true;
        Config empty=Config.empty();
        check(!RoomLightingLocal.usable(card, empty, bus), "No approved routes: the card stays unavailable without HA");
    }
}
