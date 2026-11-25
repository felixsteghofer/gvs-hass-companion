package org.example.dahoam;
import org.json.JSONObject;
import java.util.*;

/** Reversible name-based UI filter. It does not establish ETS group-address assignment. */
final class KnxSlots {
    static String name(JSONObject metadata, JSONObject binding) {
        String local=binding.optString("name").trim();
        return local.isEmpty()?metadata.optString("title").trim():local;
    }

    static boolean visible(JSONObject metadata, JSONObject binding, boolean mapped, boolean showUnnamed) {
        return showUnnamed||mapped||!name(metadata, binding).isEmpty();
    }

    private static String key(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
    }

    /** Names already on the panel: eligible HA entities (KNX-mapped ones included) and placed, named local objects. */
    static Set<String> shownNames(Config config) {
        Set<String> names=new HashSet<>();
        Iterator<String> ids=config.haEntities().keys();
        while (ids.hasNext()) {
            JSONObject model=config.haEntities().optJSONObject(ids.next());
            if (HomeLayout.eligible(model)&&!model.optString("name").trim().isEmpty()) names.add(key(model.optString("name")));
        }
        JSONObject bindings=config.data.optJSONObject("bindings");
        if (bindings!=null) for (Iterator<String> uids=bindings.keys();uids.hasNext();) {
            JSONObject binding=bindings.optJSONObject(uids.next());
            if (binding!=null&&!binding.optString("room").isEmpty()&&!binding.optString("name").trim().isEmpty()) names.add(key(binding.optString("name")));
        }
        return names;
    }

    /**
     * A module object nobody has mapped, placed or named locally that repeats the name of a device the panel already
     * shows is a second channel of that device (switch and dimmer object, KNX and HA copy). Presentation only: giving
     * it a room or a local name in the settings shows it again; commands and mappings are unaffected.
     */
    static boolean shadowed(JSONObject display, JSONObject binding, boolean mapped, Set<String> shown) {
        String title=display.optString("title");
        return !mapped&&binding.optString("room").isEmpty()&&binding.optString("name").trim().isEmpty()&&!title.trim().isEmpty()
                &&shown.contains(key(title));
    }
}
