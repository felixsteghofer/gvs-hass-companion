package org.example.dahoam;
import org.json.*;
import java.util.*;
/** Runtime retirement policy. Original imported specs remain in storage and audit provenance. */
final class CardPolicy {
    static boolean wrapper(String type) {
        return Arrays.asList("area", "heading", "grid", "horizontal-stack", "vertical-stack", "custom:mushroom-template-badge")
                .contains(type);
    }

    static boolean template(String type) {
        return Arrays.asList("custom:button-card", "custom:mushroom-template-card", "markdown").contains(type);
    }

    static boolean dynamic(String value) {
        return value.contains("[[[")||value.contains("{{")||value.contains("{%");
    }

    static String note(JSONObject spec) {
        StringBuilder text=new StringBuilder();
        if (spec!=null) for (String key:Arrays.asList("content", "primary", "secondary", "label")) {
            if (!(spec.opt(key) instanceof String)) continue;
            String value=spec.optString(key);
            if (!value.isEmpty()&&!dynamic(value)) {
                if (text.length()>0) text.append('\n');
                text.append(value);
            }
        }
        return text.length()>4096?text.substring(0, 4096):text.toString();
    }

    static boolean camera(JSONObject card) {
        String type=card.optString("native_type");
        return EntitySync.domain(card.optString("entity_id")).equals("camera")&&Arrays.asList("", "picture-entity", "picture-glance")
                .contains(type);
    }
}
