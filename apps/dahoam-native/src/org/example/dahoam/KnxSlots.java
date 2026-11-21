package org.example.dahoam;
import org.json.JSONObject;

/** Reversible name-based UI filter. It does not establish ETS group-address assignment. */
final class KnxSlots {
    static String name(JSONObject metadata, JSONObject binding) {
        String local=binding.optString("name").trim();
        return local.isEmpty()?metadata.optString("title").trim():local;
    }

    static boolean visible(JSONObject metadata, JSONObject binding, boolean mapped, boolean showUnnamed) {
        return showUnnamed||mapped||!name(metadata, binding).isEmpty();
    }
}
