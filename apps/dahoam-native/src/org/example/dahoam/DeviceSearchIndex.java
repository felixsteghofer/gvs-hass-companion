package org.example.dahoam;

import java.util.*;
import org.json.*;

/** Immutable search text built once per configuration, never once per keystroke. */
final class DeviceSearchIndex {
    private static final java.util.regex.Pattern MARKS=java.util.regex.Pattern.compile("\\p{M}+"),
            SEPARATORS=java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+"), SPACE=java.util.regex.Pattern.compile("\\s+");
    private static final class Entry {
        final String name, id, room, all;
        Entry(String name, String id, String room, String alias) {
            this.name=normalize(name);
            this.id=normalize(id);
            this.room=normalize(room);
            all=this.name+" "+this.id+" "+this.room+" "+normalize(alias)+" "+normalize(german(name+" "+room+" "+alias));
        }
    }

    private final SortedMap<String, Entry> text=new TreeMap<>();
    DeviceSearchIndex(Config config, JSONObject objects, Map<String, JSONObject> states) {
        Map<String, String> rooms=new HashMap<>();
        for (int i=0;i<config.rooms().length();i++) {
            JSONObject room=config.rooms().optJSONObject(i);
            rooms.put(room.optString("id"), room.optString("name"));
        }
        Set<String> mapped=new HashSet<>();
        Iterator<String> entities=config.haEntities().keys();
        while (entities.hasNext()) {
            String id=entities.next();
            JSONObject model=config.haEntities().optJSONObject(id);
            String uid=model.optString("knx_uid");
            if (!uid.isEmpty()) mapped.add(uid);
            if (!EntitySync.inSettings(model)) continue;
            JSONObject state=states.get(id), attrs=state==null?null:state.optJSONObject("attributes");
            String name=model.optString("name", attrs==null?id:attrs.optString("friendly_name", id));
            put("ha:"+id, name, id, rooms.getOrDefault(model.optString("room"), "Nicht zugeordnet"), attrs==null?""
                    :attrs.optString("friendly_name"));
        }
        Iterator<String> ids=objects.keys();
        while (ids.hasNext()) {
            String id=ids.next();
            JSONObject meta=KnxChannels.display(config, objects.optJSONObject(id), id), binding=config.binding(id);
            if (mapped.contains(id)||!KnxSlots.visible(meta, binding, false, config.data.optBoolean("show_unnamed_knx"))) continue;
            put("knx:"+id, binding.optString("name", meta.optString("title", "KNX-Gerät "+id)), id,
                    rooms.getOrDefault(binding.optString("room"), "Nicht zugeordnet"), meta.optString("title"));
        }
    }

    private static String german(String value) {
        return value.toLowerCase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
    }

    private static String normalize(String value) {
        String folded=java.text.Normalizer.normalize(value.toLowerCase(Locale.GERMAN).replace("ß", "ss"), java.text.Normalizer.Form.NFD);
        return SEPARATORS.matcher(MARKS.matcher(folded).replaceAll("")).replaceAll(" ").trim();
    }

    private void put(String key, String name, String id, String room, String alias) {
        text.put(key, new Entry(name, id, room, alias));
    }

    private static int rank(Entry entry, String query) {
        if (entry.name.equals(query)||entry.id.equals(query)) return 0;
        if (entry.name.startsWith(query)||entry.id.startsWith(query)) return 1;
        if (entry.name.contains(query)) return 2;
        if (entry.room.equals(query)) return 3;
        return 4;
    }

    List<String> find(String query) {
        String needle=normalize(query);
        List<String> result=new ArrayList<>();
        if (needle.isEmpty()) return new ArrayList<>(text.keySet());
        String[] tokens=SPACE.split(needle);
        for (Map.Entry<String, Entry> entry:text.entrySet()) {
            boolean match=true;
            for (String token:tokens) if (!entry.getValue().all.contains(token)) {
                match=false;
                break;
            }
            if (match) result.add(entry.getKey());
        }
        result.sort(Comparator.<String>comparingInt(key->rank(text.get(key), needle)).thenComparing(key->text.get(key).name)
                .thenComparing(key->key));
        return result;
    }
}
