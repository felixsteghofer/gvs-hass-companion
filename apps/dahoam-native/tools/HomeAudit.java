package org.example.dahoam;
import org.json.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Local-only audit runner. All inputs/outputs are enforced below .local by audit_home.py. */
public final class HomeAudit {
    static JSONObject read(String path) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8));
    }

    static String key(JSONObject card) {
        return card.optString("view")+"|"+card.optString("native_type")+"|"+card.optString("entity_id")+"|"+card.optString("attribute");
    }

    public static void main(String[] args) throws Exception {
        Config config=new Config(read(args[0]));
        JSONObject displays=read(args[1]);
        JSONArray cards=displays.optJSONArray("cards"), views=displays.optJSONArray("views"), sources=new JSONArray();
        if (cards==null) {
            cards=new JSONArray();
            displays.put("cards", cards);
        }
        if (views==null) {
            views=new JSONArray();
            displays.put("views", views);
        }
        Set<String> knownViews=new HashSet<>();
        for (int i=0;i<views.length();i++) knownViews.add(views.getJSONObject(i).optString("id"));
        Map<String, ArrayDeque<JSONObject>> provenance=new HashMap<>();
        for (int a=3;a<args.length;a++) {
            JSONObject bundle=read(args[a]);
            String path=bundle.getString("path");
            JSONObject converted=DashboardImport.convert(bundle.getJSONObject("dashboard"), path, config);
            JSONArray inventory=converted.getJSONArray("source_inventory");
            for (int i=0;i<inventory.length();i++) sources.put(inventory.get(i));
            JSONArray imported=converted.getJSONArray("cards"), importedViews=converted.getJSONArray("views");
            boolean addon=bundle.optBoolean("addon");
            Set<String> added=new HashSet<>();
            if (addon) for (int i=0;i<importedViews.length();i++) {
                JSONObject view=importedViews.getJSONObject(i);
                if (knownViews.add(view.optString("id"))) {
                    views.put(view);
                    added.add(view.optString("id"));
                }
            }
            for (int i=0;i<imported.length();i++) {
                JSONObject card=imported.getJSONObject(i);
                provenance.computeIfAbsent(key(card), k->new ArrayDeque<>()).add(card);
                if (added.contains(card.optString("view"))) cards.put(card);
            }
        }
        for (int i=0;i<cards.length();i++) {
            JSONObject card=cards.getJSONObject(i);
            ArrayDeque<JSONObject> matches=provenance.get(key(card));
            if (matches!=null&&!matches.isEmpty()) {
                JSONObject source=matches.removeFirst();
                if (!card.has("source_id")) card.put("source_id", source.optString("source_id"))
                        .put("source_path", source.optString("source_path"));
            }
        }
        JSONArray old=displays.optJSONArray("source_inventory");
        Set<String> ids=new HashSet<>();
        for (int i=0;i<sources.length();i++) ids.add(sources.getJSONObject(i).optString("source_id"));
        if (old!=null) for (int i=0;i<old.length();i++) {
            JSONObject row=old.getJSONObject(i);
            if (ids.add(row.optString("source_id"))) sources.put(row);
        }
        displays.put("source_inventory", sources);
        HomeLayout.Plan plan=HomeLayout.build(displays, config);
        JSONObject out=new JSONObject().put("audit", plan.audit).put("active_cards", plan.cards).put("source_views", views)
                .put("displays", displays);
        Files.write(Paths.get(args[2]), out.toString(2).getBytes(StandardCharsets.UTF_8));
        System.out.println("Private Zuhause plan and complete source-card dispositions written.");
    }
}
