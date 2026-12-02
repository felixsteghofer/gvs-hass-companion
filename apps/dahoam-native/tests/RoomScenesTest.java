package org.example.dahoam;
import org.json.*;
import java.util.*;

final class RoomScenesTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        PanelLayout layout=new PanelLayout(null);
        check(layout.sceneMode("r1").equals(RoomScenes.BAR), "Rooms default to the scene bar");
        JSONObject prefs=layout.sceneMode("r1", RoomScenes.TILES);
        PanelLayout.validate(prefs);
        layout=new PanelLayout(prefs);
        check(layout.sceneMode("r1").equals(RoomScenes.TILES)&&layout.sceneMode("r2").equals(RoomScenes.BAR), "Scene layout is per room");
        prefs=layout.sceneMode("r1", RoomScenes.BAR);
        check(!prefs.has("scenes"), "Choosing the bar again stores nothing");
        try {
            layout.sceneMode("r1", "grid");
            check(false, "Unknown scene layout rejected");
        } catch (JSONException expected) {}
        try {
            PanelLayout.validate(new JSONObject().put("scenes", new JSONObject().put("r1", "grid")));
            check(false, "Unknown stored scene layout rejected");
        } catch (JSONException expected) {}

        String a=PanelLayout.entity("scene.a"), b=PanelLayout.entity("scene.b"), c=PanelLayout.knx("1.44"), light=PanelLayout.entity("light.x");
        List<String> scenes=Arrays.asList(a, b, c);
        layout=new PanelLayout(new PanelLayout(null).move("r1", c, a, false, Arrays.asList(a, light, b, c)));
        check(RoomScenes.order(layout, "r1", scenes).equals(Arrays.asList(c, a, b)), "Scenes start from the room's saved order");
        layout=new PanelLayout(layout.move(RoomScenes.scope("r1"), b, c, false, RoomScenes.order(layout, "r1", scenes)));
        check(RoomScenes.order(layout, "r1", scenes).equals(Arrays.asList(b, c, a)), "Scenes keep their own order");
        check(layout.order("r1", Arrays.asList(a, light, b, c)).equals(Arrays.asList(c, a, light, b)), "Device order is untouched");

        long now=RoomScenes.time("2026-12-02T20:00:00+00:00");
        Map<String, JSONObject> states=new HashMap<>();
        states.put("scene.a", new JSONObject().put("state", "2026-12-02T18:00:00.123456+00:00"));
        states.put("scene.b", new JSONObject().put("state", "2026-12-02T19:10:00+02:00"));
        states.put("scene.c", new JSONObject().put("state", "unknown"));
        states.put("scene.old", new JSONObject().put("state", "2026-12-01T06:00:00+00:00"));
        check(RoomScenes.lastRun(Arrays.asList("scene.a", "scene.b", "scene.c"), states, now).equals("scene.a"),
                "Latest run wins, time zones respected");
        check(RoomScenes.lastRun(Arrays.asList("scene.c", "scene.old", "scene.missing"), states, now).isEmpty(),
                "Never run or older than 12 hours is not highlighted");
    }
}
