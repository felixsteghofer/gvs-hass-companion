package org.example.dahoam;
import org.json.*;

/** Shared, platform-independent media feedback; stale metadata never hides availability. */
final class MediaPresentation {
    static boolean canonicalCard(JSONObject card) {
        if (!EntitySync.domain(card.optString("entity_id")).equals("media_player")||!card.optString("attribute").isEmpty()) return false;
        if (!java.util.Arrays.asList("", "button", "media-control", "custom:mini-media-player", "custom:mushroom-media-player-card",
                "custom:button-card", "custom:mushroom-template-card").contains(card.optString("native_type"))) return false;
        JSONObject spec=card.optJSONObject("card_config"), tap=spec==null?null:spec.optJSONObject("tap_action");
        return tap==null||java.util.Arrays.asList("", "more-info", "toggle", "none").contains(tap.optString("action"));
    }

    static String summary(JSONObject state, boolean connected) {
        if (!connected) return "Nicht verbunden";
        String raw=state==null?"unavailable":state.optString("state", "unknown"), label=StateLabels.display(raw);
        if (!raw.equals("playing")&&!raw.equals("paused")) return label;
        JSONObject attrs=HaCommands.attrs(state);
        String title=attrs.optString("media_title");
        int volume=MediaVolume.percent(attrs.optDouble("volume_level", Double.NaN));
        return label+(title.isEmpty()?"":" · "+title)+(volume<0?"":" · "+volume+" %");
    }

    static String title(JSONObject state) {
        String raw=state==null?"unavailable":state.optString("state", "unknown");
        if (!raw.equals("playing")&&!raw.equals("paused")) return StateLabels.display(raw);
        String title=HaCommands.attrs(state).optString("media_title");
        return title.isEmpty()?StateLabels.display(raw):title;
    }

    /** Repeat cycles off → all → one → off with a single button. */
    static String nextRepeat(String repeat) {
        return "all".equals(repeat)?"one":"one".equals(repeat)?"off":"all";
    }

    /** Button label: the current mode and what a tap does. */
    static String repeatLabel(String repeat) {
        return "all".equals(repeat)?"Alle wiederholen · tippen für Titel":"one".equals(repeat)?"Titel wiederholen · tippen für aus"
                :"Wiederholen aus · tippen für alle";
    }
}
