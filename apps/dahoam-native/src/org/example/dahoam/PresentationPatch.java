package org.example.dahoam;

import org.json.*;
import java.util.*;

/** Small detached edit, merged into the latest saved config on the storage worker. */
final class PresentationPatch {
    final String section;
    private final JSONObject layout;
    private final List<String> order;
    private String favoriteId;
    private boolean favoriteValue;
    private PresentationPatch(String section, JSONObject layout, List<String> order) {
        this.section=section;
        this.layout=layout;
        this.order=order;
    }

    static PresentationPatch layout(JSONObject prefs) throws JSONException {
        PanelLayout.validate(prefs);
        return new PresentationPatch("panel_layout", JsonTree.copy(prefs), null);
    }

    static PresentationPatch preferences(String section, JSONObject prefs) throws JSONException {
        switch (section) {
            case "panel_cards":
                PanelCards.validate(prefs);
                break;
            case "lighting_remote":
                HaLightingModel.validate(prefs);
                break;
            case "lighting":
                LightingPrefs.validate(prefs);
                break;
            case "energy":
                EnergyPrefs.validate(prefs);
                break;
            case "display":
                DisplayPrefs.validate(prefs);
                break;
            case "buttons":
                ButtonPrefs.validate(prefs);
                break;
            case "rotary":
                RotaryPrefs.validate(prefs);
                break;
            default:
                throw new JSONException("Invalid preferences section");
        }
        return new PresentationPatch(section, JsonTree.copy(prefs), null);
    }

    static PresentationPatch order(boolean floor, JSONArray items) throws JSONException {
        List<String> ids=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for (int i=0;i<items.length();i++) {
            String id=items.getJSONObject(i).getString("id");
            if (!seen.add(id)) throw new JSONException("Duplicate location");
            ids.add(id);
        }
        return new PresentationPatch(floor?"floors":"rooms", null, ids);
    }

    static PresentationPatch favorite(boolean local, String id, boolean enabled) throws JSONException {
        if (!id.matches(local?"[0-9]+\\.[0-9]+":"[a-z_]+\\.[a-z0-9_]+")) throw new JSONException("Invalid favorite identity");
        PresentationPatch patch=new PresentationPatch(local?"bindings":"ha_entities", null, null);
        patch.favoriteId=id;
        patch.favoriteValue=enabled;
        return patch;
    }

    Object current(Config config) {
        JSONObject sectionData=config.data.optJSONObject(section);
        return favoriteId==null?config.data.opt(section):sectionData==null?null:sectionData.opt(favoriteId);
    }

    void apply(Config target) throws JSONException {
        apply(target.data);
    }

    void apply(JSONObject target) throws JSONException {
        if (favoriteId!=null) {
            JSONObject members=target.getJSONObject(section), model=members.optJSONObject(favoriteId);
            if (model==null) {
                if (!section.equals("bindings")) return;
                model=new JSONObject();
                members.put(favoriteId, model);
            }
            model.put("favorite", favoriteValue);
            return;
        }
        if (layout!=null) {
            target.put(section, JsonTree.copy(layout));
            return;
        }
        // Use the latest definitions: never restore deleted locations or undo renamed/reassigned rooms.
        JSONArray current=target.getJSONArray(section), next=new JSONArray();
        Map<String, JSONObject> available=new LinkedHashMap<>();
        for (int i=0;i<current.length();i++) {
            JSONObject item=current.getJSONObject(i);
            available.put(item.getString("id"), item);
        }
        for (String id:order) {
            JSONObject item=available.remove(id);
            if (item!=null) next.put(item);
        }
        for (JSONObject item:available.values()) next.put(item);
        target.put(section, next);
    }
}
