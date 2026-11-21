package org.example.dahoam;
import org.json.*;
import java.time.*;
import java.util.*;

final class ClockTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static Map<String, String> sample(String time) {
        Map<String, String> values=new HashMap<>();
        values.put("uid", "0.1");
        values.put("ofun", "0");
        values.put("a01", time);
        return values;
    }

    static void run() throws Exception {
        check(ClockModel.parse("2026110706123456").equals(LocalDateTime.of(2026, 11, 7, 12, 34, 56)),
                "Module date, weekday and time decoded");
        for (String invalid:new String[]{"", "2026023001123456", "2026110707123456", "2026110706240000", "2026110706123460",
                "2026110716123456", "20261107061234", "garbage"}) check(ClockModel.parse(invalid)==null,
                "Malformed/impossible or inconsistent clock rejected: "+invalid);
        check(ClockModel.parse("2024022904123456")!=null, "Leap day accepted");
        ClockModel clock=new ClockModel();
        check(clock.receive(sample("2026123104235959"), 1000), "System feedback accepted");
        check(clock.time(0, 3000, true, true).equals(LocalDateTime.of(2027, 1, 1, 0, 0, 1)),
                "Clock advances across year rollover using elapsed time");
        check(clock.fresh(30999, true)&&!clock.fresh(31000, true)&&!clock.fresh(999, true)&&!clock.fresh(3000, false),
                "Stale, elapsed-reset and disconnected samples never count as live");
        LocalDateTime fallback=LocalDateTime.ofInstant(Instant.ofEpochMilli(1234567890000L), ZoneId.systemDefault());
        check(clock.time(1234567890000L, 3000, true, false).equals(fallback), "Explicit panel source ignores KNX");
        check(clock.time(1234567890000L, 31000, true, true).equals(fallback), "Stale KNX uses current panel clock");
        Map<String, String> device=sample("2026110706123456");
        device.put("uid", "2.1");
        check(!clock.receive(device, 2000), "Device a01 is never interpreted as system time");
        check(clock.receive(sample("bad"), 4000)&&!clock.fresh(4000, true), "Invalid new time invalidates previous sample");
        clock.receive(sample("2026110706123456"), 5000);
        clock.clear();
        check(!clock.fresh(5000, true), "Disconnect/reinitialization discards clock");
        Config config=Config.empty();
        check(PanelCards.enabled(config)&&PanelCards.home(config), "Built-in clock available on Home without setup");
        JSONObject prefs=new JSONObject()
                .put("clock", new JSONObject().put("enabled", true).put("home", true).put("seconds", true).put("source", "auto"));
        PresentationPatch patch=PresentationPatch.preferences("panel_cards", prefs);
        patch.apply(config);
        Config.validate(config.data);
        check(PanelCards.home(config)&&!PanelCards.favorite(config), "Local card prefs are validated and detached");
        prefs.getJSONObject("clock").put("home", false);
        check(PanelCards.home(config), "Queued patch detached from dialog edits");
        config.haEntities().put("sensor.test", new JSONObject().put("source", "ha"));
        EntitySync.merge(config, new JSONArray(), new JSONArray(), new HashMap<>());
        check(PanelCards.home(new Config(config.data)), "Local cards survive HA registry replacement and configuration roundtrip");
        config.rooms().put(new JSONObject().put("id", "room").put("name", "Room").put("floor", ""));
        PanelCards.clock(config).put("home", false).put("room", "room");
        config.removeRoom("room");
        check(PanelCards.home(config)&&PanelCards.clock(config).optString("room").isEmpty(),
                "Deleting the only clock room returns it to Home");
        Config.validate(config.data);
        check(PanelLayout.card(PanelCards.card()).equals(PanelLayout.card(PanelCards.card())), "Stable native card ordering identity");
        String key=PanelLayout.card(PanelCards.card());
        PanelLayout layout=new PanelLayout(null);
        JSONObject hidden=layout.visibility(key, false);
        check(!new PanelLayout(hidden).shown(key), "Built-in clock uses standard card visibility");
        Config hiddenConfig=new Config(config.data);
        hiddenConfig.presentation("panel_layout", hidden);
        Config reload=new Config(hiddenConfig.data);
        check(!new PanelLayout(reload.data.getJSONObject("panel_layout")).shown(key), "Hidden clock survives configuration reload");
        check(new PanelLayout(new PanelLayout(hidden).visibility(key, true)).shown(key),
                "Clock can be revealed again with its unchanged stable identity");
        PanelCards.validate(new JSONObject().put("clock", new JSONObject().put("enabled", true)));
    }
}
