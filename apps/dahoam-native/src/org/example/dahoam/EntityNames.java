package org.example.dahoam;

import org.json.JSONObject;

/** Resolve presentation names without changing HA identity or KNX route metadata. */
final class EntityNames {
    static String name(Config config, String entity, JSONObject state, String fallback) {
        JSONObject model=config.haEntities().optJSONObject(entity);
        if (model!=null) {
            String local=model.optString("name").trim();
            if (model.optBoolean("name_override")&&!local.isEmpty()) return local;
            if (EntitySync.source(model).equals("knx")) {
                String binding=config.binding(model.optString("knx_uid")).optString("name").trim();
                if (!binding.isEmpty()) return binding;
            }
        }
        JSONObject attrs=state==null?null:state.optJSONObject("attributes");
        String live=attrs==null?"":attrs.optString("friendly_name").trim();
        if (!live.isEmpty()) return live;
        String saved=model==null?"":model.optString("name").trim();
        if (!saved.isEmpty()) return saved;
        return fallback==null||fallback.trim().isEmpty()?entity:fallback;
    }
}
