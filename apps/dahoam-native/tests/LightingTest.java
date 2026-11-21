package org.example.dahoam;
import org.json.*;
public final class LightingTest {
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    static void run() throws Exception {
        LightingPrefs defaults=new LightingPrefs(null);
        check(!defaults.indicators&&!defaults.ambient, "Lighting defaults off");
        JSONObject settings=new JSONObject().put("indicators", true).put("ambient", true).put("brightness", 100).put("night_brightness", 10)
                .put("standby_brightness", 2).put("button_colors", new JSONArray().put(0xff0000).put(0x00ff00).put(0x0000ff).put(0xffffff));
        LightingPrefs.validate(settings);
        LightingPrefs prefs=new LightingPrefs(settings);
        check(prefs.inNight(22)&&prefs.inNight(6)&&!prefs.inNight(7)&&!prefs.inNight(21), "Overnight boundaries");
        check(prefs.level(12, true)==2&&prefs.level(23, false)==10, "Night and standby limits");
        int[] colors=prefs.colors(12, false, new Boolean[]{true, false, null, true});
        check(colors[0]==0xff0000&&colors[1]==prefs.offColor&&colors[2]==prefs.unknownColor, "Confirmed and unknown colors distinct");
        check(LightingPrefs.scale(0xffffff, 0)==0&&LightingPrefs.scale(0xff0000, 20)==0x330000, "Packed channel scaling");
        Protocol.Frame indicator=Protocol.parse(Protocol.frame(4, "octrl", LightingPrefs.command(3, 0x330000)));
        check(indicator.params.equals("uid=2.4,ofun=2,c03=3342336,c04=0"), "Verified indicator namespace");
        String half=LightingPrefs.command(5, 0x33);
        check(half.startsWith("uid=3.2,ofun=3,c03=")&&half.substring(half.indexOf("c03=")+4).split(",").length==15,
                "15 ambient slots per half");
        LightingOutput output=new LightingOutput();
        check(output.next(colors, false, true, 0)==-1, "No output on default disabled install");
        check(output.next(colors, true, false, 0)==-1&&output.sent==0, "Dry run never sends");
        check(output.next(colors, true, true, 0)==0, "Enable sends first frame");
        output.sent(0, colors[0], 7, 0);
        check(output.next(colors, true, true, 100)==-1, "One frame in flight");
        output.ack(6, true);
        check(output.next(colors, true, true, 200)==-1, "Unmatched ACK ignored");
        output.ack(7, true);
        check(output.next(colors, true, true, 300)==1, "Matching ACK advances");
        colors[0]=0xff;
        check(output.next(colors, true, true, 400)==0, "Latest value supersedes old desired");
        output.sent(0, 0xff, 8, 400);
        output.ack(8, false);
        check(output.blocked()&&output.next(colors, true, true, 2000)==-1, "Negative ACK blocks lighting");
        output.reset();
        output.sent(0, 0, 9, 0);
        check(output.next(colors, true, true, 1199)==-1&&!output.blocked(), "ACK timeout boundary");
        output.next(colors, true, true, 1200);
        check(output.blocked(), "ACK timeout fails closed");
        output.reset();
        output.sent(0, colors[0], 10, 0);
        output.next(colors, true, false, 1);
        output.ack(10, true);
        check(output.acks==0&&output.next(colors, true, true, 2)==0, "Test mode revokes pending output");
        output.sent(0, colors[0], 11, 2);
        output.ack(11, true);
        int[] black=new int[6];
        check(output.next(black, false, true, 3)==0, "Disabling clears prior applied colors");
        output.reset();
        output.sent(0, 1, 12, 0);
        output.ack(12, true);
        output.invalidate();
        check(output.next(colors, true, true, 3)==0, "Module restart invalidates cached confirmations");
        output.failed();
        output.invalidate();
        check(output.blocked(), "Module init cannot clear a fault block");
        Config config=Config.empty();
        config.presentation("lighting", settings);
        Config.validate(config.data);
        JSONObject disk=Config.empty().data;
        PresentationPatch.preferences("lighting", settings).apply(disk);
        check(disk.getJSONObject("lighting").getBoolean("ambient"), "Lighting patch persisted");
        for (JSONObject bad:new JSONObject[]{new JSONObject().put("brightness", 101), new JSONObject().put("night_start", 24),
                new JSONObject().put("ambient_color", -1), new JSONObject().put("brightness", "20"), new JSONObject()
                .put("button_colors", new JSONArray().put(1))}) {
            boolean rejected=false;
            try {
                LightingPrefs.validate(bad);
            } catch (JSONException expected) {
                rejected=true;
            }
            check(rejected, "Invalid lighting preferences rejected");
        }
    }
}
