package org.example.dahoam;
import org.json.*;
import java.util.*;
final class ShoppingTest {
    static JSONObject item(String uid, String summary, boolean done) throws JSONException {
        return new JSONObject().put("uid", uid).put("summary", summary).put("done", done);
    }

    static void run() throws Exception {
        JSONArray items=new JSONArray().put(item("1", "Milch", false)).put(item("2", " Brot ", true)).put(item("3", "Eier", false))
                .put(item("", "no uid", false)).put(item("4", "  ", false)).put(item("1", "duplicate", false));
        ShoppingModel m=ShoppingModel.parse(items, null);
        ModelTest.check(m.open.size()==2&&m.open.get(0).summary.equals("Milch")&&m.open.get(1).uid.equals("3"), "Open items keep HA order");
        ModelTest.check(m.done.size()==1&&m.done.get(0).summary.equals("Brot"), "Done items trimmed and separate");
        Map<String, Boolean> pending=new HashMap<>();
        pending.put("1", true);
        pending.put("2", false);
        ShoppingModel optimistic=ShoppingModel.parse(items, pending);
        ModelTest.check(optimistic.done.get(0).uid.equals("1")&&optimistic.open.get(0).uid.equals("2"), "Pending ticks show immediately");
        pending.put("9", true);
        ShoppingModel.settle(pending, new JSONArray().put(item("1", "Milch", true)).put(item("2", "Brot", true)));
        ModelTest.check(pending.equals(Collections.singletonMap("2", false)), "Confirmed and vanished items settle; others wait");
        ModelTest.check("Kaffee Bohnen".equals(ShoppingModel.entry("  Kaffee   Bohnen ")) && ShoppingModel.entry("   ")==null
                && ShoppingModel.entry(new String(new char[300]).replace('\0', 'x')).length()==ShoppingModel.MAX_TEXT, "New entry text");
        ModelTest.check(ShoppingModel.count(0).equals("Alles erledigt")&&ShoppingModel.count(1).equals("1 offen")
                &&ShoppingModel.count(34).equals("34 offen"), "Open count label");
        JSONArray many=new JSONArray();
        for (int i=0;i<400;i++) many.put(item(String.valueOf(i), "x", false));
        ModelTest.check(ShoppingModel.parse(many, null).open.size()==ShoppingModel.MAX_ITEMS, "Bounded list");
    }
}
