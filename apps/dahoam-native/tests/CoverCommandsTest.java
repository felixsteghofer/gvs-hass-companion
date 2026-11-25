package org.example.dahoam;
import org.json.*;
import java.util.*;
final class CoverCommandsTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() throws Exception {
        check(CoverCommands.opening(0)==100&&CoverCommands.opening(100)==0&&CoverCommands.opening(37)==63, "Closure/opening conversion");
        check(Double.isNaN(CoverCommands.opening(Double.NaN))&&Double.isNaN(CoverCommands.opening(101)), "No fabricated cover state");
        check(CoverCommands.status(100, "").equals("Offen")&&CoverCommands.status(0, "").equals("Geschlossen")
                &&CoverCommands.status(68.4, "").equals("68 % offen")&&CoverCommands.status(Double.NaN, "").equals("Position unbekannt")
                &&CoverCommands.status(40, "closing").equals("Schließt …")&&CoverCommands.status(Double.NaN, "opening").equals("Öffnet …"),
                "Cover status wording");
        check(CoverCommands.garage("Garagentor")&&CoverCommands.garage("Hoftor")&&CoverCommands.garage("Einfahrt")
                &&!CoverCommands.garage("Raffstore Bad")&&!CoverCommands.garage(null), "Garage recognised by name");
        check(ClimateModel.activity("heating")[0].equals("Heizt")&&ClimateModel.activity("cooling")[1].equals("blue")
                &&ClimateModel.activity("idle")[1].equals("muted")&&ClimateModel.activity("")==null&&ClimateModel.activity(null)==null,
                "Climate activity labels");
        check(StateLabels.display("building_protection").equals("Frostschutz")&&StateLabels.display("economy").equals("Sparen")
                &&StateLabels.display("standby").equals("Standby"), "Preset labels");
        check(EntityNames.readable("...", "Licht 1.12").equals("Licht 1.12")&&EntityNames.readable(" … ", "x").equals("x")
                &&EntityNames.readable("Spots Essbereich", "x").equals("Spots Essbereich"), "Placeholder names");
        check(EntityNames.sensorIcon("window").equals("door")&&EntityNames.sensorIcon("power").equals("energy")
                &&EntityNames.sensorIcon("wind_speed").equals("wind")&&EntityNames.sensorIcon("smoke").equals("shield")&&EntityNames.sensorIcon("pressure").isEmpty(), "Sensor icons by class");
        for (String f:Arrays.asList("12", "13", "14")) {
            check(CoverCommands.key(f, "open").equals("c03")&&CoverCommands.value(f, "open").equals("0"),
                    "Open uses direct position endpoint");
            check(CoverCommands.value(f, "close").equals("100"), "Close endpoint");
            check(CoverCommands.key(f, "stop").equals("c02")&&CoverCommands.value(f, "stop").equals("33"),
                    "Stop remains a separate command");
            JSONObject meta=new JSONObject().put("ofun", f);
            check(Capabilities.allowed(meta, "c03", "25", 0), "All position functions support c03");
            Map<String, String> state=new HashMap<>();
            state.put("a02", "37");
            state.put("a03", "25");
            List<RotaryModel.Control> controls=RotaryModel.knx(meta, state);
            RotaryModel.Control position=RotaryModel.select(controls, "position");
            check(position.value==63&&position.wire(position.adjusted(1, 1)).equals("32"),
                    "Rotary increasing opening decreases raw closure");
            if (f.equals("14")) {
                RotaryModel.Control tilt=RotaryModel.select(controls, "tilt");
                check(tilt.value==75&&tilt.wire(80).equals("20"), "Tilt follows HA opening scale");
            }
            ButtonActions.Command open=ButtonActions.knxCommand(meta, state, "open");
            check(open.key.equals("c03")&&open.value.equals("0"), "Hardware buttons use same endpoint adapter");
        }
        for (String f:Arrays.asList("10", "11")) {
            check(CoverCommands.value(f, "open").equals("18")&&CoverCommands.value(f, "close").equals("66"),
                    "Move is distinct from short step");
            check(Capabilities.allowed(new JSONObject().put("ofun", f), "c02", "18", 0), "Verified long-command encoding");
        }
    }
}
