package org.example.dahoam;

import org.json.*;
import java.util.*;

/** Local locations, KNX bindings and HA entity transport overrides. */
final class Config {
    private static final java.util.regex.Pattern ENTITY_ID=java.util.regex.Pattern.compile("[a-z_]+\\.[a-z0-9_]+"),
            KNX_UID=java.util.regex.Pattern.compile("[0-9]+\\.[0-9]+");
    volatile JSONObject data;
    final boolean removedLegacyControlFlags;
    Config(JSONObject source) throws JSONException {
        data=JsonTree.copy(source);
        if (!data.has("ha_entities")) data.put("ha_entities", new JSONObject());
        boolean migrated=false;
        JSONObject bindings=data.getJSONObject("bindings");
        Iterator<String> ids=bindings.keys();
        while (ids.hasNext()) {
            JSONObject binding=bindings.getJSONObject(ids.next());
            if (binding.has("control_enabled")) {
                binding.remove("control_enabled");
                migrated=true;
            }
        }
        removedLegacyControlFlags=migrated;
        validate(data);
    }

    static Config empty() throws JSONException {
        return new Config(new JSONObject().put("version", 1).put("floors", new JSONArray()).put("rooms", new JSONArray())
                .put("bindings", new JSONObject()));
    }

    static void validate(JSONObject d) throws JSONException {
        if (d.optInt("version")!=1) throw new JSONException("Unsupported configuration version");
        if (d.has("energy")&&!(d.opt("energy") instanceof JSONObject)) throw new JSONException("Invalid energy preferences");
        EnergyPrefs.validate(d.optJSONObject("energy"));
        if (d.has("display")&&!(d.opt("display") instanceof JSONObject)) throw new JSONException("Invalid display preferences");
        DisplayPrefs.validate(d.optJSONObject("display"));
        if (d.has("rotary")&&!(d.opt("rotary") instanceof JSONObject)) throw new JSONException("Invalid rotary preferences");
        RotaryPrefs.validate(d.optJSONObject("rotary"));
        if (d.has("lighting_remote")&&!(d.opt("lighting_remote") instanceof JSONObject)) throw new JSONException("Invalid remote LEDs");
        HaLightingModel.validate(d.optJSONObject("lighting_remote"));
        if (d.has("lighting")&&!(d.opt("lighting") instanceof JSONObject)) throw new JSONException("Invalid lighting preferences");
        LightingPrefs.validate(d.optJSONObject("lighting"));
        if (d.has("buttons")&&!(d.opt("buttons") instanceof JSONObject)) throw new JSONException("Invalid button preferences");
        ButtonPrefs.validate(d.optJSONObject("buttons"));
        if (d.has("panel_layout")&&!(d.opt("panel_layout") instanceof JSONObject)) throw new JSONException("Invalid panel layout");
        PanelLayout.validate(d.optJSONObject("panel_layout"));
        if (d.has("knx_channels")&&!(d.opt("knx_channels") instanceof JSONObject)) throw new JSONException("Invalid KNX channel metadata");
        KnxChannels.validate(d.optJSONObject("knx_channels"));
        if (d.has("panel_cards")&&!(d.opt("panel_cards") instanceof JSONObject)) throw new JSONException("Invalid panel cards");
        PanelCards.validate(d.optJSONObject("panel_cards"));
        Set<String> floors=new HashSet<>(), rooms=new HashSet<>();
        for (int i=0;i<d.getJSONArray("floors").length();i++) {
            JSONObject f=d.getJSONArray("floors").getJSONObject(i);
            String id=f.getString("id");
            if (id.isEmpty()||!floors.add(id)||f.getString("name").trim().isEmpty()) throw new JSONException("Invalid/duplicate floor");
        }
        for (int i=0;i<d.getJSONArray("rooms").length();i++) {
            JSONObject r=d.getJSONArray("rooms").getJSONObject(i);
            String id=r.getString("id");
            if (id.isEmpty()||!rooms.add(id)||r.getString("name").trim().isEmpty()) throw new JSONException("Invalid/duplicate room");
            if (!r.optString("floor").isEmpty()
                    &&!floors.contains(r.getString("floor"))) throw new JSONException("Room references unknown floor");
        }
        String clockRoom=PanelCards.clockRoom(d);
        if (!clockRoom.isEmpty()&&!rooms.contains(clockRoom)) throw new JSONException("Clock references unknown room");
        JSONObject bs=d.getJSONObject("bindings");
        Iterator<String> keys=bs.keys();
        while (keys.hasNext()) {
            String uid=keys.next();
            JSONObject b=bs.getJSONObject(uid);
            if (!KNX_UID.matcher(uid).matches()) throw new JSONException("Invalid KNX UID");
            if (b.has("entity_id")) throw new JSONException("HA entity bindings are not supported");
            if (!b.optString("room").isEmpty()
                    &&!rooms.contains(b.getString("room"))) throw new JSONException("Binding references unknown room");
        }
        if (d.has("ha_entities")&&!(d.opt("ha_entities") instanceof JSONObject)) throw new JSONException("Invalid HA entity model");
        JSONObject entities=d.optJSONObject("ha_entities");
        Set<String> mapped=new HashSet<>();
        if (entities!=null) {
            Iterator<String> ids=entities.keys();
            while (ids.hasNext()) {
                String id=ids.next();
                if (!ENTITY_ID.matcher(id).matches()) throw new JSONException("Invalid HA entity");
                JSONObject e=entities.getJSONObject(id);
                if (!Arrays.asList("ha", "knx", "display")
                        .contains(e.optString("source", "ha"))) throw new JSONException("Invalid control source");
                String uid=e.optString("knx_uid");
                if (!uid.isEmpty()
                        &&(!KNX_UID.matcher(uid).matches()||!mapped.add(uid))) throw new JSONException("Invalid/duplicate KNX mapping");
                if (e.optString("source").equals("knx")&&uid.isEmpty()) throw new JSONException("Missing KNX mapping");
                if (!e.optString("room").isEmpty()
                        &&!rooms.contains(e.optString("room"))) throw new JSONException("Entity references unknown room");
            }
        }

    }

