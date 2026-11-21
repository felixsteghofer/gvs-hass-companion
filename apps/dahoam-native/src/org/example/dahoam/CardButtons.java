package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Profile-scoped virtual card targets; resolve fresh metadata on every button press. */
final class CardButtons {
    static boolean target(String value) {
        return value!=null&&value.matches("card:[a-f0-9]{64}");
    }

    static String target(JSONObject card) {
        return card!=null&&RoomLighting.is(card)&&!card.optString("profile_id").isEmpty()&&card.optString("id")
                .matches("[a-z0-9_]{1,64}")?PanelLayout.card(card):"";
    }

    static JSONObject find(Config config, String target) {
        if (!target(target)) return null;
        JSONArray cards=config.data.optJSONArray("ha_cards");
        for (int i=0;cards!=null&&i<cards.length();i++) {
            JSONObject card=cards.optJSONObject(i);
            if (target.equals(target(card))) return card;
        }
        return null;
    }

    static String route(JSONObject card, long session) {
        String target=target(card), revision=card==null?"":card.optString("revision");
        return target.isEmpty()||!revision.matches("[a-f0-9]{64}")?"":target+":"+revision+":"+session;
    }

    static boolean powerAction(String action) {
        return Arrays.asList("toggle", "on", "off").contains(action);
    }

    static List<ButtonActions.Option> options(JSONObject card) {
        List<ButtonActions.Option> result=new ArrayList<>();
        if (card==null) return result;
        boolean on=card.optBoolean("scene_on_allowed"), off=card.optBoolean("scene_off_allowed");
        if (on||off) ButtonActions.option(result, "toggle", "Ein / Aus umschalten");
        if (on) ButtonActions.option(result, "on", "Einschalten");
        if (off) ButtonActions.option(result, "off", "Ausschalten");
        return result;
    }

    static String action(JSONObject card, Map<String, JSONObject> states, String requested) {
        if (card==null||!powerAction(requested)) return "";
        String action=requested;
        if (action.equals("toggle")) {
            String power=RoomLighting.power(card, states);
            if (power.equals("unknown")) return "";
            action=power.equals("on")?"off":"on";
        }
        return card.optBoolean(action.equals("on")?"scene_on_allowed":"scene_off_allowed")?action:"";
    }
}
