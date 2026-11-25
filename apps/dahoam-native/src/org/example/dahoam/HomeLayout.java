package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Room-first native composition. Source cards are retained, with an explicit disposition for each. */
final class HomeLayout {
    static final class Plan {
        final JSONArray cards=new JSONArray(), audit=new JSONArray();
        final Set<String> topics=new HashSet<>();
        List<JSONObject> in(String destination) {
            List<JSONObject> result=new ArrayList<>();
            for (int i=0;i<cards.length();i++) {
                JSONObject card=cards.optJSONObject(i);
                if (destination.equals(card.optString("home_destination"))) result.add(card);
            }
            return result;
        }

        boolean has(String destination) {
            return topics.contains(destination)||!in(destination).isEmpty();
        }
    }

    static boolean eligible(JSONObject model) {
        return model!=null&&!model.optBoolean("hidden")
                &&(EntitySync.source(model).equals("knx")||!model.optBoolean("disabled")&&!model.optBoolean("removed")
                &&!model.optBoolean("hidden")&&!model.optBoolean("registry_hidden")&&!model.optBoolean("diagnostic")
                &&!model.optBoolean("badge_only"));
    }

    static String room(Config config, JSONObject card) {
        String explicit=card.optString("room");
        if (card.optBoolean("room_override")) return Config.find(config.rooms(), explicit)==null?"":explicit;
        JSONObject model=config.haEntities().optJSONObject(card.optString("entity_id"));
        if (model!=null) {
            String assigned=model.optString("room");
            if (Config.find(config.rooms(), assigned)!=null) return assigned;
            if (model.optBoolean("room_override")) return "";
        }
        return Config.find(config.rooms(), explicit)==null?"":explicit;
    }

    static String title(String destination) {
        switch (destination) {
            case "energy":
                return "Energie";
            case "calendar":
                return "Termine";
            case "weather":
                return "Wetter";
            case "active":
                return "Jetzt aktiv";
            case "history":
                return "Verläufe";
            case "actions":
                return "Aktionen";
            case "information":
                return "Informationen";
            case "unassigned":
                return "Geräte ohne Raum";
            default:
                return "Zuhause";
        }
    }

    static String icon(String destination) {
        switch (destination) {
            case "energy":
                return "energy";
            case "calendar":
                return "calendar";
            case "weather":
                return "sun";
            case "active":
                return "lamp";
            case "history":
                return "chart";
            case "actions":
                return "scene";
            default:
                return "devices";
        }
    }

    static boolean deviceWidget(JSONObject card) {
        String type=card.optString("native_type"), domain=EntitySync.domain(card.optString("entity_id"));
        return type.contains("vacuum")||type.contains("dreame")||type.equals("picture-elements")&&domain.equals("camera");
    }

    static String sourceId(JSONObject card, int index) {
        return card.optString("source_id", "legacy:"+index);
    }

    private static JSONObject copy(JSONObject object) throws JSONException {
        return JsonTree.copy(object);
    }

    private static boolean basic(JSONObject c) {
        String type=c.optString("native_type");
        if (type.isEmpty()||MediaPresentation.canonicalCard(c)||CardPolicy.camera(c)) return true;
        if (type.equals("custom:navimower-map-card")&&EntitySync.domain(c.optString("entity_id")).equals("lawn_mower")) return true;
        if (CardPolicy.template(type)&&!c.optString("entity_id").isEmpty()&&!command(c)&&!navigation(c)) return true;
        if (type.equals("custom:button-card")&&EntitySync.domain(c.optString("entity_id")).equals("cover")) return true;
        return type.equals("button")&&!c.optString("entity_id").isEmpty()&&!command(c);
    }

    private static boolean command(JSONObject c) {
        JSONObject spec=c.optJSONObject("card_config"), tap=spec==null?null:spec.optJSONObject("tap_action");
        return tap!=null&&Arrays.asList("call-service", "perform-action").contains(tap.optString("action"));
    }

    private static boolean navigation(JSONObject c) {
        JSONObject spec=c.optJSONObject("card_config"), tap=spec==null?null:spec.optJSONObject("tap_action");
        return tap!=null&&tap.optString("action").equals("navigate");
    }

    private static String family(JSONObject c) {
        String type=c.optString("native_type");
        return Arrays.asList("calendar", "custom:calendar-card-pro").contains(type)?"calendar":type;
    }

