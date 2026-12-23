package org.example.dahoam;
import org.json.*;
import java.util.*;
public final class ModelTest {
    static void check(boolean v, String m) {
        if (!v) throw new AssertionError(m);
    }

    public static void main(String[] args) throws Exception {
        check(Protocol.frame(1, "octrl", "uid=0.1,ofun=0,c02=0").equals("#1;octrl;uid=0.1,ofun=0,c02=0;46*"), "CRC vector");
        KnxProximityTest.run();
        DashboardLocationTest.run();
        Config c=Config.empty();
        JSONArray floors=new JSONArray().put(new JSONObject().put("floor_id", "ground").put("name", "Ground"));
        JSONArray rooms=new JSONArray().put(new JSONObject().put("area_id", "living").put("name", "Living").put("floor_id", "ground"));
        c.mergeHa(floors, rooms);
        check(c.rooms().length()==1, "Room import");
        c.bindings().put("1.1", new JSONObject().put("room", "ha:living").put("favorite", true));
        JSONObject r=c.rooms().getJSONObject(0);
        r.put("name", "Local name").put("name_override", true);
        c.mergeHa(floors, rooms);
        check(c.rooms().length()==1&&c.rooms().getJSONObject(0).getString("name").equals("Local name"),
                "Idempotent import preserves override");
        check(c.binding("1.1").optBoolean("favorite"), "Import preserves binding");
        rooms.getJSONObject(0).put("icon", "mdi:sofa");
        c.mergeHa(floors, rooms);
        check(r.optString("icon").equals("mdi:sofa"), "HA room icon import");
        r.put("icon", "bed").put("icon_override", true);
        rooms.getJSONObject(0).put("icon", "mdi:kitchen");
        c.mergeHa(floors, rooms);
        check(r.optString("icon").equals("bed"), "Local room icon survives sync");
        c.removeFloor("ha:ground");
        check(c.rooms().getJSONObject(0).getString("floor").isEmpty(), "Floor deletion reparents rooms");
        c.removeRoom("ha:living");
        check(c.binding("1.1").optString("room").isEmpty(), "Room deletion clears binding");
        Config.validate(c.data);
        JSONObject light=new JSONObject().put("ofun", "4");
        check(Capabilities.allowed(light, "c01", "1", 0), "Power supported");
        check(!Capabilities.allowed(light, "c03", "101", 0), "Brightness guard");
        check(!Capabilities.allowed(light, "c03", "NaN", 0), "Finite guard");
        check(!Capabilities.allowed(light, "reset", "1", 0), "No raw commands");
        JSONObject cover=new JSONObject().put("ofun", "14");
        check(Capabilities.allowed(cover, "c03", "50", 0), "Cover position");
        check(!Capabilities.allowed(cover, "c04", "-1", 0), "Tilt clamp");
        JSONObject thermostat=new JSONObject().put("ofun", "19").put("ocfg", "16384");
        check(Capabilities.allowed(thermostat, "c03", "20.5", 0), "Thermostat setpoint");
        check(!Capabilities.allowed(thermostat, "c03", "20.5", 2), "Thermostat protection");
        check(!Capabilities.allowed(thermostat, "c03", "100", 0), "Temperature sentinel rejected");
        boolean rejected=false;
        try {
            Config invalid=Config.empty();
            invalid.bindings().put("1.2", new JSONObject().put("entity_id", "light.example"));
            Config.validate(invalid.data);
        } catch (JSONException good) {
            rejected=true;
        }
        check(rejected, "HA entity controls rejected");
        JSONObject unnamed=new JSONObject().put("title", " ").put("ofun", "2").put("ocfg", "0"), named=new JSONObject()
                .put("title", "Named").put("ocfg", "0"), binding=new JSONObject();
        check(!KnxSlots.visible(unnamed, binding, false, false), "Unnamed slot hidden by default");
        check(KnxSlots.visible(unnamed, binding, false, true), "Unnamed toggle reveals slot");
        check(KnxSlots.visible(named, binding, false, false), "Zero ocfg does not hide a named device");
        check(KnxSlots.visible(unnamed, binding, true, false), "Explicit HA mapping remains visible");
        binding.put("name", "Local alias");
        check(KnxSlots.visible(unnamed, binding, false, false), "Local alias remains visible");
        DisplayPrefs saver=new DisplayPrefs(new JSONObject().put("screensaver", true));
        ModelTest.check(!saver.expired(29999,0)&&saver.expired(30000,0)&&new DisplayPrefs(saver.json()).screensaver,
                "Opt-in saver defaults to 30 seconds and round trips");
        DisplayPrefs defaults=new DisplayPrefs(null);
        check(defaults.timeoutSeconds==0&&defaults.approach, "Display blanking defaults to opt-in");
        DisplayPrefs quick=new DisplayPrefs(new JSONObject().put("timeout_seconds", 15).put("sensitivity", "high"));
        check(!quick.expired(14999, 0)&&quick.expired(15000, 0), "Idle timeout boundary");
        check(!defaults.expired(999999, 0), "Disabled idle timeout");
        check(quick.nearDelayMs()<defaults.nearDelayMs()&&new DisplayPrefs(new JSONObject().put("sensitivity", "low"))
                .nearDelayMs()>defaults.nearDelayMs(), "Sensitivity confirmation ordering");
        DisplayPrefs.validate(quick.json());
        boolean invalidDisplay=false;
        try {
            DisplayPrefs.validate(new JSONObject().put("timeout_seconds", -1));
        } catch (JSONException expected) {
            invalidDisplay=true;
        }
        check(invalidDisplay, "Invalid display timeout rejected");
        PressRepeatTest.run();
        RoomLightingTest.run();
        CardButtonsTest.run();
        RoomLightingLocalTest.run();
        PanelSettingsTest.run();
        KnxTypesTest.run();
        HaLightingTest.run();
        LightingTest.run();
        SipPrefsTest.run();
        AudioCommandTest.run();
        BellTest.run();
        BellAssetTest.run();
        AccessCallTest.run();
        OrderTest.run();
        PanelLayoutTest.run();
        RoomScenesTest.run();
        PresentationPatchTest.run();
        DeviceSearchIndexTest.run();
        PickerSearchTest.run();
        JsonStreamTest.run();
        JsonTreeTest.run();
        RotaryTest.run();
        RelativeDimmingTest.run();
        CoverCommandsTest.run();
        ButtonTest.run();
        HomeTest.run();
        CardUxTest.run();
        ClockTest.run();
        KnxTimeZoneTest.run();
        HaClockZoneTest.run();
        TimeZoneTest.run();
        HomeStatsTest.run();
        MediaTest.run();
        BacklightLeaseTest.run();
        HardwareLeaseTest.run();
        HardwarePolicyTest.run();
        EntityTest.run();
        CompanionProfileTest.run();
        CompanionExceptionsTest.run();
        KnxControlMigrationTest.run();
        HaModelImportTest.run();
        ChartTest.run();
        MowerTest.run();
        CalendarTest.run();
        AmbientWeatherTest.run();
        AmbientHolidayTest.run();
        ShoppingTest.run();
        EventDraftTest.run();
        KnxClimateTest.run();
        SensorHistoryTest.run();
        System.out.println("Passed location merge/deletion, binding preservation, KNX bounds/protection, entity routing, registry inheritance, HA action and dashboard and CRC checks.");
    }
}