    JSONObject haEntities() {
        JSONObject result=data.optJSONObject("ha_entities");
        if (result==null) {
            result=new JSONObject();
            try {
                data.put("ha_entities", result);
            } catch (JSONException ignored) {
                Logs.ignored("Config.haEntities", ignored);
            }
        }
        return result;
    }

    JSONArray floors() {
        return data.optJSONArray("floors");
    }

    JSONArray rooms() {
        return data.optJSONArray("rooms");
    }

    JSONObject bindings() {
        return data.optJSONObject("bindings");
    }

    JSONObject binding(String uid) {
        JSONObject b=bindings().optJSONObject(uid);
        return b==null?new JSONObject():b;
    }

    /** Replace only the small root so a concurrent writer can finish its existing snapshot. */
    void presentation(String section, Object value) throws JSONException {
        if (!Arrays.asList("panel_layout", "floors", "rooms", "ha_entities", "bindings", "display", "buttons", "rotary", "energy",
                "lighting", "lighting_remote", "panel_cards").contains(section)) throw new JSONException("Invalid presentation section");
        JSONObject previous=data, next=new JSONObject();
        Iterator<String> keys=previous.keys();
        while (keys.hasNext()) {
            String key=keys.next();
            next.put(key, previous.get(key));
        }
        next.put(section, value);
        data=next;
    }

    JSONObject favorite(boolean local, String id, boolean enabled) throws JSONException {
        String section=local?"bindings":"ha_entities";
        JSONObject existing=data.getJSONObject(section), model=existing.optJSONObject(id);
        if (model==null&&!local) throw new JSONException("Missing entity");
        JSONObject replacement=model==null?new JSONObject():JsonTree.copy(model);
        replacement.put("favorite", enabled);
        JSONObject next=new JSONObject();
        Iterator<String> keys=existing.keys();
        while (keys.hasNext()) {
            String key=keys.next();
            next.put(key, existing.get(key));
        }
        next.put(id, replacement);
        presentation(section, next);
        return replacement;
    }

    /** Storage order is local display order. Room moves never change floor or device assignments. */
    boolean moveLocation(boolean floor, String source, String target, boolean after) throws JSONException {
        JSONArray items=floor?floors():rooms();
        JSONObject moving=find(items, source), anchor=find(items, target);
        if (moving==null||anchor==null||source.equals(target)||!floor&&!moving.optString("floor")
                .equals(anchor.optString("floor"))) return false;
        JSONArray next=new JSONArray();
        for (int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            String id=item.getString("id");
            if (id.equals(source)) continue;
            if (id.equals(target)&&!after) next.put(moving);
            next.put(item);
            if (id.equals(target)&&after) next.put(moving);
        }
        presentation(floor?"floors":"rooms", next);
        return true;
    }

