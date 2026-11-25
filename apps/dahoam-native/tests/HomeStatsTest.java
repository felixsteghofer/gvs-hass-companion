package org.example.dahoam;
import org.json.*;
import java.util.*;
import static org.example.dahoam.ModelTest.check;
final class HomeStatsTest {
    static void run() throws Exception {
        Config config=Config.empty();
        Map<String, JSONObject> states=new HashMap<>();
        config.haEntities().put("light.visible", new JSONObject().put("room", "room"))
                .put("light.hidden", new JSONObject().put("room", "room")).put("cover.window", new JSONObject().put("room", "room"))
                .put("climate.heat", new JSONObject().put("room", "room"));
        config.data.put("panel_layout", new JSONObject().put("hidden", new JSONArray().put("ha:light.hidden")));
        states.put("light.visible", new JSONObject().put("state", "on"));
        states.put("light.hidden", new JSONObject().put("state", "on"));
        states.put("climate.heat", new JSONObject().put("attributes", new JSONObject().put("current_temperature", 21.5)));
        HomeStats result=HomeStats.build(config, states, null);
        check(result.on==1&&result.covers==1&&result.climate==1&&result.rooms.get("room")==3,
                "Stats honor locally hidden entities and domains");
        check(result.status.get("room").equals("21.5 °C"), "Room temperature retained");
        knxDuplicates();
    }

    static void knxDuplicates() throws Exception {
        Config config=Config.empty();
        config.haEntities().put("light.spots", new JSONObject().put("name", "Spots Essbereich").put("knx_uid", "1.14").put("source", "knx"))
                .put("cover.garage", new JSONObject().put("name", "Garagentor").put("source", "ha"))
                .put("light.hidden_in_ha", new JSONObject().put("name", "Flur").put("registry_hidden", true))
                .put("light.not_selected", new JSONObject().put("name", "Keller").put("hidden", true));
        config.data.put("bindings", new JSONObject().put("1.30", new JSONObject().put("room", "r").put("name", "Pool Licht")));
        Set<String> shown=KnxSlots.shownNames(config);
        JSONObject none=new JSONObject();
        check(KnxSlots.shadowed(new JSONObject().put("title", "Spots  essbereich "), none, false, shown),
                "Second module channel of a mapped light is hidden");
        check(KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), none, false, shown), "KNX copy of an HA cover is hidden");
        check(KnxSlots.shadowed(new JSONObject().put("title", "Pool Licht"), none, false, shown), "Copy of a placed local object is hidden");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), none, true, shown), "Mapped objects are never hidden");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), new JSONObject().put("room", "r"), false, shown),
                "A placed object stays visible");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), new JSONObject().put("name", "Tor"), false, shown),
                "A locally named object stays visible");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Flur"), none, false, shown)
                &&!KnxSlots.shadowed(new JSONObject().put("title", "Keller"), none, false, shown),
                "Names of entities the panel does not show hide nothing");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Wohn/Ess/Küche re"), none, false, shown)
                &&!KnxSlots.shadowed(new JSONObject().put("title", " "), none, false, shown), "Only exact names match");
    }
}
