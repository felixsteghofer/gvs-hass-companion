package org.example.dahoam;
import org.json.*;
import java.util.*;
import static org.example.dahoam.ModelTest.check;
final class HomeStatsTest {
    static void run() throws Exception {
        Config config=Config.empty();
        Map<String, JSONObject> states=new HashMap<>();
        config.haEntities().put("light.visible", new JSONObject().put("room", "room"))
                .put("light.hidden", new JSONObject().put("room", "room")).put("cover.window", new JSONObject().put("room", "room"))
                .put("climate.heat", new JSONObject().put("room", "room"));
        config.data.put("panel_layout", new JSONObject().put("hidden", new JSONArray().put("ha:light.hidden")));
        states.put("light.visible", new JSONObject().put("state", "on"));
        states.put("light.hidden", new JSONObject().put("state", "on"));
        states.put("climate.heat", new JSONObject().put("attributes", new JSONObject().put("current_temperature", 21.5)));
        HomeStats result=HomeStats.build(config, states, null);
        check(result.on==1&&result.covers==1&&result.climate==1&&result.rooms.get("room")==3,
                "Stats honor locally hidden entities and domains");
        check(result.status.get("room").equals("21,5 °C"), "Room temperature in German format");
        check(result.lightsOn.get("room")==1&&!result.lightsOn.containsKey("other"), "Lights on are counted per room");
        JSONObject cards=FavoriteBadges.withBadges(new JSONObject().put("clock", new JSONObject().put("favorite", true)),
                new JSONArray().put(FavoriteBadges.item("ha:sensor.bins", " Müll ")).put(FavoriteBadges.item("knx:1.7", "")));
        check(cards.getJSONObject("clock").getBoolean("favorite")&&cards.getJSONArray("badges").length()==2
                &&cards.getJSONArray("badges").getJSONObject(0).getString("name").equals("Müll")
                &&!cards.getJSONArray("badges").getJSONObject(1).has("name"), "Badges are stored beside the clock, blank aliases left out");
        Config local=Config.empty();
        local.data.put("panel_cards", cards);
        Config.validate(local.data);
        check(FavoriteBadges.list(local).length()==2&&FavoriteBadges.contains(FavoriteBadges.list(local), "knx:1.7"),
                "Panel-owned badges, HA and local KNX");
        check(!FavoriteBadges.withBadges(cards, new JSONArray()).has("badges"), "Removing all badges drops the key");
        for (String bad:new String[]{"[{target:'sensor.x'}]", "[{target:'knx:abc'}]", "[{target:'ha:a.b'},{target:'ha:a.b'}]",
                "[{target:'ha:a.b',icon:'x'}]", "[{target:'ha:a.b',name:'"+new String(new char[41]).replace('\0', 'x')+"'}]"}) {
            try {
                FavoriteBadges.validate(new JSONArray(bad));
                check(false, "Invalid badges rejected: "+bad);
            } catch (JSONException expected) {
                // rejected
            }
        }
        JSONArray many=new JSONArray();
        for (int i=0;i<=FavoriteBadges.MAX;i++) many.put(FavoriteBadges.item("knx:1."+i, ""));
        try {
            FavoriteBadges.validate(many);
            check(false, "At most "+FavoriteBadges.MAX+" badges");
        } catch (JSONException expected) {
            // rejected
        }
        JSONObject bins=new JSONObject().put("state", "5").put("attributes", new JSONObject().put("summary", "Restmüll ")
                .put("label", "In 5 Tagen").put("start_time", "2026-11-30 00:00:00"));
        check(String.join("|", SensorPresentation.event(bins)).equals("Restmüll|In 5 Tagen")
                &&SensorPresentation.eventDay(bins).equals("Montag, 30. November"), "Event sensors show their text and day");
        check(SensorPresentation.event(new JSONObject().put("attributes", new JSONObject().put("summary", "x")))==null
                &&SensorPresentation.eventDay(new JSONObject()).isEmpty(), "Other sensors are not events");
        check(SensorPresentation.badge("scene.wz_an", "Licht an", new JSONObject().put("state", "2026-11-25T16:38:44.08+00:00"))
                .equals("Licht an"), "Scene badges show the name, not the last run time");
        check(SensorPresentation.badge("sensor.bins", "Nächste Mülltonne", bins).equals("Restmüll · In 5 Tagen"), "Event badge text");
        check(SensorPresentation.badge("sensor.t", "Bad", new JSONObject().put("state", "21.5").put("attributes",
                new JSONObject().put("unit_of_measurement", "°C"))).equals("Bad · 21,5 °C"), "Value badge text");
        badgeOptions();
        roomActivity();
        knxDuplicates();
        names();
    }

