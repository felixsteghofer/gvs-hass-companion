package org.example.dahoam;
import org.json.*;
final class DashboardLocationTest {
    static void run() throws Exception {
        Config c=Config.empty();
        c.mergeHa(new JSONArray(), new JSONArray().put(new JSONObject().put("area_id", "living").put("name", "Living")));
        for (String page:new String[]{"home", "favorites", "devices", "room", "home_topic", "calendar", "shopping"}) {
            JSONObject saved=DashboardLocation.capture(page, "ha:living", "Licht", "energy", "light", "device-id");
            JSONObject restored=DashboardLocation.restore(new JSONObject(saved.toString()), c);
            ModelTest.check(restored.toString().equals(saved.toString()), "Dashboard destination round trip: "+page);
        }
        ModelTest.check(DashboardLocation.capture("settings", "", "", "", "", "")==null, "Settings do not replace dashboard");
        ModelTest.check(DashboardLocation.capture("detail", "", "", "", "", "")==null, "Details do not replace dashboard");
        ModelTest.check(DashboardLocation.restore(new JSONObject(), c).optString("page").equals("home"), "First start defaults Home");
        for (String page:new String[]{"unknown", "room", "home_topic"}) {
            JSONObject stale=new JSONObject().put("page", page).put("room", "deleted").put("topic", "invalid");
            ModelTest.check(DashboardLocation.restore(stale, c).optString("page").equals("home"), "Invalid destination falls back Home");
        }
    }
}
