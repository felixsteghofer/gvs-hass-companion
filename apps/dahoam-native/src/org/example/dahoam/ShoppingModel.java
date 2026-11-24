package org.example.dahoam;

import org.json.*;
import java.util.*;

/** Validated shopping list rows from HA, with the panel's own changes that HA hasn't confirmed yet. */
final class ShoppingModel {
    static final int MAX_ITEMS=300, MAX_TEXT=200;

    static final class Item {
        final String uid, summary;
        final boolean done;
        Item(String uid, String summary, boolean done) {
            this.uid=uid;
            this.summary=summary;
            this.done=done;
        }
    }

    final List<Item> open=new ArrayList<>(), done=new ArrayList<>();

    /** Rows in HA's order; open first, then done. ``pending`` maps uid → wanted done state. */
    static ShoppingModel parse(JSONArray items, Map<String, Boolean> pending) {
        ShoppingModel model=new ShoppingModel();
        Set<String> seen=new HashSet<>();
        for (int i=0;items!=null&&i<items.length()&&seen.size()<MAX_ITEMS;i++) {
            JSONObject row=items.optJSONObject(i);
            if (row==null) continue;
            String uid=row.optString("uid"), summary=row.optString("summary").trim();
            if (uid.isEmpty()||summary.isEmpty()||!seen.add(uid)) continue;
            if (summary.length()>MAX_TEXT) summary=summary.substring(0, MAX_TEXT);
            Boolean wanted=pending==null?null:pending.get(uid);
            boolean isDone=wanted!=null?wanted:row.optBoolean("done");
            (isDone?model.done:model.open).add(new Item(uid, summary, isDone));
        }
        return model;
    }

    /** Drop pending changes HA now reports (or whose items are gone). */
    static void settle(Map<String, Boolean> pending, JSONArray items) {
        Map<String, Boolean> reported=new HashMap<>();
        for (int i=0;items!=null&&i<items.length();i++) {
            JSONObject row=items.optJSONObject(i);
            if (row!=null) reported.put(row.optString("uid"), row.optBoolean("done"));
        }
        pending.entrySet().removeIf(e->!reported.containsKey(e.getKey())||reported.get(e.getKey()).equals(e.getValue()));
    }

    /** Trimmed new item text, or null if there is nothing to add. */
    static String entry(String text) {
        String value=text==null?"":text.trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) return null;
        return value.length()>MAX_TEXT?value.substring(0, MAX_TEXT):value;
    }

    static String count(int open) {
        return open==0?"Alles erledigt":open==1?"1 offen":open+" offen";
    }
}