    static void badgeOptions() throws Exception {
        JSONObject badge=FavoriteBadges.with(FavoriteBadges.with(FavoriteBadges.with(FavoriteBadges.item("ha:light.flur", "Flur"),
                "tap", "toggle"), "icon", "lamp"), "show", "active");
        FavoriteBadges.validate(new JSONArray().put(badge));
        check(badge.getString("tap").equals("toggle")&&badge.getString("icon").equals("lamp")&&badge.getString("show").equals("active"),
                "Badges keep tap, icon and visibility");
        check(!FavoriteBadges.with(badge, "tap", "").has("tap"), "The automatic tap is stored by leaving the key out");
        for (String bad:new String[]{"[{target:'ha:a.b',tap:'light.turn_on'}]", "[{target:'ha:a.b',tap:'brightness_up'}]",
                "[{target:'ha:a.b',show:'never'}]", "[{target:'ha:a.b',color:'red'}]"}) {
            try {
                FavoriteBadges.validate(new JSONArray(bad));
                check(false, "Invalid badge options rejected: "+bad);
            } catch (JSONException expected) {
                // rejected
            }
        }
        check(FavoriteBadges.ICONS.length==FavoriteBadges.ICON_NAMES.length, "Every badge icon has a label");
        check(Boolean.TRUE.equals(FavoriteBadges.haActive("light.a", new JSONObject().put("state", "on")))
                &&Boolean.FALSE.equals(FavoriteBadges.haActive("light.a", new JSONObject().put("state", "off")))
                &&Boolean.TRUE.equals(FavoriteBadges.haActive("cover.a", new JSONObject().put("state", "open")))
                &&Boolean.TRUE.equals(FavoriteBadges.haActive("media_player.a", new JSONObject().put("state", "playing")))
                &&FavoriteBadges.haActive("sensor.t", new JSONObject().put("state", "21"))==null
                &&FavoriteBadges.haActive("scene.a", new JSONObject())==null, "Active state by domain; sensors and scenes have none");
        Map<String, String> knxOn=new HashMap<>();
        knxOn.put("a01", "1");
        check(Boolean.TRUE.equals(FavoriteBadges.knxActive("1", knxOn))&&FavoriteBadges.knxActive("44", knxOn)==null
                &&FavoriteBadges.knxActive("1", new HashMap<>())==null, "KNX lights are active while on");
        check(!FavoriteBadges.visible(badge, false)&&FavoriteBadges.visible(badge, true)&&FavoriteBadges.visible(badge, null)
                &&FavoriteBadges.visible(FavoriteBadges.item("ha:light.a", ""), false), "Only-while-active hides off badges only");
        JSONObject cards=FavoriteBadges.withBadges(new JSONObject().put("badges", new JSONArray().put(FavoriteBadges.item("ha:a.fav", ""))),
                FavoriteBadges.HOME, new JSONArray().put(FavoriteBadges.item("ha:a.home", "")));
        cards=FavoriteBadges.withBadges(cards, FavoriteBadges.room("local:k1"), new JSONArray().put(badge));
        Config pages=Config.empty();
        pages.data.put("panel_cards", cards);
        Config.validate(pages.data);
        check(FavoriteBadges.list(pages).getJSONObject(0).getString("target").equals("ha:a.fav")
                &&FavoriteBadges.list(pages, FavoriteBadges.HOME).getJSONObject(0).getString("target").equals("ha:a.home")
                &&FavoriteBadges.list(pages, "room:local:k1").getJSONObject(0).getString("tap").equals("toggle")
                &&FavoriteBadges.list(pages, "room:other").length()==0, "Favoriten, Zuhause and each room keep their own badges");
        JSONObject noHome=FavoriteBadges.withBadges(cards, FavoriteBadges.HOME, new JSONArray());
        check(!noHome.getJSONObject("page_badges").has("home")&&noHome.has("badges"), "Clearing a page drops only that page");
        check(!FavoriteBadges.withBadges(FavoriteBadges.withoutRoom(noHome, "local:k1"), FavoriteBadges.FAVORITES, new JSONArray())
                .has("page_badges"), "An empty page map is removed");
        pages.data.put("rooms", new JSONArray().put(new JSONObject().put("id", "local:k1").put("name", "Küche")));
        pages.removeRoom("local:k1");
        check(FavoriteBadges.list(pages, "room:local:k1").length()==0&&FavoriteBadges.list(pages, FavoriteBadges.HOME).length()==1,
                "Removing a room removes its badges only");
        for (String bad:new String[]{"{page_badges:[]}", "{page_badges:{favorites:[]}}", "{page_badges:{'room:':[]}}",
                "{page_badges:{home:{}}}", "{page_badges:{home:[{target:'x'}]}}"}) {
            try {
                PanelCards.validate(new JSONObject(bad));
                check(false, "Invalid page badges rejected: "+bad);
            } catch (JSONException expected) {
                // rejected
            }
        }
        List<JSONObject> order=new ArrayList<>();
        for (String t:new String[]{"ha:a.a", "ha:a.b", "ha:a.c"}) order.add(FavoriteBadges.item(t, ""));
        check(FavoriteBadges.move(order, "ha:a.a", "ha:a.c", true)&&order.get(2).getString("target").equals("ha:a.a")
                &&FavoriteBadges.move(order, "ha:a.a", "ha:a.b", false)&&order.get(0).getString("target").equals("ha:a.a")
                &&!FavoriteBadges.move(order, "ha:a.a", "ha:a.a", true)&&!FavoriteBadges.move(order, "ha:x.x", "ha:a.a", true),
                "Dragging a badge places it before or after the target");
    }

