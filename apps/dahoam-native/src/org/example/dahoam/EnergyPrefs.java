package org.example.dahoam;
import org.json.*;
import java.util.*;
/** Explicit local power roles. Never infer topology or substitute energy counters for power. */
final class EnergyPrefs {
    static final List<String> ROLES=Arrays.asList("grid_import", "grid_export", "solar", "home", "battery_charge", "battery_discharge");
    static final String[] LABELS={"Netzbezug", "Netzeinspeisung", "Solarerzeugung", "Hausverbrauch", "Batterie laden", "Batterie entladen"};
    final JSONObject data;
    EnergyPrefs(JSONObject value) {
        data=value==null?new JSONObject():value;
    }

    String entity(String role) {
        JSONObject roles=data.optJSONObject("roles");
        return roles==null?"":roles.optString(role);
    }

    static boolean power(JSONObject state) {
        return Arrays.asList("W", "kW", "MW").contains(HaCommands.attrs(state).optString("unit_of_measurement"));
    }

    static void validate(JSONObject value) throws JSONException {
        if (value==null) return;
        if (!HaCommands.keys(value, "roles")) throw new JSONException("Invalid energy preferences");
        JSONObject roles=value.optJSONObject("roles");
        if (value.has("roles")&&roles==null) throw new JSONException("Invalid energy roles");
        if (roles==null) return;
        Set<String> assigned=new HashSet<>();
        Iterator<String> keys=roles.keys();
        while (keys.hasNext()) {
            String role=keys.next();
            Object raw=roles.get(role);
            if (!ROLES.contains(role)||!(raw instanceof String)) throw new JSONException("Invalid power role");
            String id=(String) raw;
            if (!id.isEmpty()
                    &&(!id.matches("sensor\\.[a-z0-9_]+")||!assigned.add(id))) throw new JSONException("Invalid or duplicate power sensor");
        }
    }

    static List<String> candidates(Config config, Map<String, JSONObject> states) {
        List<String> result=new ArrayList<>();
        for (String id:states.keySet()) {
            JSONObject model=config.haEntities().optJSONObject(id);
            if (id.startsWith("sensor.")&&HomeLayout.eligible(model)&&!EntitySync.source(model).equals("knx")
                    &&power(states.get(id))) result.add(id);
        }
        result.sort(Comparator.comparing(id->config.haEntities().optJSONObject(id).optString("name", id)));
        return result;
    }

    static JSONArray historySources(JSONObject prefs, boolean solar) {
        LinkedHashSet<String> ids=new LinkedHashSet<>();
        JSONArray sources=prefs.optJSONArray("energy_sources");
        if (sources!=null) for (int i=0;i<sources.length();i++) {
            JSONObject source=sources.optJSONObject(i);
            if (source==null) continue;
            if (solar&&source.optString("type").equals("solar")) {
                String id=source.optString("stat_energy_from");
                if (!id.isEmpty()) ids.add(id);
            } else if (!solar&&source.optString("type").equals("grid")) {
                JSONArray flows=source.optJSONArray("flow_from");
                if (flows!=null) for (int n=0;n<flows.length();n++) {
                    JSONObject flow=flows.optJSONObject(n);
                    String id=flow==null?"":flow.optString("stat_energy_from");
                    if (!id.isEmpty()) ids.add(id);
                }
            }
        }
        return new JSONArray(ids);
    }

    static String reading(String id, JSONObject state) {
        if (!SensorPresentation.available(state)) return "Nicht verfügbar";
        if (!power(state)) return "Einheit prüfen · W / kW erwartet";
        double n=ChartData.numeric(state.optString("state"));
        if (!Double.isFinite(n)) return "Kein Messwert";
        return SensorPresentation.value(id, state);
    }
}
