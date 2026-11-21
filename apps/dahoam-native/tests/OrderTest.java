package org.example.dahoam;
import org.json.*;

final class OrderTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static String ids(JSONArray items) throws Exception {
        String result="";
        for (int i=0;i<items.length();i++) result+=items.getJSONObject(i).getString("id")+",";
        return result;
    }

    static void run() throws Exception {
        Config c=Config.empty();
        JSONArray floors=new JSONArray("[{floor_id:'a',name:'A'},{floor_id:'b',name:'B'},{floor_id:'c',name:'C'}]");
        JSONArray rooms=new JSONArray("[{area_id:'one',name:'One',floor_id:'a'},{area_id:'other',name:'Other',floor_id:'b'},{area_id:'two',name:'Two',floor_id:'a'},{area_id:'three',name:'Three',floor_id:'a'}]");
        c.mergeHa(floors, rooms);
        c.bindings().put("1.1", new JSONObject().put("room", "ha:one"));
        c.haEntities().put("light.demo", new JSONObject().put("source", "knx").put("knx_uid", "1.1").put("room", "ha:one"));
        String bindings=c.bindings().toString(), entities=c.haEntities().toString();
        check(c.moveLocation(true, "ha:c", "ha:a", false), "Floor move accepted");
        check(ids(c.floors()).equals("ha:c,ha:a,ha:b,"), "Move floor before first");
        check(c.moveLocation(false, "ha:one", "ha:three", true), "Room move accepted");
        check(ids(c.rooms()).equals("ha:other,ha:two,ha:three,ha:one,"), "Room move after target");
        check(c.moveLocation(false, "ha:three", "ha:two", false), "Reverse room move");
        check(ids(c.rooms()).equals("ha:other,ha:three,ha:two,ha:one,"), "Insert before target");
        String original=c.data.toString();
        check(!c.moveLocation(false, "ha:one", "ha:other", true), "Cross-floor reorder rejected");
        check(!c.moveLocation(true, "missing", "ha:a", true)&&!c.moveLocation(true, "ha:a", "missing", true)
                &&!c.moveLocation(false, "ha:one", "ha:one", true), "Missing/self moves rejected");
        check(c.data.toString().equals(original), "Rejected moves are nonmutating");
        c=new Config(new JSONObject(c.data.toString()));
        c.mergeHa(floors, rooms);
        check(ids(c.floors()).equals("ha:c,ha:a,ha:b,"), "Floor order survives serialization and HA sync");
        check(ids(c.rooms()).equals("ha:other,ha:three,ha:two,ha:one,"), "Room order survives sync");
        check(c.bindings().toString().equals(bindings)&&c.haEntities().toString().equals(entities),
                "Reorder preserves device identities/permissions");
        floors.put(new JSONObject().put("floor_id", "d").put("name", "D"));
        rooms.put(new JSONObject().put("area_id", "four").put("name", "Four").put("floor_id", "a"));
        c.mergeHa(floors, rooms);
        check(ids(c.floors()).equals("ha:c,ha:a,ha:b,ha:d,"), "New floor appends");
        check(ids(c.rooms()).endsWith("ha:four,"), "New room appends");
        Config.validate(c.data);
    }
}