    private static Set<String> references(JSONObject card) {
        Set<String> ids=new TreeSet<>();
        String entity=card.optString("entity_id");
        if (!entity.isEmpty()) ids.add(entity);
        JSONObject spec=card.optJSONObject("card_config");
        JSONArray list=spec==null?null:spec.optJSONArray("entities");
        if (list!=null) for (int i=0;i<list.length();i++) {
            Object item=list.opt(i);
            String id=item instanceof String?(String) item:item instanceof JSONObject?((JSONObject) item).optString("entity"):"";
            if (!id.isEmpty()) ids.add(id);
        }
        return ids;
    }

    private static String canonical(Object value) throws JSONException {
        if (value instanceof JSONObject) {
            JSONObject object=(JSONObject) value;
            List<String> keys=new ArrayList<>();
            object.keys().forEachRemaining(keys::add);
            Collections.sort(keys);
            StringBuilder out=new StringBuilder("{");
            for (String key:keys) if (!Arrays.asList("name", "title", "icon", "grid_options")
                    .contains(key)) out.append(JSONObject.quote(key)).append(':').append(canonical(object.opt(key))).append(',');
            return out.append('}').toString();
        }
        if (value instanceof JSONArray) {
            StringBuilder out=new StringBuilder("[");
            JSONArray array=(JSONArray) value;
            for (int i=0;i<array.length();i++) out.append(canonical(array.opt(i))).append(',');
            return out.append(']').toString();
        }
        return String.valueOf(value);
    }

    private static int score(Config config, JSONObject c) {
        int score=c.optBoolean("generated")?-10:0;
        if (c.optBoolean("name_override")||c.optBoolean("room_override")) score+=100;
        JSONArray conditions=c.optJSONArray("conditions");
        if (conditions==null||conditions.length()==0) score+=5;
        String room=room(config, c);
        if (!room.isEmpty()&&room.equals(c.optString("room"))) score+=20;
        if (!c.optString("view").equals("_devices")) score+=1;
        return score;
    }

    private static void disposition(Map<String, JSONObject> decisions, JSONObject card, int index, String status, String reason,
            String destination) throws JSONException {
        decisions.put(sourceId(card, index), new JSONObject().put("status", status).put("reason", reason).put("destination", destination));
    }

    private static void include(Plan plan, JSONObject card, String destination) throws JSONException {
        JSONObject copy=copy(card);
        copy.put("home_destination", destination);
        plan.cards.put(copy);
    }

    static Plan build(JSONObject displays, Config config) throws JSONException {
        return build(displays, config, true);
    }

