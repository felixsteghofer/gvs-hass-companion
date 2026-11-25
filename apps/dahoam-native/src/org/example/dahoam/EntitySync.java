package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Registry identity and placement, independent of transport and dashboard layout. */
final class EntitySync {
    static String haName(String id, JSONObject entry, JSONObject state) {
        JSONObject attrs=state==null?null:state.optJSONObject("attributes");
        if (attrs!=null&&!attrs.isNull("friendly_name")&&!attrs.optString("friendly_name")
                .isEmpty()) return attrs.optString("friendly_name");
        for (String key:Arrays.asList("name", "original_name")) if (entry!=null&&!entry.isNull(key)&&!entry.optString(key)
                .isEmpty()) return entry.optString(key);
        return id;
    }

    /** Removed HA records retain preferences for re-sync; commissioned local routes stay manageable. */
    static boolean inSettings(JSONObject model) {
        return model!=null&&(!model.optBoolean("removed")||source(model).equals("knx"));
    }

    static int currentCount(Config config) {
        int count=0;
        Iterator<String> ids=config.haEntities().keys();
        while (ids.hasNext()) if (!config.haEntities().optJSONObject(ids.next()).optBoolean("removed")) count++;
        return count;
    }

    static String domain(String id) {
        int p=id.indexOf('.');
        return p<0?"":id.substring(0, p);
    }

    static String category(String id) {
        switch (domain(id)) {
            case "light":
                return "Beleuchtung";
            case "cover":
                return "Beschattung";
            case "climate":
            case "fan":
                return "Raumklima";
            case "media_player":
                return "Medien";
            case "switch":
            case "input_boolean":
                return "Schalter";
            case "scene":
            case "button":
            case "input_button":
                return "Aktionen";
            case "select":
            case "input_select":
            case "number":
            case "input_number":
                return "Einstellungen";
            default:
                return "Informationen";
        }
    }

    static void merge(Config config, JSONArray registry, JSONArray devices, Map<String, JSONObject> states) throws JSONException {
        JSONObject models=config.haEntities();
        Map<String, String> deviceAreas=new HashMap<>();
        Set<String> seen=new HashSet<>();
        for (int i=0;i<devices.length();i++) {
            JSONObject d=devices.getJSONObject(i);
            if (!d.isNull("area_id")) deviceAreas.put(d.optString("id"), d.optString("area_id"));
        }
        for (int i=0;i<registry.length();i++) {
            JSONObject e=registry.getJSONObject(i);
            String id=e.getString("entity_id");
            if (!id.matches("[a-z_]+\\.[a-z0-9_]+")) continue;
            seen.add(id);
            JSONObject m=models.optJSONObject(id);
            if (m==null) {
                m=new JSONObject().put("source", "ha");
                models.put(id, m);
            }
            String area=e.isNull("area_id")?deviceAreas.get(e.optString("device_id")):e.optString("area_id");
            String room=area==null||area.isEmpty()?"":"ha:"+area;
            if (Config.find(config.rooms(), room)==null) room="";
            JSONObject state=states.get(id), attrs=state==null?null:state.optJSONObject("attributes");
            String name=haName(id, e, state);
            if (!m.optBoolean("name_override")) m.put("name", name);
            if (!m.optBoolean("room_override")) m.put("room", room);
            m.put("entity_id", id).put("platform", e.optString("platform")).put("device_id", e.optString("device_id"))
                    .put("unique_id", e.optString("unique_id"))
                    .put("labels", e.optJSONArray("labels")==null?new JSONArray():e.optJSONArray("labels"))
                    .put("disabled", !e.isNull("disabled_by")&&!e.optString("disabled_by").isEmpty())
                    .put("registry_hidden", !e.isNull("hidden_by")&&!e.optString("hidden_by").isEmpty())
                    .put("diagnostic", !e.isNull("entity_category")&&!e.optString("entity_category").isEmpty()).put("removed", false);
            // Badges are panel-owned now; drop the flag older integrations set.
            m.remove("badge_only");
            if (!m.optBoolean("icon_override")) m.put("icon", !e.isNull("icon")?e.optString("icon"):attrs==null?"":attrs.optString("icon"));
        }
        // State-only helpers and YAML entities may have no registry entry. Never infer their room from a name.
        for (String id:states.keySet()) if (!seen.contains(id)&&!models.has(id)) models.put(id, new JSONObject().put("entity_id", id)
                .put("name", states.get(id).optJSONObject("attributes")==null?id:states.get(id).optJSONObject("attributes")
                .optString("friendly_name", id)).put("source", "ha").put("room", "").put("state_only", true));
        Iterator<String> keys=models.keys();
        while (keys.hasNext()) {
            String id=keys.next();
            JSONObject m=models.getJSONObject(id);
            m.put("removed", !seen.contains(id)&&!states.containsKey(id));
        }
        Config.validate(config.data);
    }

    static String roomFor(Config config, JSONObject card) {
        if (card.optBoolean("layout_room")) {
            String room=card.optString("room");
            return Config.find(config.rooms(), room)==null?"":room;
        }
        JSONObject m=config.haEntities().optJSONObject(card.optString("entity_id"));
        if (m!=null) return m.optString("room");
        String id=card.optString("room");
        return Config.find(config.rooms(), id)==null?"":id;
    }

    static String source(JSONObject model) {
        return model.optString("knx_uid").isEmpty()?model.optString("source", "ha"):"knx";
    }

    static String mappedEntity(Config c, String uid) {
        Iterator<String> keys=c.haEntities().keys();
        while (keys.hasNext()) {
            String id=keys.next();
            if (uid.equals(c.haEntities().optJSONObject(id).optString("knx_uid"))) return id;
        }
        return "";
    }

    static boolean compatible(String entity, JSONObject knx) {
        String d=domain(entity), f=knx.optString("ofun");
        return d.equals("light")?Capabilities.light(f):d.equals("cover")?Capabilities.cover(f):d.equals("climate")?Capabilities.climate(f):d.equals("scene")?f.equals("44"):d.equals("switch")?Capabilities.light(f):false;
    }

    static void mapKnx(Config c, String entity, String uid) throws JSONException {
        JSONObject m=c.haEntities().getJSONObject(entity);
        String previous=mappedEntity(c, uid);
        if (!uid.isEmpty()&&!previous.isEmpty()&&!previous.equals(entity)) throw new JSONException("KNX object is already mapped");
        m.put("knx_uid", uid).put("source", uid.isEmpty()?"ha":"knx");
        if (!uid.isEmpty()) {
            JSONObject b=c.binding(uid);
            b.put("room", m.optString("room"));
            if (b.optString("name").isEmpty()) b.put("name", m.optString("name", entity));
            c.bindings().put(uid, b);
        }
        Config.validate(c.data);
    }
}