    static void roomActivity() throws Exception {
        Config config=Config.empty();
        Map<String, JSONObject> states=new HashMap<>();
        config.haEntities().put("cover.a", new JSONObject().put("room", "r")).put("cover.b", new JSONObject().put("room", "r"))
                .put("cover.c", new JSONObject().put("room", "r")).put("binary_sensor.window", new JSONObject().put("room", "r"))
                .put("binary_sensor.motion", new JSONObject().put("room", "r")).put("climate.a", new JSONObject().put("room", "r"))
                .put("climate.b", new JSONObject().put("room", "s"));
        states.put("cover.a", new JSONObject().put("state", "open").put("attributes", new JSONObject().put("current_position", 40)));
        states.put("cover.b", new JSONObject().put("state", "closed").put("attributes", new JSONObject().put("current_position", 0)));
        states.put("cover.c", new JSONObject().put("state", "unavailable"));
        states.put("binary_sensor.window", new JSONObject().put("state", "on").put("attributes", new JSONObject().put("device_class", "window")));
        states.put("binary_sensor.motion", new JSONObject().put("state", "on").put("attributes", new JSONObject().put("device_class", "motion")));
        states.put("climate.a", new JSONObject().put("state", "heat").put("attributes", new JSONObject().put("current_temperature", 21)
                .put("hvac_action", "heating")));
        states.put("climate.b", new JSONObject().put("state", "heat").put("attributes", new JSONObject().put("current_temperature", 23)
                .put("hvac_action", "idle")));
        HomeStats result=HomeStats.build(config, states, null);
        check(result.covers==3&&result.coversKnown==2&&result.coversOpen==1, "Covers: unavailable ones are not counted as open or closed");
        check(result.openings.get("r")==1, "Only windows and doors count as open");
        check(result.temperatures==2&&Math.abs(result.averageTemperature()-22)<1e-9&&result.heating==1, "Average temperature and heating");
    }

    static void names() {
        check(EntityNames.inRoom("KNX Büro Felix Licht an", "Büro Felix").equals("Licht an"), "KNX prefix and room are dropped");
        check(EntityNames.inRoom("Cozy", "Wohnzimmer").equals("Cozy"), "Plain names stay");
        check(EntityNames.inRoom("Wohnzimmerlicht", "Wohnzimmer").equals("Wohnzimmerlicht"), "Only a whole room word is dropped");
        check(EntityNames.inRoom("KNX Wohnzimmer", "Wohnzimmer").equals("Wohnzimmer"), "Never an empty label");
        check(EntityNames.inRoom("Wohnzimmer: Kino", "Wohnzimmer").equals("Kino"), "Separators after the room are dropped");
    }

    static void knxDuplicates() throws Exception {
        Config config=Config.empty();
        config.haEntities().put("light.spots", new JSONObject().put("name", "Spots Essbereich").put("knx_uid", "1.14").put("source", "knx"))
                .put("cover.garage", new JSONObject().put("name", "Garagentor").put("source", "ha"))
                .put("light.hidden_in_ha", new JSONObject().put("name", "Flur").put("registry_hidden", true))
                .put("light.not_selected", new JSONObject().put("name", "Keller").put("hidden", true));
        config.data.put("bindings", new JSONObject().put("1.30", new JSONObject().put("room", "r").put("name", "Pool Licht")));
        Set<String> shown=KnxSlots.shownNames(config);
        JSONObject none=new JSONObject();
        check(KnxSlots.shadowed(new JSONObject().put("title", "Spots  essbereich "), none, false, shown),
                "Second module channel of a mapped light is hidden");
        check(KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), none, false, shown), "KNX copy of an HA cover is hidden");
        check(KnxSlots.shadowed(new JSONObject().put("title", "Pool Licht"), none, false, shown), "Copy of a placed local object is hidden");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), none, true, shown), "Mapped objects are never hidden");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), new JSONObject().put("room", "r"), false, shown),
                "A placed object stays visible");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Garagentor"), new JSONObject().put("name", "Tor"), false, shown),
                "A locally named object stays visible");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Flur"), none, false, shown)
                &&!KnxSlots.shadowed(new JSONObject().put("title", "Keller"), none, false, shown),
                "Names of entities the panel does not show hide nothing");
        check(!KnxSlots.shadowed(new JSONObject().put("title", "Wohn/Ess/Küche re"), none, false, shown)
                &&!KnxSlots.shadowed(new JSONObject().put("title", " "), none, false, shown), "Only exact names match");
    }
}
