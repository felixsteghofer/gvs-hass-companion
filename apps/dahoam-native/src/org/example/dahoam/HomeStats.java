package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Home aggregates built off the UI thread; publishing the result requires no registry scan. */
final class HomeStats {
    final Map<String, Integer> rooms=new HashMap<>();
    final Map<String, String> status=new HashMap<>();
    int on, covers, climate;
    static HomeStats build(Config config, Map<String, JSONObject> states, Knx knx) throws Exception {
        HomeStats result=new HomeStats();
        PanelLayout layout=new PanelLayout(config.data.optJSONObject("panel_layout"));
        Set<String> mapped=new HashSet<>();
        Map<String, String> owners=new HashMap<>(), temperature=new HashMap<>(), humidity=new HashMap<>();
        Iterator<String> keys=config.haEntities().keys();
        while (keys.hasNext()) {
            String id=keys.next();
            JSONObject model=config.haEntities().optJSONObject(id);
            String uid=model.optString("knx_uid"), room=model.optString("room"), domain=EntitySync.domain(id);
            if (!uid.isEmpty()) {
                mapped.add(uid);
                owners.put(uid, id);
            }
            if (uid.isEmpty()&&layout.shown(PanelLayout.entity(id))) {
                if (HomeLayout.eligible(model)) {
                    result.rooms.put(room, result.rooms.getOrDefault(room, 0)+1);
                    JSONObject state=states.get(id);
                    if (domain.equals("light")&&state!=null&&state.optString("state").equals("on")) result.on++;
                }
                if (!model.optBoolean("disabled")&&!model.optBoolean("removed")) {
                    if (domain.equals("cover")) result.covers++;
                    if (domain.equals("climate")||domain.equals("fan")) result.climate++;
                }
            }
        }
        for (Map.Entry<String, JSONObject> item:states.entrySet()) {
            String id=item.getKey();
            JSONObject model=config.haEntities().optJSONObject(id);
            String room=model==null?"":model.optString("room");
            JSONObject state=item.getValue(), a=HaCommands.attrs(state);
            if (EntitySync.domain(id).equals("climate")&&a.has("current_temperature")) temperature.put(room,
                    a.optString("current_temperature")+" °C");
            else if (!temperature.containsKey(room)&&a.optString("device_class").equals("temperature")) temperature.put(room,
                    state.optString("state")+" "+a.optString("unit_of_measurement", "°C"));
            if (a.optString("device_class").equals("humidity")) humidity.put(room, state.optString("state")+" %");
        }
        for (Map.Entry<String, String> entry:temperature.entrySet()) result.status.put(entry.getKey(),
                entry.getValue()+(humidity.containsKey(entry.getKey())?" · "+humidity.get(entry.getKey()):""));
        Set<String> shown=knx==null?Collections.emptySet():KnxSlots.shownNames(config);
        if (knx!=null) for (String uid:knx.ids()) {
            JSONObject metadata=knx.metadata(uid), binding=config.binding(uid), display=KnxChannels.display(config, metadata, uid);
            if (!KnxSlots.visible(display, binding, mapped.contains(uid), config.data.optBoolean("show_unnamed_knx"))
                    ||KnxSlots.shadowed(display, binding, mapped.contains(uid), shown)) continue;
            String key=owners.containsKey(uid)?PanelLayout.entity(owners.get(uid)):PanelLayout.knx(uid);
            if (!layout.shown(key)) continue;
            String room=binding.optString("room"), fun=metadata.optString("ofun"), category=Capabilities.category(fun);
            result.rooms.put(room, result.rooms.getOrDefault(room, 0)+1);
            if (Capabilities.light(fun)&&"1".equals(knx.state(uid, "a01"))) result.on++;
            if (category.equals("Beschattung")) result.covers++;
            if (category.equals("Raumklima")) result.climate++;
        }
        return result;
    }
}