    String roomName(String id) {
        for (int i=0;i<rooms().length();i++) {
            JSONObject r=rooms().optJSONObject(i);
            if (r.optString("id").equals(id)) return r.optString("name");
        }
        return "Nicht zugeordnet";
    }

    void removeRoom(String id) throws JSONException {
        JSONArray next=new JSONArray();
        for (int i=0;i<rooms().length();i++) if (!rooms().getJSONObject(i).getString("id").equals(id)) next.put(rooms().getJSONObject(i));
        data.put("rooms", next);
        JSONObject clock=PanelCards.clock(this);
        if (clock.optString("room").equals(id)) {
            clock.put("room", "");
            if (clock.optBoolean("enabled")&&!clock.optBoolean("favorite")&&!clock.optBoolean("home")) clock.put("home", true);
        }
        // The room's own badges go with it.
        JSONObject cards=data.optJSONObject("panel_cards");
        if (cards!=null) data.put("panel_cards", FavoriteBadges.withoutRoom(cards, id));
        Iterator<String> entities=haEntities().keys();
        while (entities.hasNext()) {
            JSONObject e=haEntities().getJSONObject(entities.next());
            if (e.optString("room").equals(id)) e.put("room", "").put("room_override", true);
        }
        Iterator<String> k=bindings().keys();
        while (k.hasNext()) {
            JSONObject b=bindings().getJSONObject(k.next());
            if (b.optString("room").equals(id)) b.put("room", "");
        }
    }

    void removeFloor(String id) throws JSONException {
        JSONArray next=new JSONArray();
        for (int i=0;i<floors().length();i++) if (!floors().getJSONObject(i).getString("id").equals(id)) next.put(floors()
                .getJSONObject(i));
        data.put("floors", next);
        for (int i=0;i<rooms().length();i++) {
            JSONObject r=rooms().getJSONObject(i);
            if (r.optString("floor").equals(id)) r.put("floor", "");
        }
    }

    /** Registry-only merge preserves local rooms, overrides, and all bindings. Deleted HA records become local. */
    void mergeHa(JSONArray hf, JSONArray ha) throws JSONException {
        Set<String> floorIds=new HashSet<>(), areaIds=new HashSet<>();
        for (int i=0;i<hf.length();i++) {
            JSONObject f=hf.getJSONObject(i);
            String id="ha:"+f.getString("floor_id");
            floorIds.add(id);
            JSONObject existing=find(floors(), id);
            if (existing==null) {
                existing=new JSONObject().put("id", id).put("name", f.getString("name")).put("source", "ha");
                floors().put(existing);
            }
            if (!existing.optBoolean("name_override")) existing.put("name", f.getString("name"));
            existing.put("source", "ha").put("level", f.optInt("level", 0));
        }
        for (int i=0;i<ha.length();i++) {
            JSONObject a=ha.getJSONObject(i);
            String id="ha:"+a.getString("area_id");
            areaIds.add(id);
            JSONObject existing=find(rooms(), id);
            String fid=a.isNull("floor_id")?"":"ha:"+a.optString("floor_id");
            if (!floorIds.contains(fid)) fid="";
            if (existing==null) {
                existing=new JSONObject().put("id", id).put("name", a.getString("name")).put("floor", fid).put("source", "ha");
                rooms().put(existing);
            }
            if (!existing.optBoolean("name_override")) existing.put("name", a.getString("name"));
            if (!existing.optBoolean("floor_override")) existing.put("floor", fid);
            if (!existing.optBoolean("icon_override")) existing.put("icon", a.optString("icon", ""));
            existing.put("ha_name", a.getString("name")).put("source", "ha");
        }
        for (int i=0;i<floors().length();i++) {
            JSONObject f=floors().getJSONObject(i);
            if (f.optString("source").equals("ha")&&!floorIds.contains(f.optString("id"))) f.put("source", "local");
        }
        for (int i=0;i<rooms().length();i++) {
            JSONObject r=rooms().getJSONObject(i);
            if (r.optString("source").equals("ha")&&!areaIds.contains(r.optString("id"))) r.put("source", "local");
        }
        validate(data);
    }

    static JSONObject find(JSONArray a, String id) {
        for (int i=0;i<a.length();i++) {
            JSONObject o=a.optJSONObject(i);
            if (o!=null&&o.optString("id").equals(id)) return o;
        }
        return null;
    }
}
