package org.example.dahoam;
import org.json.*;
import java.util.*;

final class HomeTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static JSONObject json(String value) throws Exception {
        return new JSONObject(value);
    }

    static JSONObject basic(String id, String view, String room) throws Exception {
        return new JSONObject().put("entity_id", id).put("view", view).put("room", room).put("layout_room", true);
    }

    static JSONObject widget(String type, String id, String view, String room, JSONObject spec) throws Exception {
        return basic(id, view, room).put("native_type", type).put("card_config", spec);
    }

    static String status(HomeLayout.Plan plan, String id) {
        for (int i=0;i<plan.audit.length();i++) {
            JSONObject row=plan.audit.optJSONObject(i);
            if (row.optString("source_id").equals(id)) return row.optString("status");
        }
        return "";
    }

    static void run() throws Exception {
        Config config=Config.empty();
        config.rooms().put(json("{id:'room-a',name:'A'}")).put(json("{id:'room-b',name:'B'}"));
        config.haEntities().put("light.demo", json("{source:'knx',knx_uid:'1.1',room:'room-b',room_override:true}"));
        config.bindings().put("1.1", json("{room:'room-b'}"));
        config.haEntities().put("camera.demo", json("{room:'room-a'}")).put("calendar.demo", json("{room:''}"))
                .put("sensor.hidden", json("{hidden:true,room:'room-a'}"));
        JSONArray cards=new JSONArray();
        cards.put(basic("light.demo", "main/room", "room-a").put("source_id", "light1")
                .put("features", new JSONArray("[{type:'light-brightness'}]")));
        cards.put(basic("light.demo", "main/on", "").put("source_id", "light2")
                .put("conditions", new JSONArray("[{entity:'light.demo',state:'on'}]"))
                .put("features", new JSONArray("[{type:'trend-graph'}]")));
        cards.put(widget("area", "", "main/home", "", json("{area:'a'}")).put("source_id", "area"));
        cards.put(widget("custom:button-card", "", "main/home", "", json("{tap_action:{action:'navigate',navigation_path:'/security'}}"))
                .put("source_id", "nav"));
        cards.put(widget("picture-glance", "camera.demo", "main/room", "room-a", json("{camera_image:'camera.demo'}"))
                .put("source_id", "camera"));
        cards.put(basic("camera.demo", "main/room", "room-a").put("source_id", "camera-tile"));
        cards.put(widget("energy-date-selection", "", "main/energy", "", json("{}")));
        cards.put(widget("statistic", "sensor.energy", "main/energy", "", json("{entity:'sensor.energy',stat_type:'change'}")));
        cards.put(widget("custom:power-flow-card-plus", "", "power/0", "", json("{}")));
        cards.put(widget("calendar", "calendar.demo", "main/calendar", "", json("{entities:['calendar.demo']}" ))
                .put("source_id", "calendar"));
        cards.put(widget("custom:calendar-card-pro", "calendar.demo", "main/agenda", "",
                json("{entities:['calendar.demo'],weather:{entity:'weather.demo'}}")).put("source_id", "calendar-copy"));
        cards.put(basic("calendar.demo", "_devices", "").put("source_id", "calendar-tile"));
        cards.put(basic("sensor.hidden", "main/room", "room-a").put("source_id", "hidden"));
        JSONObject displays=new JSONObject().put("cards", cards)
                .put("views", new JSONArray("[{id:'main/home',room:''},{id:'main/room',room:'room-a'}]"));
        HomeLayout.Plan plan=HomeLayout.build(displays, config);
        HomeLayout.Plan runtime=HomeLayout.build(displays, config, false);
        check(runtime.cards.toString().equals(plan.cards.toString())&&runtime.audit.length()==0,
                "Runtime indexed composition matches audit plan without audit construction");
        check(plan.in("room:room-b").size()==1, "Registry/local room override wins over imported view placement");
        JSONObject light=plan.in("room:room-b").get(0);
        check(light.optJSONArray("features").length()==2&&!light.has("conditions"),
                "Merge controls/trend once; on-only duplicates do not hide canonical devices");
        check(light.optString("entity_id").equals("light.demo")&&config.binding("1.1").optString("room").equals("room-b"),
                "Source identity and room assignment unchanged");
        check(plan.in("energy").size()==3, "Energy date/statistics/power flow integrated");
        check(plan.in("calendar").size()==1, "Equivalent core/pro agendas coalesce");
        check(status(plan, "calendar-copy").equals("duplicate")&&status(plan, "calendar-tile").equals("replaced"),
                "Every replaced calendar presentation audited");
        check(status(plan, "area").equals("replaced")&&status(plan, "nav").equals("replaced"),
                "Legacy navigation/areas replaced explicitly");
        check(plan.in("room:room-a").size()==1&&!plan.in("room:room-a").get(0).has("native_type")&&status(plan, "camera-tile")
                .equals("duplicate"), "Imported and discovered cameras share one canonical entity card");
        check(status(plan, "hidden").equals("hidden"), "Hidden entities do not reappear via registry supplement");
        Config mediaConfig=Config.empty();
        mediaConfig.haEntities().put("media_player.receiver", json("{source:'ha'}"));
        JSONArray mediaCards=new JSONArray().put(basic("media_player.receiver", "main/media", ""))
                .put(widget("custom:mushroom-template-card", "media_player.receiver", "main/media", "", json("{primary:'Receiver'}")))
                .put(widget("history-graph", "media_player.receiver", "main/history", "", json("{entities:['media_player.receiver']}")));
        HomeLayout.Plan mediaPlan=HomeLayout.build(new JSONObject().put("cards", mediaCards), mediaConfig);
        check(mediaPlan.in("unassigned").size()==1&&mediaPlan.in("history").size()==1,
                "Generated/imported media presentations coalesce; separate history survives");
        check(!mediaPlan.in("unassigned").get(0).has("native_type"), "Canonical media details use the shared entity renderer");
        config.haEntities().getJSONObject("light.demo").put("hidden", true);
        check(!HomeLayout.eligible(config.haEntities().getJSONObject("light.demo")), "Explicit hide applies even to mapped KNX");
        Config empty=Config.empty();
        JSONObject imported=DashboardImport.convert(json("{views:[{title:'Home',cards:[{type:'grid',cards:[{type:'heading',heading:'Title'},{type:'custom:auto-entities',card:{type:'entities'},filter:{include:[{domain:'light',state:'on'}]}}]}]}]}"),
                "main", empty);
        check(imported.getJSONArray("source_inventory").length()==4,
                "Full source inventory includes wrappers, headings and nested card template");
        HomeLayout.Plan nested=HomeLayout.build(imported, empty);
        for (int i=0;i<nested.audit.length();i++) check(!nested.audit.getJSONObject(i).optString("status").equals("unused"),
                "Nested template preserved by its native parent, never reported as lost content");
        JSONObject next=DashboardImport.convert(json("{views:[{title:'Home',cards:[]}]}"), "main", empty);
        JSONObject previous=json("{dashboard_path:'main',views:[{id:'main/old'},{id:'power/0'},{id:'_devices'}],cards:[{view:'main/old',entity_id:'sensor.old'},{view:'power/0',native_type:'custom:power-flow-card-plus'},{view:'',entity_id:'sensor.manual'}],source_inventory:[{view:'power/0',source_id:'power#views/0/cards/0'}]}");
        DashboardImport.keepAddons(next, previous);
        check(next.getJSONArray("views").length()==2&&next.getJSONArray("cards").length()==2,
                "Source refresh retains power addon and manually added cards, not obsolete primary views");
        check(next.getJSONArray("source_inventory").length()==1, "Addon audit provenance persists across sync");
    }
}
