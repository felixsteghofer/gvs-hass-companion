package org.example.dahoam;
import org.json.*;
import java.util.*;

final class ButtonTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    static Protocol.Frame frame(int i, String value) {
        return Protocol.parse(Protocol.frame(1, "octrl", "uid=1."+i+",ofun=1,a01="+value));
    }

    static int count(List<ButtonPress.Event> list, int kind) {
        int result=0;
        for (ButtonPress.Event event:list) if (event.kind==kind) result++;
        return result;
    }

    static void run() throws Exception {
        ButtonPress model=new ButtonPress();
        for (int i=1;i<=4;i++) {
            model.clear();
            check(count(model.accept(frame(i, "1"), 0), ButtonPress.DOWN)==1, "All four press paths");
            check(model.accept(frame(i, "1"), 100).isEmpty(), "Repeated down ignored");
            List<ButtonPress.Event> release=model.accept(frame(i, "2"), 200);
            check(count(release, ButtonPress.SHORT)==1&&count(release, ButtonPress.LONG)==0, "One short action");
            check(model.accept(frame(i, "2"), 250).isEmpty(), "Repeated release ignored");
        }
        model.clear();
        model.accept(frame(1, "1"), 0);
        check(model.advance(499).isEmpty(), "Long threshold not premature");
        check(count(model.advance(500), ButtonPress.LONG)==1, "App timer fires long once");
        check(model.accept(frame(1, "3"), 700).isEmpty(), "MCU long notification not duplicated");
        check(count(model.accept(frame(1, "4"), 800), ButtonPress.SHORT)==0, "Long release never fires short");
        check(model.advance(1000).isEmpty(), "Released timer remains quiet");
        model.clear();
        model.accept(frame(2, "1"), 0);
        check(count(model.accept(frame(2, "4"), 600), ButtonPress.LONG)==1, "Delayed timer catches long before release");
        model.accept(frame(3, "1"), 700);
        model.clear();
        check(model.accept(frame(3, "2"), 750).isEmpty(), "Navigation/pause cancellation discards held press");
        model.accept(frame(1, "1"), 0);
        model.accept(frame(2, "1"), 100);
        check(count(model.advance(500), ButtonPress.LONG)==1&&count(model.advance(600), ButtonPress.LONG)==1,
                "Simultaneous independent buttons");
        model.clear();
        check(model.accept(frame(5, "1"), 0).isEmpty()&&model.accept(frame(1, "9"), 0).isEmpty(), "Invalid button/opcode ignored");
        JSONObject stored=json("{general:{'1_short':{type:'home'},'2_short':{type:'command',target:'ha:light.demo',action:'toggle'}},devices:{'ha:light.demo':{'1_short':{type:'none'},'2_long':{type:'open_entity',target:'ha:light.other'}}}}");
        ButtonPrefs.validate(stored);
        ButtonPrefs prefs=new ButtonPrefs(new JSONObject(stored.toString()));
        check(prefs.resolve("ha:light.other", 1, false).optString("type").equals("home"), "Default focused inheritance");
        check(prefs.resolve("ha:light.demo", 1, false).optString("type").equals("none"), "Explicit none blocks general action");
        check(prefs.resolve("ha:light.demo", 2, false).optString("action").equals("toggle"), "Unspecified slot inherits");
        check(prefs.resolve("ha:light.demo", 2, true).optString("target").equals("ha:light.other"), "Long slot independently persisted");
        for (String invalid:Arrays.asList("{general:{'5_short':{type:'home'}}}", "{general:{'1_short':{type:'general'}}}", "{devices:{bad:{'1_short':{type:'home'}}}}", "{general:{'1_short':{type:'command',target:'ha:light.demo',action:'shell'}}}", "{general:{'1_short':{type:'open_entity',target:'http://example.invalid'}}}", "{general:{'1_short':{type:'open_room',target:''}}}")) {
            boolean rejected=false;
            try {
                ButtonPrefs.validate(json(invalid));
            } catch (JSONException good) {
                rejected=true;
            }
            check(rejected, "Malformed button binding rejected");
        }
        JSONObject light=json("{state:'on',attributes:{supported_color_modes:['brightness'],brightness:153}}");
        ButtonActions.Command toggle=ButtonActions.haCommand("light.demo", light, "toggle");
        check(toggle.service.equals("turn_off")&&toggle.data.length()==0, "HA toggle chooses explicit opposite state");
        light.put("state", "unknown");
        check(ButtonActions.haCommand("light.demo", light, "toggle")==null, "Unknown toggle suppressed");
        light.put("state", "unavailable");
        check(ButtonActions.haCommand("light.demo", light, "on")==null, "Unavailable direct control suppressed");
        light.put("state", "on");
        check(ButtonActions.haCommand("light.demo", light, "brightness_up").number==65, "Numeric buttons share bounded knob model");
        check(ButtonActions.haCommand("light.demo", light, "open")==null, "Unsupported action rejected");
        ButtonActions.Command cover=ButtonActions.haCommand("cover.demo", json("{state:'open',attributes:{supported_features:11}}"),
                "stop");
        check(cover.service.equals("stop_cover"), "Cover stop");
        check(ButtonActions.haCommand("scene.demo", json("{state:'unknown'}"), "activate").confirm, "Scene keeps confirmation");
        Map<String, String> state=new HashMap<>();
        state.put("a01", "0");
        state.put("a02", "50");
        JSONObject meta=json("{ofun:'4'}");
        check(ButtonActions.knxCommand(meta, state, "toggle").value.equals("1"), "KNX toggle namespace");
        state.remove("a01");
        check(ButtonActions.knxCommand(meta, state, "toggle")==null&&ButtonActions.knxCommand(meta, state, "on").key.equals("c01"),
                "Unknown feedback forbids toggle but explicit on remains defined");
        check(ButtonActions.knxCommand(meta, state, "brightness_up").number==55, "KNX numeric action");
        check(ButtonActions.knxCommand(json("{ofun:'14'}"), state, "close").value.equals("100"), "KNX close uses position endpoint");
    }
}
