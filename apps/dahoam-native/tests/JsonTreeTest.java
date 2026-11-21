package org.example.dahoam;
import org.json.*;
import static org.example.dahoam.ModelTest.check;
final class JsonTreeTest {
    static void run() throws Exception {
        JSONObject source=new JSONObject()
                .put("nested", new JSONObject().put("items", new JSONArray().put(JSONObject.NULL).put(0.125).put("quote\"\n")))
                .put("active", true);
        JSONObject copy=JsonTree.copy(source);
        check(copy.toString().equals(source.toString()), "Tree copy retains values/types/order");
        copy.getJSONObject("nested").getJSONArray("items").put(0, "changed");
        check(source.getJSONObject("nested").getJSONArray("items").isNull(0), "Nested arrays are independent");
        copy.put("active", false);
        check(source.getBoolean("active"), "Top-level copy is independent");
    }
}
