package org.example.dahoam;
import org.json.*;
import java.util.*;

final class PanelLayoutTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        String a=PanelLayout.entity("light.a"), b=PanelLayout.entity("light.b"), c=PanelLayout.knx("1.7"),
                d=PanelLayout.entity("sensor.new");
        List<String> defaults=Arrays.asList(a, b, c);
        PanelLayout layout=new PanelLayout(null);
        check(layout.shown(a)&&layout.order("room", defaults).equals(defaults), "Existing rooms keep their default visibility/order");
        JSONObject prefs=layout.move("room", c, a, false, defaults);
        layout=new PanelLayout(prefs);
        check(layout.order("room", defaults).equals(Arrays.asList(c, a, b)), "Mixed HA/KNX device reorder");
        check(layout.order("other", defaults).equals(defaults), "Room order is independent");
        prefs=layout.visibility(a, false);
        layout=new PanelLayout(prefs);
        check(!layout.shown(a)&&layout.shown(b), "Visibility is entity-specific");
        check(layout.order("room", Arrays.asList(b, c)).equals(Arrays.asList(c, b)),
                "Hidden/unavailable entities are omitted without losing order");
        prefs=layout.move("room", b, c, false, Arrays.asList(b, c));
        layout=new PanelLayout(prefs);
        check(layout.order("room", defaults).equals(Arrays.asList(b, c, a)), "Hidden identity retained during visible reorder");
        prefs=layout.visibility(a, true);
        layout=new PanelLayout(prefs);
        check(layout.shown(a)&&layout.order("room", Arrays.asList(a, b, c, d)).equals(Arrays.asList(b, c, a, d)),
                "Unhide restores saved position; new entities append");
        Config config=Config.empty();
        config.data.put("panel_layout", prefs);
        config.haEntities().put("light.a", new JSONObject().put("source", "ha").put("favorite", true));
        config=new Config(config.data);
        config.mergeHa(new JSONArray(), new JSONArray());
        EntitySync.merge(config, new JSONArray("[{entity_id:'light.a',name:'Renamed',platform:'knx'}]"), new JSONArray(), new HashMap<>());
        EntitySync.mapKnx(config, "light.a", "1.7");
        layout=new PanelLayout(config.data.optJSONObject("panel_layout"));
        check(layout.order("room", defaults).equals(Arrays.asList(b, c, a))&&layout.shown(a),
                "Presentation survives save/reload, registry sync, rename and transport changes");
        check(config.haEntities().getJSONObject("light.a").optBoolean("favorite"), "Local favorite survives registry sync");
        check(layout.move("room", a, a, true, defaults)==null&&layout.move("room", "ha:light.missing", a, true, defaults)==null,
                "Invalid moves do not write preferences");
        JSONObject favorites=layout.move(PanelLayout.FAVORITES, a, b, false, defaults);
        PanelLayout favoriteLayout=new PanelLayout(favorites);
        check(favoriteLayout.order(PanelLayout.FAVORITES, defaults).equals(Arrays.asList(a, b, c)),
                "Favorite order supports mixed HA/KNX independently of room order");
        check(favoriteLayout.order("room", defaults).equals(Arrays.asList(b, c, a)), "Moving favorites leaves room order intact");
        favorites=favoriteLayout.move(PanelLayout.FAVORITES, c, a, false, Arrays.asList(a, c));
        favoriteLayout=new PanelLayout(new JSONObject(favorites.toString()));
        check(favoriteLayout.order(PanelLayout.FAVORITES, defaults).equals(Arrays.asList(c, a, b)),
                "Filtered favorite moves retain other categories and survive reload");
        String supplemental=PanelLayout.card(new JSONObject().put("native_type", "markdown")
                .put("card_config", new JSONObject().put("content", "Room note")));
        PanelLayout.validate(new JSONObject().put("rooms", new JSONObject().put("room", new JSONArray().put(supplemental))));
        check(supplemental.equals(PanelLayout.card(new JSONObject().put("native_type", "markdown")
                .put("card_config", new JSONObject().put("content", "Room note")))), "Supplemental cards have stable non-entity keys");
        String roomKey=PanelLayout.location(false, "ha:office"), floorKey=PanelLayout.location(true, "ha:upper");
        JSONObject locationPrefs=new PanelLayout(favorites).visibility(roomKey, false);
        locationPrefs=new PanelLayout(locationPrefs).visibility(floorKey, false);
        PanelLayout.validate(locationPrefs);
        PanelLayout locations=new PanelLayout(new JSONObject(locationPrefs.toString()));
        check(!locations.shown(roomKey)&&!locations.shown(floorKey)&&locations.shown(a),
                "Room/floor visibility persists independently of entities");
        check(locations.order(PanelLayout.FAVORITES, defaults).equals(Arrays.asList(c, a, b)),
                "Location visibility leaves favorite order intact");
        check(CardHold.editAfter(500)==1800&&CardHold.editAfter(2000)==3200,
                "Very long hold leaves a drag interval even with accessibility long-press settings");
        check(!CardHold.drag(8, 0, 8)&&CardHold.drag(9, 0, 8), "Hold jitter does not start a drag until movement passes slop");
        boolean rejected=false;
        try {
            PanelLayout.validate(new JSONObject("{rooms:{room:['ha:light.a','ha:light.a']}}"));
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Duplicate order keys rejected");
        rejected=false;
        try {
            PanelLayout.validate(new JSONObject("{hidden:['invalid']}"));
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Malformed presentation identities rejected");
    }
}
