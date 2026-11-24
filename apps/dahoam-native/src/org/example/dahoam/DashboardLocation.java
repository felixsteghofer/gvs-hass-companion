package org.example.dahoam;
import java.util.Arrays;
import org.json.*;

/** Last dashboard destination, independent of exported configuration and credentials. */
final class DashboardLocation {
    static JSONObject capture(String page, String room, String filter, String topic, String domain, String device) throws JSONException {
        if (!Arrays.asList("home", "favorites", "devices", "room", "home_topic", "calendar", "shopping").contains(page)) return null;
        return new JSONObject().put("page", page).put("room", room).put("filter", filter)
                .put("topic", topic).put("domain", domain).put("device", device);
    }

    static JSONObject restore(JSONObject saved, Config config) throws JSONException {
        String page=saved.optString("page", "home");
        JSONObject result=capture(page, saved.optString("room"), saved.optString("filter", "Alle"),
                saved.optString("topic"), saved.optString("domain"), saved.optString("device"));
        if (result==null || page.equals("room") && Config.find(config.rooms(), saved.optString("room"))==null
                || page.equals("home_topic") && !Arrays.asList("energy", "calendar", "weather", "active", "history",
                        "actions", "information", "unassigned").contains(saved.optString("topic"))) {
            return capture("home", "", "Alle", "", "", "");
        }
        return result;
    }
}
