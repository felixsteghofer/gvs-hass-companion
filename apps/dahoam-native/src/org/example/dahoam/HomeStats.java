package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Home aggregates built off the UI thread; publishing the result requires no registry scan. */
final class HomeStats {
    private static final List<String> OPENINGS=Arrays.asList("window", "door", "opening", "garage_door");
    final Map<String, Integer> rooms=new HashMap<>(), lightsOn=new HashMap<>(), openings=new HashMap<>();
    final Map<String, String> status=new HashMap<>();
    /** Lights on; covers and climate devices; covers reporting open/closed and those open; climate readings. */
    int on, covers, climate, coversKnown, coversOpen, heating, temperatures;
    double temperatureSum;

    double averageTemperature() {
        return temperatures==0?Double.NaN:temperatureSum/temperatures;
    }

    private static void add(Map<String, Integer> map, String room) {
        map.put(room, map.getOrDefault(room, 0)+1);
    }

    private static double number(Object value) {
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception invalid) {
            return Double.NaN;
        }
    }

    private void cover(double opening, String state) {
        if (Double.isFinite(opening)) {
            coversKnown++;
            if (opening>0.5) coversOpen++;
        } else if (Arrays.asList("open", "opening", "closing").contains(state)) {
            coversKnown++;
            coversOpen++;
        } else if (state.equals("closed")) coversKnown++;
    }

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
                JSONObject state=states.get(id), a=HaCommands.attrs(state);
                String raw=state==null?"":state.optString("state");
                if (HomeLayout.eligible(model)) {
                    add(result.rooms, room);
                    if (domain.equals("light")&&raw.equals("on")) {
                        result.on++;
                        add(result.lightsOn, room);
                    }
                    if (domain.equals("binary_sensor")&&raw.equals("on")&&OPENINGS.contains(a.optString("device_class"))) add(result.openings,
                            room);
                    if (domain.equals("cover")) result.cover(a.optDouble("current_position", Double.NaN), raw);
                    if (domain.equals("climate")&&SensorPresentation.available(state)) {
                        double now=a.optDouble("current_temperature", Double.NaN);
                        if (Double.isFinite(now)) {
                            result.temperatureSum+=now;
                            result.temperatures++;
                        }
                        if (a.optString("hvac_action").equals("heating")) result.heating++;
                    }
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
                    SensorPresentation.decimal(a.optDouble("current_temperature", Double.NaN), 1)+" °C");
            else if (!temperature.containsKey(room)&&a.optString("device_class").equals("temperature")&&Double.isFinite(number(state.opt("state"))))
                temperature.put(room, SensorPresentation.decimal(number(state.opt("state")), 1)+" "+a.optString("unit_of_measurement", "°C"));
            if (a.optString("device_class").equals("humidity")&&Double.isFinite(number(state.opt("state")))) humidity.put(room,
                    SensorPresentation.decimal(number(state.opt("state")), 0)+" %");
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
            add(result.rooms, room);
            if (Capabilities.light(fun)&&"1".equals(knx.state(uid, "a01"))) {
                result.on++;
                add(result.lightsOn, room);
            }
            if (category.equals("Beschattung")) {
                result.covers++;
                double opening;
                try {
                    opening=CoverCommands.opening(Double.parseDouble(knx.state(uid, "a02")));
                } catch (Exception unknown) {
                    opening=Double.NaN;
                }
                result.cover(opening, "");
            }
            if (category.equals("Raumklima")) result.climate++;
        }
        return result;
    }
}
