package org.example.dahoam;
import org.json.*;
import java.util.*;

final class EntityTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static JSONObject object(String value) throws Exception {
        return new JSONObject(value);
    }

    static void run() throws Exception {
        check(EntitySync.haName("light.example", object("{original_name:'Spots Essbereich'}"), object("{attributes:{}}" ))
                .equals("Spots Essbereich"), "Registry name preserves original capitalization");
        check(EntitySync.haName("light.example", object("{original_name:'Spots Essbereich'}"),
                object("{attributes:{friendly_name:'HA Display Name'}}")).equals("HA Display Name"),
                "Resolved HA friendly name takes precedence");
        Config c=Config.empty();
        JSONArray floors=new JSONArray("[{floor_id:'g',name:'Ground'}]"),
                areas=new JSONArray("[{area_id:'living',name:'Living',floor_id:'g'},{area_id:'office',name:'Office',floor_id:'g'}]");
        c.mergeHa(floors, areas);
        JSONArray entities=new JSONArray("[{entity_id:'light.direct',area_id:'office',device_id:'dev'},{entity_id:'light.inherited',device_id:'dev'},{entity_id:'sensor.orphan'},{entity_id:'switch.disabled',disabled_by:'user'}]");
        JSONArray devices=new JSONArray("[{id:'dev',area_id:'living'}]");
        Map<String, JSONObject> states=new HashMap<>();
        for (String id:Arrays.asList("light.direct", "light.inherited", "sensor.orphan", "switch.disabled",
                "input_boolean.helper")) states.put(id, object("{state:'off',attributes:{}}"));
        EntitySync.merge(c, entities, devices, states);
        check(c.haEntities().getJSONObject("light.direct").optString("room").equals("ha:office"), "Entity area overrides device area");
        check(c.haEntities().getJSONObject("light.inherited").optString("room").equals("ha:living"), "Device inherited area");
        check(c.haEntities().getJSONObject("sensor.orphan").optString("room").isEmpty(), "No inferred room");
        check(EntitySync.roomFor(c, object("{entity_id:'sensor.orphan',room:'ha:living'}")).isEmpty(),
                "Old dashboard room cannot override registry unassignment");
        check(c.haEntities().getJSONObject("switch.disabled").optBoolean("disabled"), "Disabled entity preserved as disabled");
        check(c.haEntities().has("input_boolean.helper"), "State-only entity included");
        JSONObject m=c.haEntities().getJSONObject("light.direct");
        m.put("room", "ha:living").put("room_override", true).put("name", "Local").put("name_override", true);
        EntitySync.mapKnx(c, "light.direct", "1.1");
        EntitySync.merge(c, entities, devices, states);
        check(m.optString("name").equals("Local")&&m.optString("room").equals("ha:living")&&EntitySync.source(m).equals("knx"),
                "Sync preserves source, name and room");
        check(c.binding("1.1").optString("room").equals("ha:living"), "KNX mapping places local object");
        boolean rejected=false;
        try {
            EntitySync.mapKnx(c, "light.inherited", "1.1");
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Duplicate KNX mapping rejected");
        check(EntitySync.compatible("light.direct", object("{ofun:'4'}"))&&!EntitySync.compatible("cover.blind", object("{ofun:'4'}")),
                "Domain mapping compatibility");
        Config restored=new Config(new JSONObject(c.data.toString()));
        check(EntitySync.source(restored.haEntities().getJSONObject("light.direct")).equals("knx"), "Routing persists");
        // A mapped rename must win over the old copied binding name in every renderer.
        JSONObject renamed=c.haEntities().getJSONObject("light.direct");
        c.binding("1.1").put("name", "Old copied name");
        check(EntityNames.name(c, "light.direct", object("{attributes:{friendly_name:'HA old'}}"), "Card old").equals("Local"),
                "Mapped local rename wins over KNX, HA and card names");
        check(EntityNames.name(c, "light.direct", null, "Card old").equals("Local"), "Local rename survives offline rendering");
        Config namesRestored=new Config(new JSONObject(c.data.toString()));
        check(EntityNames.name(namesRestored, "light.direct", null, "Card old").equals("Local"), "Mapped rename survives reload");
        renamed.put("name_override", false);
        check(EntityNames.name(c, "light.direct", null, "Card old").equals("Old copied name"),
                "Unrenamed mapped device retains binding label");
        renamed.put("name_override", true);
        JSONObject unbound=c.haEntities().getJSONObject("light.inherited");
        unbound.put("name", "Panel name").put("name_override", true);
        check(EntityNames.name(c, "light.inherited", object("{attributes:{friendly_name:'HA old'}}"), "Card old").equals("Panel name"),
                "HA specialist labels respect panel rename");
        unbound.put("name_override", false);
        check(EntityNames.name(c, "light.inherited", object("{attributes:{friendly_name:'HA current'}}"), "Card old").equals("HA current"),
                "Live HA name used without local override");
        check(EntityNames.name(c, "sensor.missing", null, "").equals("sensor.missing"), "Missing name safely falls back to entity ID");
        JSONObject displays=DashboardImport.convert(object("{views:[{title:'Living',path:'living',sections:[{cards:[{type:'heading',heading:'Lights'},{type:'tile',entity:'light.direct',features:[{type:'light-brightness'}]},{type:'tile',entity:'light.inherited'},{type:'history-graph',entities:['sensor.orphan']},{type:'conditional',conditions:[{condition:'state',entity:'light.direct',state:'on'}],card:{type:'entity',entity:'sensor.orphan'}}]}]}]}"),
                "dahoam", c);
        JSONArray cards=displays.getJSONArray("cards");
        check(cards.length()==4&&cards.getJSONObject(0).optString("section").equals("Lights"),
                "Dashboard sections, order and native history card");
        check(cards.getJSONObject(0).getJSONArray("features").length()==1, "Feature metadata retained");
        check(!DashboardImport.visible(cards.getJSONObject(3), states), "False condition hidden");
        states.get("light.direct").put("state", "on");
        check(DashboardImport.visible(cards.getJSONObject(3), states), "True condition visible");
        DashboardImport.supplement(displays, c);
        int count=displays.getJSONArray("cards").length();
        DashboardImport.supplement(displays, c);
        check(displays.getJSONArray("cards").length()==count, "Supplement is idempotent");
        JSONObject services=object("{light:{turn_on:{},turn_off:{}},cover:{open_cover:{},set_cover_position:{}},climate:{set_temperature:{},set_hvac_mode:{}},select:{select_option:{}},media_player:{volume_set:{}}}"),
                light=object("{state:'on',attributes:{supported_color_modes:['color_temp','hs'],min_color_temp_kelvin:2200,max_color_temp_kelvin:6500}}"),
                none=new JSONObject();
        check(HaCommands.supported("light.test", light, services, "turn_on", object("{brightness_pct:50,color_temp_kelvin:3000}")),
                "Bounded light action");
        check(!HaCommands.supported("light.test", light, services, "turn_on", object("{brightness_pct:101}")), "Brightness bound");
        check(!HaCommands.supported("light.test", light, services, "turn_on", object("{color_temp:300}")),
                "Legacy mired parameter rejected");
        check(!HaCommands.supported("light.test", light, services, "turn_on", object("{rgb_color:[255,0,999]}")), "RGB bound");
        check(!HaCommands.supported("light.test", light, services, "turn_on", object("{entity_id:'light.other'}")),
                "Cannot inject another target");
        check(!HaCommands.supported("light.test", light, none, "turn_on", none), "Requires advertised service");
        light.put("state", "unavailable");
        check(!HaCommands.supported("light.test", light, services, "turn_on", none), "Unavailable entity cannot actuate");
        JSONObject cover=object("{state:'open',attributes:{supported_features:1}}");
        check(!HaCommands.supported("cover.test", cover, services, "set_cover_position", object("{position:50}")),
                "Feature guards cover control");
        JSONObject climate=object("{state:'heat',attributes:{supported_features:1,min_temp:7,max_temp:35,target_temp_step:.5,hvac_modes:['off','heat']}}");
        check(HaCommands.supported("climate.test", climate, services, "set_temperature", object("{temperature:21.5}"))
                &&!HaCommands.supported("climate.test", climate, services, "set_temperature", object("{temperature:21.2}")),
                "Climate step guard");
        check(!HaCommands.supported("climate.test", climate, services, "set_hvac_mode", object("{hvac_mode:'cool'}")),
                "Only advertised climate modes");
        JSONObject select=object("{state:'auto',attributes:{options:['auto','manual']}}");
        check(!HaCommands.supported("select.test", select, services, "select_option", object("{option:'invented'}")),
                "Only advertised select choices");
        JSONObject request=HaCommands.request(9, "light.test", "turn_on", none);
        check(request.getJSONObject("target").getString("entity_id").equals("light.test")&&!request.getJSONObject("service_data")
                .has("entity_id"), "Exact entity target envelope");
        JSONObject fan=object("{state:'on',attributes:{supported_features:16}}");
        services.put("fan", object("{turn_off:{}}"));
        check(HaCommands.supported("fan.test", fan, services, "turn_off", none), "Fan turn-off uses advertised bit 16");
        fan.getJSONObject("attributes").put("supported_features", 64);
        check(!HaCommands.supported("fan.test", fan, services, "turn_off", none), "Unrelated fan feature cannot grant turn-off");
        JSONObject grouped=DashboardImport.convert(object("{views:[{title:'Living',cards:[{type:'custom:button-card',entity:'cover.test'},{type:'custom:button-card',tap_action:{action:'call-service',service:'cover.open_cover',service_data:{entity_id:'cover.test'}}},{type:'custom:button-card',tap_action:{action:'call-service',service:'button.press',service_data:{entity_id:'button.favorite'}}}]}]}"),
                "dahoam", c);
        check(grouped.getJSONArray("cards").length()==2,
                "Cover details absorb duplicate direction buttons and retain separate favorite actions");
        check(grouped.getJSONArray("cards").getJSONObject(1).getJSONObject("card_config").getJSONObject("tap_action").optString("service")
                .equals("button.press"), "Configured action metadata retained without evaluation");
        c.removeRoom("ha:living");
        check(c.haEntities().getJSONObject("light.direct").optString("room").isEmpty()
                &&EntitySync.source(c.haEntities().getJSONObject("light.direct")).equals("knx"), "Room removal retains control source");
        Config.validate(c.data);
    }
}
