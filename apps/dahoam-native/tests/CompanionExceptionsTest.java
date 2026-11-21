package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Approvals with exceptions: accepted only in full, enforced centrally per KNX object. */
final class CompanionExceptionsTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() throws Exception {
        JSONObject exported=CompanionProfile.inventory(new JSONObject("{'1.3':{ofun:'9'},'1.4':{ofun:'14'},'1.122':{ofun:'44'}}"));
        check(exported.getJSONObject("1.3").optString("route_roles").equals("1")&&!exported.getJSONObject("1.4").has("route_roles")
                &&!exported.getJSONObject("1.122").has("route_roles"), "Only light objects advertise role exceptions");

        JSONObject objects=new JSONObject("{'1.3':{ofun:'9'}}");
        Config config=Config.empty();
        config.haEntities().put("light.spots", new JSONObject("{source:'ha'}"));
        JSONObject mapping=new JSONObject("{entity_id:'light.spots',uid:'1.3',status:'exact_with_exceptions',exceptions:['color_temp_state']}");
        check(CompanionProfile.eligible(config, mapping, objects), "A valid exception approval is eligible");
        Config applied=CompanionProfile.apply(config, new JSONArray().put(mapping), objects);
        JSONObject model=applied.haEntities().getJSONObject("light.spots");
        check(model.optString("knx_uid").equals("1.3")&&model.getJSONArray("knx_exceptions").getString(0).equals("color_temp_state"),
                "The route keeps its exception list");
        Map<String, Set<String>> blocked=CompanionProfile.blockedKeys(applied);
        check(blocked.get("1.3").equals(Collections.singleton("a04")), "Colour-temperature feedback key is blocked for that object only");

        JSONObject dimming=new JSONObject(mapping.toString()).put("exceptions", new JSONArray().put("brightness").put("color_temp"));
        check(CompanionProfile.blockedKeys(CompanionProfile.apply(config, new JSONArray().put(dimming), objects)).get("1.3")
                .equals(new HashSet<>(Arrays.asList("c03", "c02", "c04"))), "Command exceptions block absolute and relative dimming");

        for (String bad:Arrays.asList("['switch_state']", "[]", "['color_temp_state','color_temp_state']", "['unknown']")) {
            JSONObject invalid=new JSONObject(mapping.toString()).put("exceptions", new JSONArray(bad));
            check(!CompanionProfile.eligible(config, invalid, objects), "Rejected exception list: "+bad);
        }
        JSONObject cover=new JSONObject("{entity_id:'cover.x',uid:'1.3',status:'exact_with_exceptions',exceptions:['color_temp']}");
        check(CompanionProfile.exceptions("cover.x", cover)==null, "Only lights may carry exceptions");
        check(!CompanionProfile.accepted("light.spots", new JSONObject("{status:'partial'}")), "Partial matches are never applied");

        JSONObject plain=new JSONObject("{entity_id:'light.spots',uid:'1.3',status:'exact'}");
        Config renewed=CompanionProfile.apply(applied, new JSONArray().put(plain), objects);
        check(!renewed.haEntities().getJSONObject("light.spots").has("knx_exceptions")&&CompanionProfile.blockedKeys(renewed).isEmpty(),
                "An exact approval clears earlier exceptions");
    }
}
