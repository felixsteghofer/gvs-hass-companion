package org.example.dahoam;

import java.time.*;
import org.json.*;

/** Current conditions and daily forecast formatting for the idle display. */
final class AmbientWeather {
    static String current(String entity, JSONObject state, String systemUnit) {
        if (state==null||!entity.startsWith("weather.")||!entity.equals(state.optString("entity_id"))) return "";
        String raw=state.optString("state");
        if (state.isNull("state")||raw.isEmpty()||raw.equals("unknown")||raw.equals("unavailable")) return "";
        JSONObject attrs=HaCommands.attrs(state);
        double value=attrs.optDouble("temperature",Double.NaN);
        String unit=attrs.isNull("temperature_unit")?"":attrs.optString("temperature_unit").trim();
        if (unit.isEmpty()) unit=systemUnit;
        String temperature=Double.isFinite(value)&&("°C".equals(unit)||"°F".equals(unit))
                ?SensorPresentation.decimal(value,1)+" "+unit:"";
        String label=condition(raw);
        if (temperature.isEmpty()) return label;
        return label.isEmpty()?temperature:label+"  ·  "+temperature;
    }

    static JSONObject dailyQuery(String entity) throws JSONException {
        return new JSONObject().put("type","call_service").put("domain","weather").put("service","get_forecasts")
                .put("target",new JSONObject().put("entity_id",entity))
                .put("service_data",new JSONObject().put("type","daily")).put("return_response",true);
    }

    private static LocalDate localDate(String timestamp, ZoneId zone) {
        try {
            if (timestamp.length()==10) return LocalDate.parse(timestamp);
            return OffsetDateTime.parse(timestamp).atZoneSameInstant(zone).toLocalDate();
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    /** Providers may start with today or tomorrow. Never infer the day from the array index. */
    static String forecast(Object result, String entity, LocalDate target, ZoneId zone, String unit) {
        JSONObject response=result instanceof JSONObject?((JSONObject)result).optJSONObject("response"):null;
        JSONObject source=response==null?null:response.optJSONObject(entity);
        JSONArray days=source==null?null:source.optJSONArray("forecast");
        for (int i=0;days!=null&&i<days.length();i++) {
            JSONObject day=days.optJSONObject(i);
            if (day==null||!target.equals(localDate(day.optString("datetime"),zone))) continue;
            String label=condition(day.optString("condition"));
            double high=day.optDouble("temperature",Double.NaN), low=day.optDouble("templow",Double.NaN);
            if (!Double.isFinite(high)||!("°C".equals(unit)||"°F".equals(unit))) return label;
            String range=Double.isFinite(low)?SensorPresentation.decimal(low,0)+" bis ":"bis ";
            range+=SensorPresentation.decimal(high,0)+" "+unit;
            return label.isEmpty()?range:label+"  ·  "+range;
        }
        return "";
    }

    private static String condition(String raw) {
        switch (raw) {
            case "hail": return "Hagel";
            case "lightning": return "Gewitter";
            case "lightning-rainy": return "Gewitter mit Regen";
            case "snowy-rainy": return "Schneeregen";
            case "windy-variant": return "Windig und bewölkt";
            case "exceptional": return "Außergewöhnliches Wetter";
            default:
                String label=StateLabels.display(raw);
                return label.equals(raw)?"":label;
        }
    }
}
