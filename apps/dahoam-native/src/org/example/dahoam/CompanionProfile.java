package org.example.dahoam;

import org.json.*;
import java.util.*;

/** Validated companion snapshot. Explicit selection never falls back to an all-entity sync. */
final class CompanionProfile {
    final JSONObject data;
    final Set<String> entities=new HashSet<>(), controls=new HashSet<>();
    final Map<String, JSONObject> states=new HashMap<>();
    static JSONObject inventory(JSONObject objects) throws JSONException {
        JSONObject copy=JsonTree.copy(objects);
        Iterator<String> keys=copy.keys();
        while (keys.hasNext()) {
            JSONObject object=copy.optJSONObject(keys.next());
            if (object!=null&&Capabilities.cover(object.optString("ofun"))) object.put("route_adapter", "2");
            // This app honours per-role exceptions on light routes (see blockedKeys).
            if (object!=null&&Capabilities.light(object.optString("ofun"))) object.put("route_roles", "1");
        }
        return copy;
    }

    /** Light roles HA may leave out of an approval, and the S7 keys each one covers. */
    static final Map<String, List<String>> ROLE_KEYS=new HashMap<>();
    static {
        ROLE_KEYS.put("brightness", Arrays.asList("c03", "c02"));
        ROLE_KEYS.put("brightness_state", Collections.singletonList("a02"));
        ROLE_KEYS.put("color_temp", Collections.singletonList("c04"));
        ROLE_KEYS.put("color_temp_state", Collections.singletonList("a04"));
    }

    /** Valid exception list for a mapping, or null if the mapping has none or an invalid one. */
    static JSONArray exceptions(String entity, JSONObject mapping) {
        if (!mapping.optString("status").equals("exact_with_exceptions")) return null;
        JSONArray roles=mapping.optJSONArray("exceptions");
        if (!EntitySync.domain(entity).equals("light")||roles==null||roles.length()==0||roles.length()>ROLE_KEYS.size()) return null;
        Set<String> seen=new HashSet<>();
        for (int i=0;i<roles.length();i++) if (!ROLE_KEYS.containsKey(roles.optString(i))||!seen.add(roles.optString(i))) return null;
        return roles;
    }

    static boolean accepted(String entity, JSONObject mapping) {
        String status=mapping.optString("status");
        return status.equals("exact")||exceptions(entity, mapping)!=null;
    }

    /** uid -> S7 keys the panel must neither send nor read for that mapped object. */
    static Map<String, Set<String>> blockedKeys(Config config) {
        Map<String, Set<String>> result=new HashMap<>();
        JSONObject entities=config.haEntities();
        Iterator<String> ids=entities.keys();
        while (ids.hasNext()) {
            JSONObject model=entities.optJSONObject(ids.next());
            JSONArray roles=model==null?null:model.optJSONArray("knx_exceptions");
            String uid=model==null?"":model.optString("knx_uid");
            if (roles==null||uid.isEmpty()) continue;
            Set<String> keys=result.computeIfAbsent(uid, k->new HashSet<>());
            for (int i=0;i<roles.length();i++) keys.addAll(ROLE_KEYS.getOrDefault(roles.optString(i), Collections.emptyList()));
        }
        return result;
    }

    private static boolean adapter(String entity, JSONObject mapping) {
        return !EntitySync.domain(entity).equals("cover")||mapping.optInt("adapter_version")==2;
    }

    CompanionProfile(JSONObject value, String expected) throws JSONException {
        data=new JSONObject(value.toString());
        if (data.getInt("protocol")!=1||!data.getString("profile_id").equals(expected)) throw new JSONException("Profile mismatch");
        for (String field:Arrays.asList("floors", "areas", "entities", "devices", "states", "controls",
                "mappings")) data.getJSONArray(field);
        JSONArray registry=data.getJSONArray("entities");
        for (int i=0;i<registry.length();i++) {
            String id=registry.getJSONObject(i).getString("entity_id");
            if (!id.matches("[a-z_]+\\.[a-z0-9_]+")||!entities.add(id)) throw new JSONException("Invalid entity identity");
        }
        JSONArray allowed=data.getJSONArray("controls");
        for (int i=0;i<allowed.length();i++) {
            String id=allowed.getString(i);
            if (!entities.contains(id)) throw new JSONException("Control outside profile");
            controls.add(id);
        }
        JSONArray values=data.getJSONArray("states");
        for (int i=0;i<values.length();i++) {
            JSONObject state=values.getJSONObject(i);
            String id=state.getString("entity_id");
            if (!entities.contains(id)) throw new JSONException("State outside profile");
            states.put(id, state);
        }
    }

    void state(String id, JSONObject value) throws JSONException {
        if (!entities.contains(id)) throw new JSONException("Event outside profile");
        if (value==null) states.remove(id);
        else {
            if (!id.equals(value.getString("entity_id"))) throw new JSONException("State identity mismatch");
            states.put(id, value);
        }
    }

    static boolean eligible(Config config, JSONObject mapping, JSONObject objects) throws JSONException {
        String entity=mapping.getString("entity_id"), uid=mapping.getString("uid");
        JSONObject model=config.haEntities().optJSONObject(entity), object=objects.optJSONObject(uid);
        if (!accepted(entity, mapping)||!adapter(entity, mapping)||model==null||model.optBoolean("disabled")
                ||model.optBoolean("removed")||object==null||!EntitySync.compatible(entity, object)) return false;
        String existing=model.optString("knx_uid"), owner=EntitySync.mappedEntity(config, uid);
        return (existing.isEmpty()||existing.equals(uid))&&(owner.isEmpty()||owner.equals(entity));
    }

    static Config apply(Config original, JSONArray mappings, JSONObject objects) throws JSONException {
        Config next=new Config(original.data);
        Set<String> seen=new HashSet<>(), seenEntities=new HashSet<>();
        for (int i=0;i<mappings.length();i++) {
            JSONObject mapping=mappings.getJSONObject(i);
            String entity=mapping.getString("entity_id"), uid=mapping.getString("uid");
            JSONObject model=next.haEntities().optJSONObject(entity), object=objects.optJSONObject(uid);
            if (!accepted(entity, mapping)||!adapter(entity, mapping)||!seen.add(uid)||!seenEntities.add(entity)
                    ||model==null||model.optBoolean("disabled")||model.optBoolean("removed")||object==null
                    ||!EntitySync.compatible(entity, object)) throw new JSONException("Mapping incompatible");
            String existing=model.optString("knx_uid");
            if (!existing.isEmpty()&&!existing.equals(uid)) throw new JSONException("Existing route conflict");
            EntitySync.mapKnx(next, entity, uid);
            JSONArray roles=exceptions(entity, mapping);
            JSONObject mapped=next.haEntities().getJSONObject(entity);
            if (roles==null) mapped.remove("knx_exceptions");
            else mapped.put("knx_exceptions", new JSONArray(roles.toString()));
        }
        return next;
    }
}
