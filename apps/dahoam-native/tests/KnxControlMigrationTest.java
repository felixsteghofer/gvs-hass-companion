package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Old permission values must not survive or obstruct an existing local route. */
final class KnxControlMigrationTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() throws Exception {
        Config original=Config.empty();
        original.haEntities().put("scene.test", new JSONObject("{source:'knx',knx_uid:'1.121',name:'Scene'}"));
        original.bindings().put("1.121", new JSONObject("{control_enabled:false,name:'Scene',favorite:true}"));
        original.bindings().put("1.122", new JSONObject("{control_enabled:true,name:'Other'}"));
        JSONObject old=JsonTree.copy(original.data);
        Config migrated=new Config(old);
        check(migrated.removedLegacyControlFlags&&!migrated.binding("1.121").has("control_enabled")&&!migrated.binding("1.122")
                .has("control_enabled"), "Both enabled and disabled legacy flags are removed");
        check(old.getJSONObject("bindings").getJSONObject("1.121").has("control_enabled"),
                "Migration leaves its input detached for recovery");
        check(EntitySync.mappedEntity(migrated, "1.121").equals("scene.test")
                &&EntitySync.source(migrated.haEntities().getJSONObject("scene.test")).equals("knx")&&migrated.binding("1.121")
                .getBoolean("favorite"), "Existing scene route, identity and favorite survive migration");
        ButtonActions.Command command=ButtonActions.knxCommand(new JSONObject("{ofun:'44'}"), new HashMap<>(), "activate");
        check(command!=null&&command.key.equals("c02")&&command.value.equals("1")
                &&Capabilities.allowed(new JSONObject("{ofun:'44'}"), command.key, command.value, 0),
                "Scene route supports its typed local command without a permission flag");
        Config restored=new Config(new JSONObject(migrated.data.toString()));
        check(!restored.removedLegacyControlFlags&&restored.data.toString().equals(migrated.data.toString()),
                "Migration is stable across save/reload");
        EntitySync.mapKnx(restored, "scene.test", "");
        check(EntitySync.source(restored.haEntities().getJSONObject("scene.test")).equals("ha")&&EntitySync.mappedEntity(restored, "1.121")
                .isEmpty(), "Removing a mapping changes the route without introducing a second permission state");
    }
}
