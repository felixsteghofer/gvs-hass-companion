package org.example.dahoam;

import org.json.*;
import java.util.*;

/**
 * Page badges, owned by the panel. Favoriten keeps its list in panel_cards.badges; Zuhause and each room keep theirs in
 * panel_cards.page_badges under "home" or "room:&lt;room id&gt;". Each list is ordered and holds
 * {"target": "ha:&lt;entity_id&gt;" | "knx:&lt;uid&gt;", "name"?, "tap"?, "icon"?, "show"?}. The name is an optional alias.
 * A KNX target is a local KNX object; an HA entity whose control source is KNX also reads KNX.
 * Optional keys are left out at their default: tap automatic (run scenes, else details), icon automatic, always shown.
 * tap is "details", "none" or a {@link ButtonActions} action the target offers; show "active" hides the badge while it is off.
 */
final class FavoriteBadges {
    static final int MAX=12, MAX_ALIAS=40;
    /** Page keys: Favoriten, Zuhause, or {@link #room(String)}. */
    static final String FAVORITES="favorites", HOME="home";
    private static final java.util.regex.Pattern PAGE=java.util.regex.Pattern.compile("home|room:[^\\s]{1,128}");
    static final List<String> KEYS=Arrays.asList("target", "name", "tap", "icon", "show");
    /** Tap choices besides the automatic default; actions are offered only where the target supports them. */
    static final List<String> TAPS=Arrays.asList("details", "none", "toggle", "on", "off", "open", "close", "stop", "play", "pause",
            "next", "previous", "mute", "activate", "short_action", "long_action");
    /** Icons a badge may use in place of the automatic one, with their editor labels. */
    static final String[] ICONS={"lamp", "power", "devices", "blinds", "climate", "sun", "wind", "door", "shield", "sensor", "scene",
            "battery", "solar", "chart", "calendar", "camera", "music", "robot", "mower", "home", "garage", "garden",
            "kitchen", "bed", "bath", "wash", "person", "cart", "star", "tools", "server"};
    static final String[] ICON_NAMES={"Licht", "Ein/Aus", "Gerät", "Beschattung", "Klima", "Sonne", "Wind", "Tür", "Sicherheit",
            "Sensor", "Szene", "Batterie", "Solar", "Diagramm", "Kalender", "Kamera", "Musik", "Saugroboter", "Mähroboter",
            "Zuhause", "Garage", "Garten", "Küche", "Bett", "Bad", "Wäsche", "Person", "Einkauf", "Stern", "Werkzeug", "Server"};
    private static final java.util.regex.Pattern TARGET=java.util.regex.Pattern
            .compile("ha:[a-z_]+\\.[a-z0-9_]+|knx:[0-9]+\\.[0-9]+");

    private FavoriteBadges() {}

    static String room(String id) {
        return "room:"+id;
    }

    static JSONArray list(Config config) {
        return list(config, FAVORITES);
    }

    /** The badges of one page; an empty list when it has none. */
    static JSONArray list(Config config, String page) {
        JSONObject cards=config.data.optJSONObject("panel_cards");
        JSONObject pages=cards==null?null:cards.optJSONObject("page_badges");
        JSONArray badges=cards==null?null:page.equals(FAVORITES)?cards.optJSONArray("badges"):pages==null?null:pages.optJSONArray(page);
        return badges==null?new JSONArray():badges;
    }

    static boolean contains(JSONArray badges, String target) {
        for (int i=0;i<badges.length();i++) if (target.equals(badges.optJSONObject(i).optString("target"))) return true;
        return false;
    }

    /** A badge entry; a blank alias is left out. */
    static JSONObject item(String target, String alias) throws JSONException {
        JSONObject item=new JSONObject().put("target", target);
        String name=alias==null?"":alias.trim();
        if (!name.isEmpty()) item.put("name", name);
        return item;
    }

    /** Editor and accessibility label of a tap choice; "" is the automatic default. */
    static String tapLabel(String tap) {
        switch (tap) {
            case "": return "Automatisch";
            case "details": return "Details öffnen";
            case "none": return "Nichts";
            case "toggle": return "Ein / Aus umschalten";
            case "on": return "Einschalten";
            case "off": return "Ausschalten";
            case "open": return "Öffnen";
            case "close": return "Schließen";
            case "stop": return "Stopp";
            case "play": return "Wiedergabe starten";
            case "pause": return "Pause";
            case "next": return "Nächster Titel";
            case "previous": return "Vorheriger Titel";
            case "mute": return "Stummschaltung umschalten";
            case "activate": return "Ausführen · mit Bestätigung";
            case "short_action": return "Kurz ausführen · mit Bestätigung";
            case "long_action": return "Lang ausführen · mit Bestätigung";
            default: return tap;
        }
    }

    static String iconLabel(String icon) {
        int i=Arrays.asList(ICONS).indexOf(icon);
        return i<0?"Automatisch":ICON_NAMES[i];
    }

    /** Moves the badge with this target before or after another; false when either is missing or nothing changes. */
    static boolean move(List<JSONObject> badges, String source, String target, boolean after) {
        int from=-1, to=-1;
        for (int i=0;i<badges.size();i++) {
            String t=badges.get(i).optString("target");
            if (t.equals(source)) from=i;
            if (t.equals(target)) to=i;
        }
        if (from<0||to<0||from==to) return false;
        JSONObject moved=badges.remove(from);
        if (from<to) to--;
        badges.add(after?to+1:to, moved);
        return true;
    }

