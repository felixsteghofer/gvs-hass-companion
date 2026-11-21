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
    }
}
