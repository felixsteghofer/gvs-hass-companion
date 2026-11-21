package org.example.dahoam;
import org.json.*;

final class PresentationPatchTest {
    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    static void run() throws Exception {
        Config current=Config.empty();
        current.floors().put(new JSONObject().put("id", "f").put("name", "Floor"));
        for (String id:new String[]{"a", "b", "c"}) current.rooms().put(new JSONObject().put("id", id).put("name", id).put("floor", "f"));
        current.haEntities().put("light.test", new JSONObject().put("source", "knx").put("knx_uid", "1.1").put("room", "a"));
        current.bindings().put("1.1", new JSONObject().put("room", "a"));
        JSONObject rootSnapshot=current.data;
        current.presentation("panel_layout", new JSONObject());
        check(current.data!=rootSnapshot&&!rootSnapshot.has("panel_layout")
                &&current.haEntities()==rootSnapshot.getJSONObject("ha_entities"),
                "Presentation publishes a small root without mutating a writer snapshot or copying the registry");
        current.data.remove("panel_layout");
        PresentationPatch order=PresentationPatch.order(false, new JSONArray().put(current.rooms().getJSONObject(1))
                .put(current.rooms().getJSONObject(0)).put(current.rooms().getJSONObject(2)));
        // A later regular save changed definitions and added a room before the queued order is persisted.
        Config latest=new Config(current.data);
        latest.rooms().getJSONObject(0).put("name", "Renamed");
        latest.rooms().put(new JSONObject().put("id", "new").put("name", "New").put("floor", "f"));
        order.apply(latest);
        check(latest.rooms().getJSONObject(0).getString("id").equals("b")&&latest.rooms().getJSONObject(1).getString("name")
                .equals("Renamed")&&latest.rooms().getJSONObject(3).getString("id").equals("new"),
                "Merge preserves latest definitions and new locations");
        check(latest.haEntities().getJSONObject("light.test").getString("knx_uid").equals("1.1")&&latest.binding("1.1").getString("room")
                .equals("a"), "Order never replaces routing or device assignment");
        latest.removeRoom("c");
        order.apply(latest);
        check(Config.find(latest.rooms(), "c")==null, "Queued order cannot resurrect deleted room");
        JSONObject prefs=new JSONObject().put("rooms", new JSONObject().put("@favorites", new JSONArray().put("ha:light.test")));
        PresentationPatch layout=PresentationPatch.layout(prefs);
        prefs.getJSONObject("rooms").getJSONArray("@favorites").put("knx:1.2");
        layout.apply(latest);
        check(latest.data.getJSONObject("panel_layout").getJSONObject("rooms").getJSONArray("@favorites").length()==1,
                "Queued layout is detached from later edits");
        PresentationPatch newest=PresentationPatch.layout(prefs);
        newest.apply(latest);
        check(latest.data.getJSONObject("panel_layout").getJSONObject("rooms").getJSONArray("@favorites").length()==2,
                "Later layout wins without replacing unrelated config");
        Config.validate(latest.data);
        Config favorites=new Config(current.data);
        JSONObject favoriteRoot=favorites.data;
        JSONObject first=favorites.favorite(false, "light.test", true);
        PresentationPatch firstPatch=PresentationPatch.favorite(false, "light.test", true);
        favorites.favorite(true, "1.1", true);
        check(firstPatch.current(favorites)==first, "Another favorite does not supersede an unrelated queued favorite");
        check(favoriteRoot.getJSONObject("ha_entities").getJSONObject("light.test").optBoolean("favorite")==false,
                "Favorite leaves writer's previous registry leaf intact");
        Config disk=new Config(current.data);
        disk.haEntities().getJSONObject("light.test").put("name", "Latest name");
        firstPatch.apply(disk);
        check(disk.haEntities().getJSONObject("light.test").getBoolean("favorite")&&disk.haEntities().getJSONObject("light.test")
                .getString("name").equals("Latest name")&&disk.haEntities().getJSONObject("light.test").getString("knx_uid").equals("1.1"),
                "Favorite patch changes only favorite, retaining latest identity/name/route");
        favorites.favorite(false, "light.test", false);
        check(firstPatch.current(favorites)!=first, "A newer toggle of the same entity supersedes the earlier favorite");
        PresentationPatch.favorite(true, "1.2", true).apply(disk);
        check(disk.binding("1.2").getBoolean("favorite")&&!disk.binding("1.2").has("control_enabled"),
                "Local favorite does not recreate the retired permission");
        Config.validate(disk.data);
        JSONObject display=new DisplayPrefs(null).json();
        PresentationPatch displayPatch=PresentationPatch.preferences("display", display);
        String originalDisplay=display.toString();
        current.presentation("display", JsonTree.copy(display));
        JSONObject published=current.data;
        current.presentation("display", new JSONObject());
        check(published.getJSONObject("display").toString().equals(originalDisplay),
                "Preference update preserves the previous worker root");
        display.put("extra", true);
        displayPatch.apply(disk);
        check(!disk.data.getJSONObject("display").has("extra")&&disk.haEntities().getJSONObject("light.test").getString("knx_uid")
                .equals("1.1"), "Detached preference merge preserves routes and ignores later edits");
        PresentationPatch buttonPatch=PresentationPatch.preferences("buttons", new JSONObject());
        PresentationPatch rotaryPatch=PresentationPatch.preferences("rotary", new JSONObject());
        buttonPatch.apply(disk);
        rotaryPatch.apply(disk);
        Config.validate(disk.data);
        boolean rejected=false;
        try {
            PresentationPatch.preferences("ha_entities", new JSONObject());
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Only isolated preference sections can use preference replacement");
        check(current.data.optJSONObject("panel_layout")==null&&current.rooms().getJSONObject(0).getString("id").equals("a"),
                "Patch targets are independent");
    }
}
