package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Native blueprint only: never evaluates Lovelace JavaScript, templates or tap actions. */
final class DashboardImport {
    static final Set<String> NATIVE=new HashSet<>(Arrays.asList("picture-glance", "picture-entity", "picture-elements", "history-graph",
            "statistics-graph", "statistic", "calendar", "custom:calendar-card-pro", "custom:dahoam-vacuum-card",
            "custom:dahoam-dreame-card", "custom:navimower-map-card", "custom:power-flow-card-plus", "custom:auto-entities",
            "custom:energy-year-offset-selector", "entities", "markdown", "custom:button-card", "custom:mushroom-template-card",
            "custom:mushroom-template-badge", "area", "button"));
    static boolean deferred(String type) {
        return false;
    }

    static boolean nativeCard(String type) {
        return NATIVE.contains(type)||type.startsWith("energy-");
    }

    static String cleanName(Object value) {
        if (!(value instanceof String)) return "";
        String s=(String) value;
        return CardPolicy.dynamic(s)?"":s;
    }

    static JSONObject convert(JSONObject dashboard, String path, Config config) throws JSONException {
        JSONArray inventory=new JSONArray(), views=new JSONArray(), cards=new JSONArray(), source=dashboard.optJSONArray("views");
        if (source==null) throw new JSONException("Dashboard has no views");
        for (int i=0;i<source.length();i++) {
            JSONObject view=source.getJSONObject(i);
            String title=view.optString("title", i==0?"Zuhause":String.valueOf(i)), id=path+"/"+view.optString("path", String.valueOf(i)),
                    room="";
            for (int j=0;j<config.rooms().length();j++) {
                JSONObject r=config.rooms().getJSONObject(j);
                if (r.optString("ha_name", r.optString("name")).equalsIgnoreCase(title)) {
                    room=r.optString("id");
                    break;
                }
            }
            JSONArray pending=new JSONArray();
            Set<String> seen=new HashSet<>();
            inventory(view, "views/"+i, id, inventory, false);
            walk(view, cards, id, room, new String[]{"Status"}, pending, seen, new JSONArray(), "views/"+i);
            views.put(new JSONObject().put("id", id).put("name", title).put("room", room).put("pending", pending));
        }
        cards=coalesceCoverActions(cards);
        return new JSONObject().put("cards", cards).put("views", views).put("dashboard_path", path).put("source_inventory", inventory);
    }

    private static JSONArray coalesceCoverActions(JSONArray cards) {
        Set<String> controls=new HashSet<>();
        for (int i=0;i<cards.length();i++) {
            JSONObject card=cards.optJSONObject(i);
            if (card!=null&&!card.has("attribute")
                    &&(card.optString("native_type").isEmpty()||card.optString("native_type").equals("custom:button-card"))
                    &&EntitySync.domain(card.optString("entity_id"))
                    .equals("cover")) controls.add(card.optString("view")+":"+card.optString("entity_id"));
        }
        JSONArray result=new JSONArray();
        for (int i=0;i<cards.length();i++) {
            JSONObject card=cards.optJSONObject(i), spec=card==null?null:card.optJSONObject("card_config"), tap=spec==null?null
                    :spec.optJSONObject("tap_action");
            boolean redundant=false;
            if (card!=null&&card.optString("entity_id").isEmpty()&&tap!=null&&tap.optString("action").equals("call-service")
                    &&Arrays.asList("cover.open_cover", "cover.close_cover", "cover.stop_cover").contains(tap.optString("service"))) {
                JSONObject data=tap.optJSONObject("service_data"), target=tap.optJSONObject("target");
                String entity=target==null?data==null?"":data.optString("entity_id"):target.optString("entity_id");
                redundant=controls.contains(card.optString("view")+":"+entity)&&(data==null||HaCommands.keys(data, "entity_id"));
            }
            if (!redundant) result.put(card);
        }
        return result;
    }

