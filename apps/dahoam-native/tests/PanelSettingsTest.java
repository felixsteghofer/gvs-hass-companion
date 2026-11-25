package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Mirrored panel settings: fixed keys, section validators, no change for equal values. */
final class PanelSettingsTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        Config config=Config.empty();
        JSONObject snapshot=PanelSettings.snapshot(config, false);
        check(snapshot.length()==PanelSettings.KEYS.size(), "Every mirrored key is reported");
        check(snapshot.getInt("display.timeout_seconds")==0&&snapshot.getBoolean("display.wake_on_approach")
                &&snapshot.getInt("lighting.brightness")==20&&!snapshot.getBoolean("appearance.dark_mode"), "Defaults match the section models");

        JSONObject desired=new JSONObject().put("display.timeout_seconds", 120.0).put("lighting.ambient", true)
                .put("appearance.dark_mode", true).put("rotary.reverse", false).put("unknown.key", 1).put("lighting.brightness", "high");
        PanelSettings.Change change=PanelSettings.apply(config, false, desired);
        check(change.sections.get("display").get("timeout_seconds") instanceof Integer
                &&change.sections.get("display").getInt("timeout_seconds")==120, "Numbers are stored as integers");
        check(change.sections.get("lighting").getBoolean("ambient")&&change.dark==Boolean.TRUE, "Valid values change their section and the theme");
        check(!change.sections.containsKey("rotary"), "Equal values produce no change");
        check(change.rejected.containsAll(Arrays.asList("unknown.key", "lighting.brightness")), "Unknown keys and wrong types are rejected");

        PanelSettings.Change invalid=PanelSettings.apply(config, false, new JSONObject().put("display.timeout_seconds", 5)
                .put("rotary.counts_per_step", 3).put("lighting.night_start", 24).put("display.sensitivity", "extreme"));
        check(invalid.sections.isEmpty()&&invalid.rejected.size()==4, "Section validators reject out-of-range values");

        config.data.put("display", new JSONObject().put("timeout_seconds", 60).put("sensitivity", "low"));
        PanelSettings.Change keep=PanelSettings.apply(config, false, new JSONObject().put("display.wake_on_approach", false));
        JSONObject display=keep.sections.get("display");
        check(display.getInt("timeout_seconds")==60&&display.getString("sensitivity").equals("low")&&!display.getBoolean("wake_on_approach"),
                "Other fields of a section are kept");
        check(PanelSettings.apply(config, true, new JSONObject().put("appearance.dark_mode", true)).empty(), "Same theme is no change");
        check(PanelSettings.apply(config, false, null).empty(), "Nothing requested, nothing changed");
        check(PanelSettings.snapshot(config, false, 140).getInt("appearance.ui_scale")==140
                &&PanelSettings.snapshot(config, false).getInt("appearance.ui_scale")==PanelSettings.DEFAULT_SCALE, "Scale is reported");
        PanelSettings.Change scale=PanelSettings.apply(config, false, 125, new JSONObject().put("appearance.ui_scale", 140.0));
        check(scale.scale==140&&scale.sections.isEmpty()&&!scale.empty(), "A listed scale is applied");
        check(PanelSettings.apply(config, false, 125, new JSONObject().put("appearance.ui_scale", 125)).empty(), "Same scale is no change");
        PanelSettings.Change odd=PanelSettings.apply(config, false, 125, new JSONObject().put("appearance.ui_scale", 130));
        check(odd.scale==null&&odd.rejected.contains("appearance.ui_scale"), "Unlisted scales are rejected");
    }
}
