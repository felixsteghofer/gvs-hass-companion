package org.example.dahoam;
import org.json.*;
import java.util.*;
public final class HaLightingTest {
    static void check(boolean v, String s) {
        if (!v) throw new AssertionError(s);
    }

    static JSONObject on(String id, int color) throws Exception {
        return new JSONObject().put("light_id", id).put("action", "turn_on").put("brightness", 255)
                .put("rgb", new JSONArray().put(color>>16&255).put(color>>8&255).put(color&255));
    }

    static void run() throws Exception {
        int[] baseline=new int[34];
        Arrays.fill(baseline, 0x010203);
        HaLightingModel model=new HaLightingModel(null);
        check(Arrays.stream(model.frames(baseline, false, 0)).allMatch(Objects::isNull), "No unsolicited output by default");
        model.command(on("pixel_16", 0xff0000), baseline, 100);
        int[] colors=model.render(baseline, 100);
        check(colors[19]==0xff0000&&colors[18]==0x010203&&colors[20]==0x010203, "Pixel isolation and adjacent colors preserved");
        String[] frames=model.frames(baseline, false, 100);
        check(frames[0]==null&&frames[4].contains("uid=3.1")&&frames[5].contains("uid=3.2"),
                "Shared ambient frame groups preserve baseline");
        model.command(on("ambient", 0x0000ff), baseline, 200);
        colors=model.render(baseline, 200);
        check(colors[4]==255&&colors[33]==255&&colors[3]==0x010203, "Master covers all30 only");
        model.command(new JSONObject().put("light_id", "ambient").put("action", "restore"), baseline, 300);
        check(model.render(baseline, 300)[19]==0x010203&&model.json().getJSONObject("overrides").length()==0,
                "Restore removes every pixel override");
        baseline=new int[34];
        model=new HaLightingModel(null);
        model.command(on("button_1", 0xff0000).put("transition", 2.0), baseline, 1000);
        check(model.render(baseline, 1000)[0]==0&&model.render(baseline, 2000)[0]==0x800000&&model.render(baseline, 3000)[0]==0xff0000,
                "HA seconds fade, immediate native commands");
        HaLightingModel restored=new HaLightingModel(model.json());
        check(restored.render(baseline, 9000)[0]==0xff0000, "Persistence across restart");
        model.command(on("button_2", 0x00ff00).put("effect", "Twinkle"), baseline, 0);
        check(model.render(baseline, 0)[1]==0x00ff00&&model.render(baseline, 500)[1]==0, "Timed software twinkle");
        model.command(on("ambient", 0xffffff).put("effect", "Rainbow"), baseline, 0);
        check(model.render(baseline, 0)[4]!=model.render(baseline, 0)[19], "Spatial rainbow uses independent slots");
        int[] actual=new int[34];
        boolean[] known=new boolean[34];
        JSONArray status=model.status(actual, known);
        check(status.length()==35&&status.getJSONObject(0).isNull("on")&&!status.getJSONObject(0).getBoolean("applied"),
                "No optimistic physical state");
        Arrays.fill(known, true);
        actual[4]=0xff0000;
        JSONObject aggregate=model.status(actual, known).getJSONObject(4);
        check(aggregate.getString("light_id").equals("ambient")&&aggregate.getBoolean("on")&&aggregate.getBoolean("mixed"),
                "Master reports mixed ring");
        for (JSONObject invalid:new JSONObject[]{on("pixel_31", 0), on("button_1", 0).put("brightness", true), on("button_1", 0)
                .put("transition", 301), on("button_1", 0).put("effect", "unknown"), on("button_1", 0).put("raw", "c04=1")}) {
            boolean rejected=false;
            try {
                model.command(invalid, baseline, 0);
            } catch (Exception expected) {
                rejected=true;
            }
            check(rejected, "Invalid command rejected");
        }
        LedFrameOutput output=new LedFrameOutput();
        String[] desired={LightingPrefs.command(0, 0xff0000), null, null, null, null, null};
        long[] revisions={1, 0, 0, 0, 0, 0};
        check(output.next(desired, revisions, false, 0)==-1&&output.sent==0, "Test mode suppresses wire writes");
        check(output.next(desired, revisions, true, 0)==0, "Available frame selected");
        output.sent(0, desired[0], 2, 1, 0);
        output.ack(1, true);
        check(!output.known()[0], "Stale ACK ignored");
        output.ack(2, true);
        check(output.actual()[0]==0xff0000&&output.known()[0]
                &&output.accepted(new boolean[]{true, false, false, false, false, false}, revisions), "Exact ACK drives reported state");
        check(output.next(desired, revisions, true, 1)==-1, "Unchanged output coalesced");
        output.invalidate();
        check(!output.known()[0], "Disconnect invalidates prior claims");
        output.sent(0, desired[0], 3, 1, 0);
        output.next(desired, revisions, true, 1200);
        check(output.blocked(), "Missing ACK blocks output");
        Config c=Config.empty();
        c.presentation("lighting_remote", restored.json());
        Config.validate(c.data);
        JSONObject target=Config.empty().data;
        PresentationPatch.preferences("lighting_remote", restored.json()).apply(target);
        check(target.getJSONObject("lighting_remote").getJSONObject("overrides").has("button_1"),
                "Remote settings persisted independently");
    }
}
