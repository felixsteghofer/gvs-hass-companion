package org.example.dahoam;
import org.json.*;

final class CompanionProfileTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        JSONObject snapshot=new JSONObject("{protocol:1,profile_id:'p',floors:[],areas:[],devices:[],entities:[{entity_id:'light.test'},{entity_id:'sensor.dependency'}],states:[{entity_id:'light.test',state:'off',attributes:{}}],controls:['light.test'],mappings:[]}");
        CompanionProfile profile=new CompanionProfile(snapshot, "p");
        check(profile.controls.contains("light.test")&&!profile.controls.contains("sensor.dependency"), "Dependency cannot control");
        boolean rejected=false;
        try {
            profile.state("light.outside", new JSONObject("{entity_id:'light.outside',state:'on'}"));
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Unselected state event rejected");
        profile.state("light.test", null);
        check(profile.states.isEmpty(), "State removal retained as unknown");
        rejected=false;
        try {
            new CompanionProfile(snapshot, "other");
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Profile identity validated");
        JSONObject invalid=new JSONObject(snapshot.toString());
        invalid.getJSONArray("controls").put("light.outside");
        rejected=false;
        try {
            new CompanionProfile(invalid, "p");
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Controls bounded to selection");
        JSONObject coverObjects=new JSONObject("{'1.4':{ofun:'14'},'1.2':{ofun:'2'}}");
        JSONObject exported=CompanionProfile.inventory(coverObjects);
        check(exported.getJSONObject("1.4").optString("route_adapter").equals("2")&&!coverObjects.getJSONObject("1.4").has("route_adapter")
                &&!exported.getJSONObject("1.2").has("route_adapter"),
                "Adapter is advertised without changing metadata or old light fingerprints");
        Config coverConfig=Config.empty();
        coverConfig.haEntities().put("cover.test", new JSONObject("{source:'ha'}"));
        JSONObject coverMapping=new JSONObject("{entity_id:'cover.test',uid:'1.4',status:'exact'}");
        check(!CompanionProfile.eligible(coverConfig, coverMapping, coverObjects), "Cover approvals need new adapter contract");
        coverMapping.put("adapter_version", 2);
        check(CompanionProfile.eligible(coverConfig, coverMapping, coverObjects), "Compatible cover adapter accepted");
        Config mappedCover=CompanionProfile.apply(coverConfig, new JSONArray().put(coverMapping), coverObjects);
        check(!mappedCover.binding("1.4").has("control_enabled")&&EntitySync.source(mappedCover.haEntities().getJSONObject("cover.test"))
                .equals("knx"), "Cover approval establishes local control without a separate permission flag");
        Config config=Config.empty();
        config.haEntities().put("light.test", new JSONObject("{name:'Test',source:'ha'}"));
        JSONObject objects=new JSONObject("{'1.1':{ofun:'2'}}");
        JSONArray mappings=new JSONArray("[{entity_id:'light.test',uid:'1.1',status:'exact'}]");
        Config next=CompanionProfile.apply(config, mappings, objects);
        check(EntitySync.source(config.haEntities().getJSONObject("light.test")).equals("ha"), "Review apply is detached");
        check(EntitySync.source(next.haEntities().getJSONObject("light.test")).equals("knx"), "Explicit apply chooses KNX");
        check(!next.binding("1.1").has("control_enabled"), "Mapped controls need no separate permission flag");
        config.haEntities().getJSONObject("light.test").put("knx_uid", "1.2");
        rejected=false;
        try {
            CompanionProfile.apply(config, mappings, objects);
        } catch (JSONException expected) {
            rejected=true;
        }
        check(rejected, "Existing different route preserved");
    }
}
