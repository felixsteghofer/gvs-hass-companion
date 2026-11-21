package org.example.dahoam;
import org.json.*;
import static org.example.dahoam.ModelTest.check;
final class BellTest {
    static void run() throws Exception {
        BellTrigger trigger=new BellTrigger();
        check(!trigger.accept(1, "1", true, true, 0), "No chime from startup state");
        check(!trigger.accept(2, "1", false, false, 1), "No offline chime");
        check(trigger.accept(3, "1", false, true, 2), "First live one rings");
        check(trigger.accept(4, "1", false, true, 3), "Repeated one with new frame rings without zero");
        check(!trigger.accept(4, "1", false, true, 4), "UART retry not a new telegram");
        check(!trigger.accept(5, "0", false, true, 5), "Zero ignored");
        check(trigger.accept(6, "1", false, true, 6), "Next press rings");
        trigger.reset();
        check(!trigger.accept(7, "1", true, true, 7)&&trigger.accept(8, "1", false, true, 8),
                "Reconnect snapshot suppressed, next one rings");
        check(!trigger.accept(9, "bad", false, true, 9), "Nonboolean value ignored");
        String fingerprint=String.join("", java.util.Collections.nCopies(64, "a"));
        JSONObject descriptor=new JSONObject().put("uid", "1.7").put("name", "Bell").put("fingerprint", fingerprint)
                .put("receive_addresses", new JSONArray().put(18945));
        JSONObject objects=new JSONObject().put("1.7", new JSONObject().put("ofun", "2").put("title", " "));
        JSONObject channels=KnxChannels.parse(new JSONArray().put(descriptor), objects);
        BellPrefs p=new BellPrefs(new JSONObject().put("uid", "1.7").put("address", 18945).put("fingerprint", fingerprint)
                .put("file", "bell-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.audio").put("enabled", true));
        check(p.matches(channels, objects.getJSONObject("1.7")), "Bell receive route validates");
        check(!p.matches(channels, new JSONObject().put("ofun", "4")), "Changed module function rejected");
        JSONObject changed=new JSONObject(channels.toString());
        changed.getJSONObject("1.7").put("fingerprint", String.join("", java.util.Collections.nCopies(64, "b")));
        check(!p.matches(changed, objects.getJSONObject("1.7")), "ETS route change disarms bell");
        check(!p.matches(new JSONObject(), objects.getJSONObject("1.7")), "Missing ETS route disarms bell");
        JSONObject remote=p.json().put("file", "bell-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.audio").put("revision", fingerprint)
                .put("profile", "test-profile").put("asset_sha256", fingerprint).put("asset_name", "chime.mp3");
        BellPrefs retained=new BellPrefs(new BellPrefs(remote).json());
        check(retained.revision.equals(fingerprint)&&retained.profile.equals("test-profile")&&retained.assetName.equals("chime.mp3"),
                "Remote bell receipt persists across restart");
        boolean badReceipt=false;
        try {
            new BellPrefs(new JSONObject(remote.toString()).put("revision", "bad"));
        } catch (Exception expected) {
            badReceipt=true;
        }
        check(badReceipt, "Malformed remote receipt rejected");
        check(new BellPrefs(new JSONObject().put("enabled", false)).revision.isEmpty(), "Legacy bell remains unmanaged");
        check(BellPrefs.address(18945).equals("9/2/1"), "GA display");
        boolean invalid=false;
        try {
            new BellPrefs(p.json().put("file", "../secret"));
        } catch (Exception expected) {
            invalid=true;
        }
        check(invalid, "Bell file traversal rejected");
        invalid=false;
        try {
            KnxChannels.parse(new JSONArray().put(descriptor).put(descriptor), objects);
        } catch (Exception expected) {
            invalid=true;
        }
        check(invalid, "Duplicate ETS channel rejected");
        Config config=Config.empty();
        config.data.put("knx_channels", channels);
        check(KnxChannels.display(config, objects.getJSONObject("1.7"), "1.7").getString("title").equals("Bell"), "ETS name displayed");
        check(objects.getJSONObject("1.7").getString("title").equals(" "), "Module evidence stays raw");
    }
}
