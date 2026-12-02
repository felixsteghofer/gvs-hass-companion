package org.example.dahoam;

import org.json.*;

/** Panel-owned cards (the clock) and page badges (Favoriten, Zuhause, rooms), independent of the HA entity registry and dashboard import. */
final class PanelCards {
    static JSONObject clock(Config config) {
        JSONObject cards=config.data.optJSONObject("panel_cards");
        JSONObject clock=cards==null?null:cards.optJSONObject("clock");
        return clock==null?new JSONObject():clock;
    }

    static String clockRoom(JSONObject data) {
        JSONObject cards=data.optJSONObject("panel_cards"), clock=cards==null?null:cards.optJSONObject("clock");
        return clock==null?"":clock.optString("room");
    }

    static boolean enabled(Config config) {
        return true;
    }

    static boolean home(Config config) {
        return true;
    }

    static boolean favorite(Config config) {
        return enabled(config)&&clock(config).optBoolean("favorite");
    }

    static boolean room(Config config, String id) {
        return enabled(config)&&!id.isEmpty()&&id.equals(clock(config).optString("room"));
    }

    static JSONObject card() {
        try {
            return new JSONObject().put("native_type", "native:clock").put("name", "Datum & Uhrzeit").put("card_config", new JSONObject());
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static boolean isClock(JSONObject card) {
        return "native:clock".equals(card.optString("native_type"));
    }

    static void validate(JSONObject cards) throws JSONException {
        if (cards==null) return;
        if (cards.has("badges")&&!(cards.opt("badges") instanceof JSONArray)) throw new JSONException("Invalid badges");
        FavoriteBadges.validate(cards.optJSONArray("badges"));
        FavoriteBadges.validatePages(cards.opt("page_badges"));
        if (cards.has("clock")&&!(cards.opt("clock") instanceof JSONObject)) throw new JSONException("Invalid clock card");
        JSONObject c=cards.optJSONObject("clock");
        if (c==null) return;
        for (String flag:new String[]{"enabled", "home", "favorite", "seconds"}) if (c.has(flag)
                &&!(c.opt(flag) instanceof Boolean)) throw new JSONException("Invalid clock option");
        if (c.has("room")&&!(c.opt("room") instanceof String)) throw new JSONException("Invalid clock room");
        if (!java.util.Arrays.asList("auto", "panel")
                .contains(c.optString("source", "auto"))) throw new JSONException("Invalid clock source");
    }
}
