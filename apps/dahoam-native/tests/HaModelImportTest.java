package org.example.dahoam;
import org.json.*;
import java.util.*;
import static org.example.dahoam.ModelTest.check;
final class HaModelImportTest {
    static void run() throws Exception {
        Config config=Config.empty();
        JSONArray floors=new JSONArray("[{floor_id:'ground',name:'Ground'}]"),
                areas=new JSONArray("[{area_id:'room',floor_id:'ground',name:'Room'}]");
        config.mergeHa(floors, areas);
        config.haEntities()
                .put("light.example", new JSONObject().put("entity_id", "light.example").put("room", "ha:room").put("name", "Local name")
                .put("name_override", true).put("favorite", true));
        EntitySync.mapKnx(config, "light.example", "1.1");
        JSONObject presentation=new JSONObject().put("hidden", new JSONArray().put("ha:light.example"))
                .put("rooms", new JSONObject().put("ha:room", new JSONArray().put("ha:light.example")));
        config.data.put("panel_layout", presentation);
        JSONObject displays=new JSONObject().put("cards", new JSONArray()).put("views", new JSONArray());
        String original=config.data.toString(), originalDisplays=displays.toString();
        JSONArray entities=new JSONArray("[{entity_id:'light.example',area_id:'room',original_name:'Remote name'},{entity_id:'sensor.new',area_id:'room'}]");
        HaModelImport.Result imported=HaModelImport.registry(config, displays, floors, areas, entities, new JSONArray(), new HashMap<>(),
                "live");
        check(config.data.toString().equals(original)&&displays.toString().equals(originalDisplays),
                "Background import leaves input models unchanged");
        JSONObject entity=imported.config.haEntities().getJSONObject("light.example");
        check(entity.optString("name").equals("Local name")&&entity.optBoolean("favorite")&&EntitySync.source(entity).equals("knx"),
                "Import preserves names, favorites and KNX mapping");
        check(imported.config.data.getJSONObject("panel_layout").toString().equals(presentation.toString()),
                "Import preserves local order and filtering");
        check(imported.config.haEntities().has("sensor.new")&&imported.displays.getJSONArray("cards").length()==2,
                "New entities are included in detached native model");
        HaModelImport.Result smaller=HaModelImport.registry(imported.config, imported.displays, floors, areas,
                new JSONArray("[{entity_id:'sensor.new',area_id:'room'}]"), new JSONArray(), new HashMap<>(), "live");
        check(EntitySync.currentCount(smaller.config)==1&&smaller.config.haEntities().getJSONObject("light.example").optBoolean("removed"),
                "Filtered sync marks older records removed and counts only the current selection");
        check(EntitySync.inSettings(smaller.config.haEntities().getJSONObject("light.example")),
                "Commissioned local routes remain manageable outside HA sync selection");
        HaModelImport.Result back=HaModelImport.registry(smaller.config, smaller.displays, floors, areas, entities, new JSONArray(),
                new HashMap<>(), "live");
        check(!back.config.haEntities().getJSONObject("light.example").optBoolean("removed")&&back.config.haEntities()
                .getJSONObject("light.example").optBoolean("favorite"), "Returning entities recover local preferences");
        Config stateOnly=Config.empty();
        stateOnly.haEntities().put("sensor.helper", new JSONObject().put("removed", true).put("favorite", true));
        Map<String, JSONObject> helperState=new HashMap<>();
        helperState.put("sensor.helper", new JSONObject("{state:'12',attributes:{}}"));
        EntitySync.merge(stateOnly, new JSONArray(), new JSONArray(), helperState);
        check(!stateOnly.haEntities().getJSONObject("sensor.helper").optBoolean("removed")&&stateOnly.haEntities()
                .getJSONObject("sensor.helper").optBoolean("favorite"),
                "Returning state-only entities are reactivated without losing preferences");
        boolean failed=false;
        try {
            HaModelImport.registry(config, displays, new JSONArray().put(new JSONObject()), areas, entities, new JSONArray(),
                    new HashMap<>(), "live");
        } catch (JSONException expected) {
            failed=true;
        }
        check(failed&&config.data.toString().equals(original), "Malformed sync cannot partially mutate live configuration");
        Config automatic=Config.empty();
        automatic.bindings().put("1.122", new JSONObject("{control_enabled:false,favorite:true}"));
        JSONArray scenes=new JSONArray("[{entity_id:'scene.test',original_name:'Scene',area_id:'room'},{entity_id:'light.new',area_id:'room'}]");
        JSONObject snapshot=new JSONObject("{protocol:1,profile_id:'p',floors:[],areas:[],devices:[],entities:[{entity_id:'scene.test'},{entity_id:'light.new'}],states:[],controls:['scene.test','light.new'],mappings:[{entity_id:'scene.test',uid:'1.122',status:'exact'}]}");
        CompanionProfile profile=new CompanionProfile(snapshot, "p");
        JSONObject objects=new JSONObject("{'1.122':{ofun:'44'},'1.1':{ofun:'2'}}");
        HaModelImport.Result auto=HaModelImport.registry(automatic, displays, floors, areas, scenes, new JSONArray(), new HashMap<>(),
                "live", profile, objects);
        check(!auto.mappingError&&auto.mappingCount==1&&auto.config.haEntities().getJSONObject("scene.test").optString("knx_uid")
                .equals("1.122"), "Approved scenes automatically map after registry import");
        check(!automatic.haEntities().has("scene.test")&&!auto.config.binding("1.122").has("control_enabled")&&auto.config.binding("1.122")
                .optBoolean("favorite"), "Auto import removes legacy permission while preserving favorites and detached input");
        HaModelImport.Result repeated=HaModelImport.registry(auto.config, auto.displays, floors, areas, scenes, new JSONArray(),
                new HashMap<>(), "live", profile, objects);
        check(repeated.config.data.toString().equals(auto.config.data.toString()), "Repeated approved sync is idempotent");
        snapshot.getJSONArray("mappings").put(new JSONObject("{entity_id:'light.new',uid:'1.1',status:'exact'}"));
        profile=new CompanionProfile(snapshot, "p");
        Config conflict=new Config(automatic.data);
        conflict.haEntities().put("scene.other", new JSONObject("{knx_uid:'1.122',source:'knx'}"));
        HaModelImport.Result blocked=HaModelImport.registry(conflict, displays, floors, areas, scenes, new JSONArray(), new HashMap<>(),
                "live", profile, objects);
        check(blocked.mappingError&&blocked.mappingCount==1&&blocked.config.haEntities().getJSONObject("light.new").optString("knx_uid")
                .equals("1.1")&&!blocked.config.haEntities().getJSONObject("scene.test").has("knx_uid"),
                "Conflicting routes are preserved while independent approvals and registry import succeed");
        blocked=HaModelImport.registry(automatic, displays, floors, areas, scenes, new JSONArray(), new HashMap<>(), "live", profile,
                new JSONObject());
        check(blocked.mappingError&&blocked.mappingCount==0, "Missing KNX inventory defers the complete batch");
        snapshot.put("controls", new JSONArray("['light.new']"));
        profile=new CompanionProfile(snapshot, "p");
        blocked=HaModelImport.registry(automatic, displays, floors, areas, scenes, new JSONArray(), new HashMap<>(), "live", profile,
                objects);
        check(blocked.mappingError&&!blocked.config.haEntities().getJSONObject("scene.test").has("knx_uid"),
                "Automatic routes require current profile control permission");
        snapshot.put("mappings", new JSONArray());
        profile=new CompanionProfile(snapshot, "p");
        HaModelImport.Result revoked=HaModelImport.registry(auto.config, auto.displays, floors, areas, scenes, new JSONArray(),
                new HashMap<>(), "live", profile, objects);
        check(!revoked.mappingError&&revoked.config.haEntities().getJSONObject("scene.test").optString("knx_uid").equals("1.122"),
                "Empty or revoked approvals do not delete an existing local route");

    }
}
