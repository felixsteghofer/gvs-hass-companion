package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Detached local model transformation. No serial ports, hardware locks or service calls. */
final class HaModelImport {
    static final class Result {
        final Config config;
        final JSONObject displays;
        final int mappingCount;
        final boolean mappingError;
        Result(Config config, JSONObject displays, int count, boolean error) {
            this.config=config;
            this.displays=displays;
            mappingCount=count;
            mappingError=error;
        }
    }

    static Result registry(Config existing, JSONObject displays, JSONArray floors, JSONArray areas, JSONArray entities, JSONArray devices,
            Map<String, JSONObject> states, String source) throws JSONException {
        return registry(existing, displays, floors, areas, entities, devices, states, source, null, new JSONObject());
    }

    static Result registry(Config existing, JSONObject displays, JSONArray floors, JSONArray areas, JSONArray entities, JSONArray devices,
            Map<String, JSONObject> states, String source, CompanionProfile profile, JSONObject objects) throws JSONException {
        Config next=new Config(existing.data);
        next.mergeHa(floors, areas);
        EntitySync.merge(next, entities, devices, states);
        next.data.put("ha_sync_source", source);
        if (profile!=null&&profile.data.has("knx_channels")) next.data.put("knx_channels",
                KnxChannels.parse(profile.data.getJSONArray("knx_channels"), objects));
        next.data.put("ha_cards", RoomLighting.parse(profile==null?null:profile.data.optJSONArray("cards")));
        JSONArray cachedCards=next.data.getJSONArray("ha_cards");
        for (int i=0;i<cachedCards.length();i++) cachedCards.getJSONObject(i).put("profile_id", profile.data.getString("profile_id"));
        int count=0;
        boolean error=false;
        if (profile!=null) {
            JSONArray mappings=profile.data.getJSONArray("mappings");
            try {
                JSONArray accepted=new JSONArray();
                Set<String> entitiesSeen=new HashSet<>(), slotsSeen=new HashSet<>();
                for (int i=0;i<mappings.length();i++) {
                    JSONObject mapping=mappings.getJSONObject(i);
                    String entity=mapping.getString("entity_id"), uid=mapping.getString("uid");
                    if (!entitiesSeen.add(entity)||!slotsSeen.add(uid)) throw new JSONException("Ambiguous approvals");
                    if (profile.controls.contains(entity)&&CompanionProfile.eligible(next, mapping, objects)) accepted.put(mapping);
                    else error=true;
                }
                if (accepted.length()>0) {
                    next=CompanionProfile.apply(next, accepted, objects);
                    count=accepted.length();
                }
            } catch (JSONException invalid) {
                error=true;
            }
        }
        JSONObject nextDisplays=JsonTree.copy(displays);
        DashboardImport.supplement(nextDisplays, next);
        return new Result(next, nextDisplays, count, error);
    }
}
