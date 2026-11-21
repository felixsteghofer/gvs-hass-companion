package org.example.dahoam;
import java.util.*;
import org.json.*;
final class DeviceSearchIndexTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() throws Exception {
        Config c=Config.empty();
        c.rooms().put(new JSONObject().put("id", "office").put("name", "Arbeitszimmer").put("floor", ""));
        c.haEntities()
                .put("light.desk", new JSONObject().put("name", "Schreibtisch").put("room", "office").put("source", "knx")
                .put("knx_uid", "1.1"));
        c.haEntities().put("sensor.hidden", new JSONObject().put("name", "Diagnose").put("disabled", true).put("hidden", true));
        JSONObject objects=new JSONObject().put("1.1", new JSONObject().put("title", "Schreibtisch"))
                .put("1.2", new JSONObject().put("title", "Fenster")).put("1.3", new JSONObject().put("title", ""));
        DeviceSearchIndex index=new DeviceSearchIndex(c, objects, Collections.emptyMap());
        check(index.find(" ARBEITSZIMMER ").equals(Arrays.asList("ha:light.desk")),
                "Search matches room and case without relying on live state");
        check(index.find("light.desk").contains("ha:light.desk")&&index.find("fenst").equals(Arrays.asList("knx:1.2")),
                "Entity IDs and partial native names remain searchable");
        check(index.find("").equals(Arrays.asList("ha:light.desk", "ha:sensor.hidden", "knx:1.2")),
                "Stable ordering, settings visibility, mapped duplicate and unnamed-slot rules");
        check(index.find("tisch arbeit").equals(Arrays.asList("ha:light.desk"))&&index.find("ARBEIT tisch")
                .equals(Arrays.asList("ha:light.desk")), "Substrings across name and room match independent of word order");
        c.haEntities().put("light.a", new JSONObject().put("name", "Büro Decke")).put("light.b", new JSONObject().put("name", "Büro"))
                .put("light.c", new JSONObject().put("name", "Im Büro"));
        c.haEntities().put("sensor.retired", new JSONObject().put("name", "Old ghost").put("removed", true).put("favorite", true));
        Map<String, JSONObject> live=new HashMap<>();
        live.put("light.a", new JSONObject("{attributes:{friendly_name:'Ceiling Alias'}}"));
        DeviceSearchIndex smarter=new DeviceSearchIndex(c, objects, live);
        check(smarter.find("büro").equals(Arrays.asList("ha:light.b", "ha:light.a", "ha:light.c")),
                "Exact name first without dropping prefix or substring matches");
        check(smarter.find("buero deck").equals(Arrays.asList("ha:light.a"))&&smarter.find("buro deck")
                .equals(Arrays.asList("ha:light.a")), "Umlaut and transliterated spelling work");
        check(smarter.find("alias").equals(Arrays.asList("ha:light.a"))&&smarter.find("light a").contains("ha:light.a"),
                "Live aliases and separated ID fragments work");
        check(smarter.find("ghost").isEmpty()&&!smarter.find("").contains("ha:sensor.retired")&&c.haEntities()
                .getJSONObject("sensor.retired").optBoolean("favorite"),
                "Retired sync records stay out of settings without deleting saved preferences");
        c.haEntities().getJSONObject("light.desk").put("name", "Changed");
        check(index.find("Schreibtisch").contains("ha:light.desk"), "Index text is detached from later model changes");
        c.data.put("show_unnamed_knx", true);
        check(new DeviceSearchIndex(c, objects, Collections.emptyMap()).find("1.3").equals(Arrays.asList("knx:1.3")),
                "Explicit unnamed slots stay searchable by UID");
    }
}
