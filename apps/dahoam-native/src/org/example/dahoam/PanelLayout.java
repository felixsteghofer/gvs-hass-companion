package org.example.dahoam;

import org.json.*;
import java.util.*;

/** Local presentation only. HA registry sync never owns this configuration section. */
final class PanelLayout {
    private static final java.util.regex.Pattern DEVICE_KEY=java.util.regex.Pattern.compile("ha:[a-z_]+\\.[a-z0-9_]+|knx:[0-9]+\\.[0-9]+|card:[0-9a-f]{64}");
    static final String FAVORITES="@favorites", DEVICES="@devices";
    private final JSONObject data;
    private final Set<String> hidden=new HashSet<>();
    PanelLayout(JSONObject data) {
        this.data=data==null?new JSONObject():data;
        JSONArray items=this.data.optJSONArray("hidden");
        if (items!=null) for (int i=0;i<items.length();i++) hidden.add(items.optString(i));
    }

    static String card(JSONObject card) {
        try {
            String stable=RoomLighting.is(card)?"ha-card:"+card.optString("profile_id")+":"+card.optString("id"):card.optString("native_type")+":"+card.optString("view")+":"+card.optString("source_card")+":"+String.valueOf(card.opt("card_config"));
            byte[] bytes=java.security.MessageDigest.getInstance("SHA-256")
                    .digest(stable.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder result=new StringBuilder("card:");
            for (byte b:bytes) result.append(String.format(Locale.ROOT, "%02x", b&255));
            return result.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String entity(String id) {
        return "ha:"+id;
    }

    static String location(boolean floor, String id) {
        return (floor?"floor:":"room:")+id;
    }

    static String knx(String uid) {
        return "knx:"+uid;
    }

    boolean shown(String key) {
        return !hidden.contains(key);
    }

    JSONObject visibility(String key, boolean shown) throws JSONException {
        JSONObject next=JsonTree.copy(data);
        JSONArray hidden=new JSONArray();
        Set<String> seen=new LinkedHashSet<>();
        JSONArray old=next.optJSONArray("hidden");
        if (old!=null) for (int i=0;i<old.length();i++) seen.add(old.optString(i));
        if (shown) seen.remove(key);
        else seen.add(key);
        for (String id:seen) hidden.put(id);
        return next.put("hidden", hidden);
    }

    /** The room's scene layout ({@link RoomScenes#MODES}); rooms that never chose one show a bar. */
    String sceneMode(String room) {
        JSONObject scenes=data.optJSONObject("scenes");
        String mode=scenes==null?"":scenes.optString(room);
        return RoomScenes.MODES.contains(mode)?mode:RoomScenes.BAR;
    }

    JSONObject sceneMode(String room, String mode) throws JSONException {
        if (!RoomScenes.MODES.contains(mode)) throw new JSONException("Invalid scene layout");
        JSONObject next=JsonTree.copy(data);
        JSONObject scenes=next.optJSONObject("scenes");
        if (scenes==null) {
            scenes=new JSONObject();
            next.put("scenes", scenes);
        }
        if (mode.equals(RoomScenes.BAR)) scenes.remove(room);
        else scenes.put(room, mode);
        if (scenes.length()==0) next.remove("scenes");
        return next;
    }

    List<String> order(String room, List<String> defaults) {
        LinkedHashSet<String> available=new LinkedHashSet<>(defaults);
        List<String> result=new ArrayList<>();
        JSONObject rooms=data.optJSONObject("rooms");
        JSONArray saved=rooms==null?null:rooms.optJSONArray(room);
        if (saved!=null) for (int i=0;i<saved.length();i++) if (available.remove(saved.optString(i))) result.add(saved.optString(i));
        result.addAll(available);
        return result;
    }

    JSONObject move(String room, String source, String target, boolean after, List<String> defaults) throws JSONException {
        if (source.equals(target)||!defaults.contains(source)||!defaults.contains(target)) return null;
        // Keep hidden/unavailable identities in the stored order so reconnects and unhide restore them.
        Set<String> known=new LinkedHashSet<>();
        JSONObject rooms=data.optJSONObject("rooms");
        JSONArray saved=rooms==null?null:rooms.optJSONArray(room);
        if (saved!=null) for (int i=0;i<saved.length();i++) known.add(saved.optString(i));
        known.addAll(defaults);
        List<String> all=new ArrayList<>(known);
        all.remove(source);
        all.add(all.indexOf(target)+(after?1:0), source);
        JSONObject next=JsonTree.copy(data);
        JSONObject nextRooms=next.optJSONObject("rooms");
        if (nextRooms==null) {
            nextRooms=new JSONObject();
            next.put("rooms", nextRooms);
        }
        nextRooms.put(room, new JSONArray(all));
        return next;
    }

    static void validate(JSONObject data) throws JSONException {
        if (data==null) return;
        if (data.has("hidden")&&!(data.opt("hidden") instanceof JSONArray)) throw new JSONException("Invalid panel visibility");
        JSONArray hidden=data.optJSONArray("hidden");
        if (hidden!=null) for (int i=0;i<hidden.length();i++) key(hidden.getString(i));
        if (data.has("scenes")&&!(data.opt("scenes") instanceof JSONObject)) throw new JSONException("Invalid scene layouts");
        JSONObject scenes=data.optJSONObject("scenes");
        if (scenes!=null) for (Iterator<String> ids=scenes.keys();ids.hasNext();)
            if (!RoomScenes.MODES.contains(scenes.optString(ids.next()))) throw new JSONException("Invalid scene layout");
        if (data.has("rooms")&&!(data.opt("rooms") instanceof JSONObject)) throw new JSONException("Invalid panel room order");
        JSONObject rooms=data.optJSONObject("rooms");
        if (rooms!=null) {
            Iterator<String> ids=rooms.keys();
            while (ids.hasNext()) {
                JSONArray list=rooms.getJSONArray(ids.next());
                Set<String> seen=new HashSet<>();
                for (int i=0;i<list.length();i++) {
                    String item=list.getString(i);
                    key(item);
                    if (!seen.add(item)) throw new JSONException("Duplicate panel order key");
                }
            }
        }
    }

    private static void key(String key) throws JSONException {
        if (!((key.startsWith("room:")||key.startsWith("floor:"))&&key.length()>key.indexOf(':')+1&&key.length()<1024)
                &&!DEVICE_KEY.matcher(key).matches()) throw new JSONException("Invalid panel identity");
    }
}