    private static void walk(Object node, JSONArray cards, String view, String room, String[] section, JSONArray pending, Set<String> seen,
            JSONArray conditions, String sourcePath) throws JSONException {
        if (node instanceof JSONArray) {
            JSONArray a=(JSONArray) node;
            for (int i=0;i<a.length();i++) walk(a.get(i), cards, view, room, section, pending, seen, conditions, sourcePath+"/"+i);
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject o=(JSONObject) node;
        String type=o.optString("type");
        if (nativeCard(type)) {
            addNative(cards, o, view, room, section[0], conditions, sourcePath);
            return;
        }
        if (type.equals("heading")) section[0]=o.optString("heading", o.optString("title", "Status"));
        JSONArray own=o.optJSONArray("conditions");
        JSONArray visibility=o.optJSONArray("visibility");
        JSONArray effective=new JSONArray(conditions.toString());
        if (own!=null) for (int i=0;i<own.length();i++) effective.put(own.get(i));
        if (visibility!=null) for (int i=0;i<visibility.length();i++) effective.put(visibility.get(i));
        if (o.has("entity")&&o.opt("entity") instanceof String) add(cards, o, o.optString("entity"), view, room, section[0], seen,
                effective, sourcePath);
        JSONArray entities=o.optJSONArray("entities");
        if (entities!=null) for (int i=0;i<entities.length();i++) {
            Object r=entities.get(i);
            if (r instanceof String) add(cards, new JSONObject(), (String) r, view, room, section[0], seen, effective,
                    sourcePath+"/entities/"+i);
            else if (r instanceof JSONObject&&((JSONObject) r).has("entity")) add(cards, (JSONObject) r, ((JSONObject) r)
                    .optString("entity"), view, room, section[0], seen, effective, sourcePath+"/entities/"+i);
        }
        for (String key:Arrays.asList("sections", "cards", "card")) if (o.has(key)) walk(o.get(key), cards, view, room,
                new String[]{section[0]}, pending, seen, effective, sourcePath+"/"+key);
    }

    private static void addNative(JSONArray cards, JSONObject node, String view, String room, String section, JSONArray inherited,
            String sourcePath) throws JSONException {
        JSONObject spec=new JSONObject();
        for (String key:Arrays.asList("type", "entity", "entities", "name", "title", "icon", "area", "features", "camera_image",
                "camera_view", "image_entity", "image", "elements", "aspect_ratio", "show_name", "show_state", "show_map", "map_entity",
                "live_camera_entity", "cleaning_mode_entity", "wash_entity", "dry_entity", "empty_entity", "water_level_entity",
                "default_water_level", "battery_entity", "area_entity", "time_entity", "error_entity", "main_brush_entity",
                "side_brush_entity", "filter_entity", "sensor_cleaning_entity", "carpet_mode_entity", "auto_entities", "show_position",
                "filter", "sort", "card", "show_empty", "stat_type", "stat_types", "period", "days_to_show", "hours_to_show", "chart_type",
                "collection_key", "source_collection_key", "disable_compare", "weather", "content", "primary", "secondary", "label",
                "variables", "tap_action", "grid_options")) if (node.has(key)) spec.put(key, node.get(key));
        JSONArray conditions=new JSONArray(inherited.toString());
        for (String key:Arrays.asList("conditions", "visibility")) {
            JSONArray own=node.optJSONArray(key);
            if (own!=null) for (int i=0;i<own.length();i++) conditions.put(own.get(i));
        }
        String entity=node.optString("entity", node.optString("camera_image", node.optString("image_entity")));
        JSONArray ids=node.optJSONArray("entities");
        if (entity.isEmpty()&&ids!=null&&ids.length()>0) {
            Object first=ids.get(0);
            entity=first instanceof String?(String) first:first instanceof JSONObject?((JSONObject) first).optString("entity"):"";
        }
        cards.put(new JSONObject().put("source_id", view.split("/", 2)[0]+"#"+sourcePath).put("source_path", sourcePath)
                .put("widget_id", view+":"+cards.length()).put("entity_id", entity).put("native_type", node.optString("type"))
                .put("card_type", node.optString("type")).put("card_config", spec).put("name", cleanName(node.opt("name")))
                .put("room", room).put("layout_room", true).put("view", view).put("section", section).put("conditions", conditions));
    }

    private static void add(JSONArray cards, JSONObject node, String entity, String view, String room, String section, Set<String> seen,
            JSONArray conditions, String sourcePath) throws JSONException {
        String attr=node.optString("attribute");
        if (!entity.matches("[a-z_]+\\.[a-z0-9_]+")||!seen.add(entity+":"+section+":"+attr)) return;
        String name=cleanName(node.opt("name"));
        JSONObject card=new JSONObject().put("source_id", view.split("/", 2)[0]+"#"+sourcePath).put("source_path", sourcePath)
                .put("entity_id", entity).put("room", room).put("view", view).put("section", section)
                .put("card_type", node.optString("type", "tile")).put("card_config", new JSONObject(node.toString()))
                .put("features", node.optJSONArray("features")==null?new JSONArray():node.getJSONArray("features"))
                .put("conditions", conditions);
        if (!name.isEmpty()) card.put("name", name).put("dashboard_name", true);
        if (!attr.isEmpty()) card.put("attribute", attr);
        cards.put(card);
    }

    private static void inventory(Object node, String path, String view, JSONArray out, boolean card) throws JSONException {
        if (node instanceof JSONArray) {
            JSONArray list=(JSONArray) node;
            for (int i=0;i<list.length();i++) inventory(list.opt(i), path+"/"+i, view, out, card);
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject item=(JSONObject) node;
        if (card) {
            String type=item.optString("type", item.has("entity")?"entity":"layout");
            JSONObject entry=new JSONObject().put("source_id", view.split("/", 2)[0]+"#"+path).put("source_path", path).put("view", view)
                    .put("type", type).put("name", cleanName(item.opt("name")))
                    .put("title", cleanName(item.opt("title")==null?item.opt("heading"):item.opt("title")))
                    .put("attribute", item.optString("attribute"))
                    .put("entity_id", item.optString("entity", item.optString("camera_image", item.optString("image_entity"))));
            JSONObject tap=item.optJSONObject("tap_action");
            if (tap!=null) {
                entry.put("navigation", tap.optString("navigation_path"));
                JSONObject target=tap.optJSONObject("target"), data=tap.optJSONObject("service_data");
                if (entry.optString("entity_id").isEmpty()) entry.put("entity_id", target==null?data==null?"":data.optString("entity_id")
                        :target.optString("entity_id"));
            }
            out.put(entry);
        }
        for (String key:Arrays.asList("sections", "cards", "card", "badges")) if (item.has(key)) inventory(item.opt(key), path+"/"+key,
                view, out, true);
    }

    static boolean visible(JSONObject card, Map<String, JSONObject> states) {
        JSONArray a=card.optJSONArray("conditions");
        if (a==null) return true;
        for (int i=0;i<a.length();i++) if (!condition(a.optJSONObject(i), states)) return false;
        return true;
    }

    static boolean condition(JSONObject o, Map<String, JSONObject> states) {
        if (o==null) return false;
        String type=o.optString("condition", "state");
        if (Arrays.asList("and", "or", "not").contains(type)) {
            JSONArray list=o.optJSONArray("conditions");
            if (list==null||list.length()==0) return false;
            boolean any=false, all=true;
            for (int i=0;i<list.length();i++) {
                boolean match=condition(list.optJSONObject(i), states);
                any|=match;
                all&=match;
            }
            return type.equals("or")?any:type.equals("not")?!all:all;
        }
        String entity=o.optString("entity", o.optString("entity_id"));
        JSONObject state=states.get(entity);
        if (state==null) return false;
        String value=o.has("attribute")?HaCommands.attrs(state).optString(o.optString("attribute")):state.optString("state");
        if (type.equals("numeric_state")) {
            try {
                double n=Double.parseDouble(value);
                return Double.isFinite(n)&&(!o.has("above")||n>o.optDouble("above"))&&(!o.has("below")||n<o.optDouble("below"));
            } catch (NumberFormatException e) {
                return false;
            }
        }
        if (!type.equals("state")) return false;
        return (!o.has("state")||matches(o.opt("state"), value))&&(!o.has("state_not")||!matches(o.opt("state_not"), value));
    }

    static Set<String> dependencies(JSONObject card) {
        Set<String> ids=new HashSet<>();
        collectDependencies(card.optJSONArray("conditions"), ids);
        return ids;
    }

    private static void collectDependencies(Object node, Set<String> ids) {
        if (node instanceof JSONArray) {
            JSONArray list=(JSONArray) node;
            for (int i=0;i<list.length();i++) collectDependencies(list.opt(i), ids);
        } else if (node instanceof JSONObject) {
            JSONObject o=(JSONObject) node;
            for (String key:Arrays.asList("entity", "entity_id", "above", "below")) {
                String value=o.optString(key);
                if (value.matches("[a-z_]+\\.[a-z0-9_]+")) ids.add(value);
            }
            collectDependencies(o.opt("conditions"), ids);
        }
    }

    private static boolean matches(Object expected, String actual) {
        if (expected instanceof JSONArray) {
            JSONArray a=(JSONArray) expected;
            for (int i=0;i<a.length();i++) if (actual.equals(a.optString(i))) return true;
            return false;
        }
        return actual.equals(String.valueOf(expected));
    }

    static void keepAddons(JSONObject next, JSONObject previous) throws JSONException {
        JSONArray oldViews=previous.optJSONArray("views"), views=next.getJSONArray("views"), oldCards=previous.optJSONArray("cards"),
                cards=next.getJSONArray("cards");
        String current=next.optString("dashboard_path"), prior=previous.optString("dashboard_path");
        if (prior.isEmpty()&&oldViews!=null&&oldViews.length()>0) prior=oldViews.optJSONObject(0).optString("id").split("/", 2)[0];
        Set<String> retained=new HashSet<>(), ids=new HashSet<>();
        for (int i=0;i<views.length();i++) ids.add(views.optJSONObject(i).optString("id"));
        if (oldViews!=null) for (int i=0;i<oldViews.length();i++) {
            JSONObject view=oldViews.optJSONObject(i);
            String id=view.optString("id");
            if (!id.equals("_devices")&&!id.startsWith(prior+"/")&&!id.startsWith(current+"/")&&ids.add(id)) {
                views.put(view);
                retained.add(id);
            }
        }
        if (oldCards!=null) for (int i=0;i<oldCards.length();i++) {
            JSONObject card=oldCards.optJSONObject(i);
            if (retained.contains(card.optString("view"))||card.optString("view").isEmpty()&&!card.optBoolean("generated")) cards.put(card);
        }
        JSONArray inventory=next.optJSONArray("source_inventory"), oldInventory=previous.optJSONArray("source_inventory");
        if (inventory==null) {
            inventory=new JSONArray();
            next.put("source_inventory", inventory);
        }
        if (oldInventory!=null) for (int i=0;i<oldInventory.length();i++) {
            JSONObject row=oldInventory.optJSONObject(i);
            if (retained.contains(row.optString("view"))) inventory.put(row);
        }
    }

    static void supplement(JSONObject displays, Config config) throws JSONException {
        JSONArray cards=displays.optJSONArray("cards");
        if (cards==null) {
            cards=new JSONArray();
            displays.put("cards", cards);
        }
        Set<String> existing=new HashSet<>();
        for (int i=0;i<cards.length();i++) existing.add(cards.getJSONObject(i).optString("entity_id"));
        Iterator<String> ids=config.haEntities().keys();
        List<String> sorted=new ArrayList<>();
        while (ids.hasNext()) sorted.add(ids.next());
        Collections.sort(sorted);
        for (String id:sorted) {
            JSONObject m=config.haEntities().getJSONObject(id);
            if ((m.optBoolean("disabled")||m.optBoolean("removed")||m.optBoolean("registry_hidden")||m.optBoolean("diagnostic"))
                    &&!EntitySync.source(m).equals("knx")||existing.contains(id)) continue;
            cards.put(new JSONObject().put("entity_id", id).put("room", m.optString("room")).put("section", EntitySync.category(id))
                    .put("view", "_devices").put("generated", true));
        }
        JSONArray views=displays.optJSONArray("views");
        if (views==null) {
            views=new JSONArray();
            displays.put("views", views);
        }
        boolean found=false;
        for (int i=0;i<views.length();i++) if (views.getJSONObject(i).optString("id").equals("_devices")) found=true;
        if (!found) views.put(new JSONObject().put("id", "_devices").put("name", "Weitere Geräte").put("pending", new JSONArray()));
    }
}