    static Plan build(JSONObject displays, Config config, boolean audit) throws JSONException {
        Plan plan=new Plan();
        JSONArray input=displays.optJSONArray("cards");
        if (input==null) input=new JSONArray();
        Set<String> energyViews=new HashSet<>(), calendars=new HashSet<>(), specials=new HashSet<>();
        Map<String, JSONObject> decisions=new LinkedHashMap<>(), canonicalCards=new LinkedHashMap<>();
        Map<String, Integer> canonicalIndexes=new HashMap<>();
        Map<String, List<Integer>> entityCards=new HashMap<>();
        String firstView="";
        JSONArray views=displays.optJSONArray("views");
        if (views!=null&&views.length()>0) firstView=views.optJSONObject(0).optString("id");
        for (int i=0;i<input.length();i++) {
            JSONObject card=input.optJSONObject(i);
            if (card==null) continue;
            String type=card.optString("native_type");
            if (type.startsWith("energy-")||type.equals("custom:energy-year-offset-selector")
                    ||type.equals("custom:power-flow-card-plus")) energyViews.add(card.optString("view"));
        }
        for (int i=0;i<input.length();i++) {
            JSONObject card=input.optJSONObject(i);
            if (card==null) continue;
            String entity=card.optString("entity_id"), type=card.optString("native_type");
            JSONObject model=config.haEntities().optJSONObject(entity);
            String rid=room(config, card);
            if (model!=null
                    &&(model.optBoolean("hidden")||(model.optBoolean("disabled")||model.optBoolean("removed"))&&!EntitySync.source(model)
                    .equals("knx"))) {
                disposition(decisions, card, i, "hidden", "Hidden, disabled or removed in the local configuration", "");
                continue;
            }
            if (type.equals("custom:navimower-map-card")&&!EntitySync.domain(entity).equals("lawn_mower")) {
                disposition(decisions, card, i, "replaced", "Custom mower maps deferred; original definition retained", "home");
                continue;
            }
            if (CardPolicy.wrapper(type)||navigation(card)) {
                disposition(decisions, card, i, "replaced", "Retired imported layout/navigation; native overview supplies navigation",
                        "home");
                continue;
            }
            if (CardPolicy.template(type)&&!basic(card)) {
                if (command(card)) card=copy(card).put("native_type", "native:action");
                else if (!CardPolicy.note(card.optJSONObject("card_config")).isEmpty()) card=copy(card).put("native_type", "native:note");
                else {
                    disposition(decisions, card, i, "replaced",
                            "Legacy dynamic summary retired; original definition retained for recovery", "home");
                    continue;
                }
            }
            if (basic(card)) {
                if (entity.isEmpty()) {
                    disposition(decisions, card, i, "unused", "No entity or supported native content", "");
                    continue;
                }
                if (model!=null&&!eligible(model)) {
                    disposition(decisions, card, i, "hidden", "Diagnostic or registry-hidden entity remains in device/settings inventory",
                            "");
                    continue;
                }
                String key=entity+":"+card.optString("attribute");
                entityCards.computeIfAbsent(key, k->new ArrayList<>()).add(i);
                JSONObject previous=canonicalCards.get(key);
                if (previous==null||score(config, card)>score(config, previous)) {
                    canonicalCards.put(key, copy(card));
                    canonicalIndexes.put(key, i);
                }
                disposition(decisions, card, i, "duplicate", "Entity is represented by one canonical native card", EntitySync.domain(entity)
                        .equals("calendar")?"calendar":EntitySync.domain(entity)
                        .equals("weather")?"weather":rid.isEmpty()?"unassigned":"room:"+rid);
                continue;
            }
            String destination;
            if (type.startsWith("energy-")||type.equals("custom:energy-year-offset-selector")||type.equals("custom:power-flow-card-plus")
                    ||energyViews.contains(card.optString("view"))&&Arrays.asList("statistic", "statistics-graph", "entities")
                    .contains(type)) destination="energy";
            else if (family(card).equals("calendar")) destination="calendar";
            else if (type.equals("custom:auto-entities")) destination=rid.isEmpty()?"active":"room:"+rid;
            else if (!rid.isEmpty()) destination="room:"+rid;
            else if (Arrays.asList("history-graph", "statistics-graph", "statistic").contains(type)) destination="history";
            else if (command(card)) destination="actions";
            else if (type.startsWith("picture-")||type.contains("vacuum-card")||type.contains("dreame-card")
                    ||type.equals("custom:navimower-map-card")) destination="unassigned";
            else destination="information";
            String key=family(card)
                    .equals("calendar")?"calendar:"+references(card)+":"+canonical(card.opt("conditions")):destination+":"+family(card)+":"+canonical(card.opt("card_config"))+":"+canonical(card.opt("conditions"));
            if (!specials.add(key)) {
                disposition(decisions, card, i, "duplicate", "Equivalent specialist card already retained in the native destination",
                        destination);
                continue;
            }
            include(plan, card, destination);
            disposition(decisions, card, i, "used", "Retained as a native specialist card", destination);
            if (family(card).equals("calendar")) calendars.addAll(references(card));
        }
        Set<String> richEntities=new HashSet<>();
        for (int i=0;i<plan.cards.length();i++) {
            JSONObject widget=plan.cards.optJSONObject(i);
            if (deviceWidget(widget)) richEntities.add(widget.optString("entity_id"));
        }
        List<String> registry=new ArrayList<>();
        config.haEntities().keys().forEachRemaining(registry::add);
        Collections.sort(registry);
        for (String entity:registry) if (eligible(config.haEntities().optJSONObject(entity))&&!canonicalCards.containsKey(entity+":")) {
            JSONObject card=new JSONObject().put("entity_id", entity).put("generated", true)
                    .put("room", config.haEntities().optJSONObject(entity).optString("room")).put("section", EntitySync.category(entity));
            canonicalCards.put(entity+":", card);
        }
        for (Map.Entry<String, JSONObject> entry:canonicalCards.entrySet()) {
            JSONObject selected=entry.getValue();
            String entity=selected.optString("entity_id"), rid=room(config, selected), domain=EntitySync.domain(entity),
                    destination=domain.equals("weather")?"weather":domain.equals("calendar")?"calendar":rid.isEmpty()?"unassigned":"room:"+rid;
            int chosen=canonicalIndexes.getOrDefault(entry.getKey(), -1);
            if (selected.optString("attribute").isEmpty()
                    &&(domain.equals("calendar")&&calendars.contains(entity)||richEntities.contains(entity))) {
                for (int i:entityCards.getOrDefault(entity+":", Collections.emptyList())) {
                    JSONObject source=input.optJSONObject(i);
                    disposition(decisions, source, i, "replaced",
                            domain.equals("calendar")?"Entity is covered by a retained native calendar agenda":"Plain entity tile is covered by a retained native camera/robot card",
                            destination);
                }
                continue;
            }
            JSONArray features=new JSONArray();
            Set<String> seenFeatures=new HashSet<>();
            for (int i:entityCards.getOrDefault(entry.getKey(), Collections.emptyList())) {
                JSONObject card=input.optJSONObject(i);
                JSONArray list=card.optJSONArray("features");
                if (list!=null) for (int j=0;j<list.length();j++) if (seenFeatures.add(canonical(list.opt(j)))) features.put(list.opt(j));
                disposition(decisions, card, i, i==chosen?"used":"duplicate", i==chosen
                        ?"Canonical native entity card; state availability replaces imported display-only conditions":"Duplicate entity presentation replaced by the canonical native entity card",
                        destination);
            }
            if (domain.equals("camera")) {
                LinkedHashMap<String, Object> extras=new LinkedHashMap<>();
                for (int index:entityCards.getOrDefault(entry.getKey(), Collections.emptyList())) {
                    JSONObject spec=input.getJSONObject(index).optJSONObject("card_config");
                    JSONArray rows=spec==null?null:spec.optJSONArray("entities");
                    if (rows!=null) for (int n=0;n<rows.length();n++) {
                        Object row=rows.opt(n);
                        String id=row instanceof String?(String) row:row instanceof JSONObject?((JSONObject) row).optString("entity"):"";
                        if (!id.isEmpty()&&!id.equals(entity)) extras.putIfAbsent(id, row);
                    }
                }
                if (!extras.isEmpty()) {
                    JSONObject spec=selected.optJSONObject("card_config");
                    if (spec==null) {
                        spec=new JSONObject();
                        selected.put("card_config", spec);
                    }
                    spec.put("entities", new JSONArray(extras.values()));
                }
            }
            selected.remove("native_type");
            selected.remove("conditions");
            selected.put("features", features).put("room", rid).put("layout_room", true).put("section", EntitySync.category(entity));
            if (domain.equals("calendar")&&selected.optString("attribute").isEmpty()) {
                selected.put("native_type", "calendar")
                        .put("card_config", new JSONObject().put("type", "calendar").put("entities", new JSONArray().put(entity)));
                calendars.add(entity);
            }
            include(plan, selected, destination);
        }
        if (!audit) return plan;
        Set<String> audited=new HashSet<>();
        JSONArray inventory=displays.optJSONArray("source_inventory");
        if (inventory!=null) for (int i=0;i<inventory.length();i++) {
            JSONObject source=inventory.optJSONObject(i);
            if (source==null) continue;
            String id=source.optString("source_id"), type=source.optString("type");
            JSONObject decision=decisions.get(id);
            if (decision==null) {
                String status=Arrays.asList("grid", "horizontal-stack", "vertical-stack", "heading", "conditional", "area")
                        .contains(type)?"replaced":type.equals("custom:mushroom-template-badge")?"replaced":"unused";
                String reason=status.equals("replaced")?"Replaced by native layout, room tiles and home summaries":"No separate native card remains after import/coalescing; inspect the retained source";
                String ancestor=id;
                while (ancestor.contains("/")) {
                    ancestor=ancestor.substring(0, ancestor.lastIndexOf('/'));
                    JSONObject parent=decisions.get(ancestor);
                    if (parent!=null&&parent.optString("status").equals("used")) {
                        status="replaced";
                        reason="Nested card template is replaced by its retained native parent; dynamic content is preserved";
                        break;
                    }
                }
                String entity=source.optString("entity_id");
                if (!entity.isEmpty()&&canonicalCards.containsKey(entity+":")) {
                    status="duplicate";
                    reason="Covered by the canonical entity controls; no separate imported card is rendered";
                }
                decision=new JSONObject().put("status", status).put("reason", reason)
                        .put("destination", status.equals("replaced")?"home":"");
            }
            JSONObject row=copy(source);
            row.put("status", decision.optString("status")).put("reason", decision.optString("reason"))
                    .put("destination", decision.optString("destination"));
            plan.audit.put(row);
            audited.add(id);
        }
        for (int i=0;i<input.length();i++) {
            JSONObject card=input.optJSONObject(i);
            if (card==null) continue;
            String id=sourceId(card, i);
            if (audited.contains(id)) continue;
            JSONObject decision=decisions.get(id);
            if (decision==null) continue;
            plan.audit.put(new JSONObject().put("source_id", id).put("source_path", card.optString("source_path", "cards/"+i))
                    .put("view", card.optString("view")).put("type", card.optString("native_type", card.optString("card_type", "entity")))
                    .put("name", card.optString("name")).put("entity_id", card.optString("entity_id"))
                    .put("status", decision.optString("status")).put("reason", decision.optString("reason"))
                    .put("destination", decision.optString("destination")));
        }
        return plan;
    }
}
