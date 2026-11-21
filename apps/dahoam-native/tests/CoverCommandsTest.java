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
