package org.example.dahoam;

import org.json.*;
import java.util.*;

/**
 * Favoriten badges, owned by the panel: an ordered list in panel_cards.badges of
 * {"target": "ha:&lt;entity_id&gt;" | "knx:&lt;uid&gt;", "name"?}. The name is an optional alias.
 * A KNX target is a local KNX object; an HA entity whose control source is KNX also reads KNX.
 */
final class FavoriteBadges {
    static final int MAX=12, MAX_ALIAS=40;
    private static final java.util.regex.Pattern TARGET=java.util.regex.Pattern
            .compile("ha:[a-z_]+\\.[a-z0-9_]+|knx:[0-9]+\\.[0-9]+");

    private FavoriteBadges() {}

    static JSONArray list(Config config) {
        JSONObject cards=config.data.optJSONObject("panel_cards");
        JSONArray badges=cards==null?null:cards.optJSONArray("badges");
        return badges==null?new JSONArray():badges;
    }

    static boolean contains(JSONArray badges, String target) {
        for (int i=0;i<badges.length();i++) if (target.equals(badges.optJSONObject(i).optString("target"))) return true;
        return false;
    }

    /** A badge entry; a blank alias is left out. */
    static JSONObject item(String target, String alias) throws JSONException {
        JSONObject item=new JSONObject().put("target", target);
        String name=alias==null?"":alias.trim();
        if (!name.isEmpty()) item.put("name", name);
        return item;
    }

    /** A copy of the panel_cards section with these badges; an empty list removes the key. */
    static JSONObject withBadges(JSONObject panelCards, JSONArray badges) throws JSONException {
        JSONObject next=JsonTree.copy(panelCards==null?new JSONObject():panelCards);
        if (badges.length()==0) next.remove("badges");
        else next.put("badges", new JSONArray(badges.toString()));
        validate(next.optJSONArray("badges"));
        return next;
    }

    static void validate(JSONArray badges) throws JSONException {
        if (badges==null) return;
        if (badges.length()>MAX) throw new JSONException("Too many badges");
        Set<String> seen=new HashSet<>();
        for (int i=0;i<badges.length();i++) {
            if (!(badges.opt(i) instanceof JSONObject)) throw new JSONException("Invalid badge");
            JSONObject b=badges.getJSONObject(i);
            Iterator<String> keys=b.keys();
            while (keys.hasNext()) if (!Arrays.asList("target", "name").contains(keys.next())) throw new JSONException("Invalid badge");
            Object target=b.opt("target");
            if (!(target instanceof String)||!TARGET.matcher((String) target).matches()||!seen.add((String) target))
                throw new JSONException("Invalid/duplicate badge target");
            if (b.has("name")&&(!(b.opt("name") instanceof String)
                    ||b.getString("name").trim().length()>MAX_ALIAS)) throw new JSONException("Invalid badge alias");
        }
    }
}