    /** A copy of a badge with one option set; a blank or default value removes it. */
    static JSONObject with(JSONObject badge, String key, String value) throws JSONException {
        JSONObject next=new JSONObject(badge.toString());
        if (value==null||value.isEmpty()) next.remove(key);
        else next.put(key, value);
        return next;
    }

    /**
     * Whether an HA badge counts as active, for "show only while active" and its colour; null where the domain has no
     * on/off notion (plain sensors, scenes), which then always shows and keeps the neutral colour.
     */
    static Boolean haActive(String entity, JSONObject state) {
        if (state==null) return null;
        String domain=entity.substring(0, Math.max(0, entity.indexOf('.'))), value=state.optString("state");
        switch (domain) {
            case "light":
            case "switch":
            case "input_boolean":
            case "fan":
            case "binary_sensor":
            case "automation":
            case "siren":
            case "humidifier":
                return value.equals("on");
            case "cover":
            case "valve":
                return Arrays.asList("open", "opening", "closing").contains(value);
            case "lock":
                return Arrays.asList("unlocked", "open", "opening", "unlocking", "jammed").contains(value);
            case "media_player":
                return value.equals("playing");
            case "climate":
                return !value.isEmpty()&&!value.equals("off");
            case "vacuum":
            case "lawn_mower":
                return Arrays.asList("cleaning", "mowing", "returning").contains(value);
            case "alarm_control_panel":
                return Arrays.asList("triggered", "pending", "arming").contains(value);
            case "person":
            case "device_tracker":
                return value.equals("home");
            default:
                return null;
        }
    }

    /** Local KNX lights and switches are active while their power state is on; other objects have no such notion. */
    static Boolean knxActive(String function, Map<String, String> state) {
        if (!Capabilities.light(function)) return null;
        String power=state.get("a01");
        return power==null?null:power.equals("1");
    }

    /** "show": "active" hides a badge while it is off; a target without an on state always shows. */
    static boolean visible(JSONObject badge, Boolean active) {
        return !"active".equals(badge.optString("show"))||active==null||active;
    }

    /** A copy of the panel_cards section with these badges; an empty list removes the key. */
    static JSONObject withBadges(JSONObject panelCards, JSONArray badges) throws JSONException {
        return withBadges(panelCards, FAVORITES, badges);
    }

    /** A copy of the panel_cards section with this page's badges; an empty list removes the page (and an empty map). */
    static JSONObject withBadges(JSONObject panelCards, String page, JSONArray badges) throws JSONException {
        JSONObject next=JsonTree.copy(panelCards==null?new JSONObject():panelCards);
        if (page.equals(FAVORITES)) {
            if (badges.length()==0) next.remove("badges");
            else next.put("badges", new JSONArray(badges.toString()));
            validate(next.optJSONArray("badges"));
            return next;
        }
        if (!PAGE.matcher(page).matches()) throw new JSONException("Invalid badge page");
        JSONObject pages=next.optJSONObject("page_badges");
        if (pages==null) pages=new JSONObject();
        if (badges.length()==0) pages.remove(page);
        else pages.put(page, new JSONArray(badges.toString()));
        if (pages.length()==0) next.remove("page_badges");
        else next.put("page_badges", pages);
        validatePages(next.opt("page_badges"));
        return next;
    }

    /** A copy without the badges of a removed room; the same object when it had none. */
    static JSONObject withoutRoom(JSONObject panelCards, String roomId) throws JSONException {
        JSONObject pages=panelCards==null?null:panelCards.optJSONObject("page_badges");
        if (pages==null||!pages.has(room(roomId))) return panelCards;
        return withBadges(panelCards, room(roomId), new JSONArray());
    }

    static void validatePages(Object pages) throws JSONException {
        if (pages==null) return;
        if (!(pages instanceof JSONObject)) throw new JSONException("Invalid page badges");
        Iterator<String> keys=((JSONObject) pages).keys();
        while (keys.hasNext()) {
            String key=keys.next();
            if (!PAGE.matcher(key).matches()||!(((JSONObject) pages).opt(key) instanceof JSONArray))
                throw new JSONException("Invalid page badges");
            validate(((JSONObject) pages).getJSONArray(key));
        }
    }

    static void validate(JSONArray badges) throws JSONException {
        if (badges==null) return;
        if (badges.length()>MAX) throw new JSONException("Too many badges");
        Set<String> seen=new HashSet<>();
        for (int i=0;i<badges.length();i++) {
            if (!(badges.opt(i) instanceof JSONObject)) throw new JSONException("Invalid badge");
            JSONObject b=badges.getJSONObject(i);
            Iterator<String> keys=b.keys();
            while (keys.hasNext()) if (!KEYS.contains(keys.next())) throw new JSONException("Invalid badge");
            Object target=b.opt("target");
            if (!(target instanceof String)||!TARGET.matcher((String) target).matches()||!seen.add((String) target))
                throw new JSONException("Invalid/duplicate badge target");
            if (b.has("name")&&(!(b.opt("name") instanceof String)
                    ||b.getString("name").trim().length()>MAX_ALIAS)) throw new JSONException("Invalid badge alias");
            if (b.has("tap")&&!TAPS.contains(b.opt("tap"))) throw new JSONException("Invalid badge tap");
            if (b.has("icon")&&!Arrays.asList(ICONS).contains(b.opt("icon"))) throw new JSONException("Invalid badge icon");
            if (b.has("show")&&!"active".equals(b.opt("show"))) throw new JSONException("Invalid badge visibility");
        }
    }
}
