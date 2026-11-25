package org.example.dahoam;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
final class SensorPresentation {
    static boolean available(JSONObject state) {
        return state!=null&&!Arrays.asList("unknown", "unavailable", "").contains(state.optString("state"));
    }

    static String decimal(double value, int precision) {
        if (!Double.isFinite(value)) return "—";
        return java.math.BigDecimal.valueOf(value).setScale(Math.max(0, Math.min(4, precision)), java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** Calendar-style sensors (e.g. the next waste collection) carry text in ``summary`` and ``label``; null otherwise. */
    static String[] event(JSONObject state) {
        JSONObject a=HaCommands.attrs(state);
        String summary=a.optString("summary").trim(), label=a.optString("label").trim();
        return summary.isEmpty()||label.isEmpty()?null:new String[]{summary, label};
    }

    /** ``start_time`` of such an event as "Sonntag, 30. November", or "" when absent or unreadable. */
    static String eventDay(JSONObject state) {
        String start=HaCommands.attrs(state).optString("start_time");
        try {
            return LocalDate.parse(start.length()>=10?start.substring(0, 10):start)
                    .format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN));
        } catch (Exception unreadable) {
            return "";
        }
    }

    /**
     * Favoriten badge text: an event sensor's "summary · label", the name alone for scenes, scripts and buttons
     * (their state is only the last run time), otherwise "name · value".
     */
    static String badge(String entity, String name, JSONObject state) {
        String[] event=event(state);
        if (event!=null) return event[0]+" · "+event[1];
        String domain=EntitySync.domain(entity);
        if (Arrays.asList("scene", "script", "button", "input_button").contains(domain)) return name;
        return name+" · "+(domain.equals("sensor")||domain.equals("binary_sensor")?value(entity, state):StateLabels.display(state.optString("state")));
    }

    static String value(String entity, JSONObject state) {
        if (!available(state)) return state==null?"Nicht verfügbar":StateLabels.display(state.optString("state"));
        JSONObject a=HaCommands.attrs(state);
        String raw=state.optString("state"), kind=a.optString("device_class");
        if (EntitySync.domain(entity).equals("binary_sensor")) {
            if (!Arrays.asList("on", "off").contains(raw)) return StateLabels.display(raw);
            boolean on=raw.equals("on");
            switch (kind) {
                case "door":
                case "garage_door":
                case "window":
                case "opening":
                    return on?"Geöffnet":"Geschlossen";
                case "motion":
                case "moving":
                    return on?"Bewegung erkannt":"Keine Bewegung";
                case "occupancy":
                case "presence":
                    return on?"Anwesend":"Abwesend";
                case "connectivity":
                    return on?"Verbunden":"Getrennt";
                case "plug":
                    return on?"Eingesteckt":"Ausgesteckt";
                case "battery":
                    return on?"Batterie niedrig":"Batterie in Ordnung";
                case "problem":
                case "smoke":
                case "gas":
                case "moisture":
                case "safety":
                case "tamper":
                    return on?"Warnung":"In Ordnung";
                case "running":
                    return on?"Läuft":"Gestoppt";
                default:
                    return StateLabels.display(raw);
            }
        }
        if (kind.equals("timestamp")) {
            try {
                return OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm", Locale.GERMAN));
            } catch (Exception ignored) {
                return raw;
            }
        }
        double n=ChartData.numeric(raw);
        String value=Double.isFinite(n)?decimal(n, a.optInt("suggested_display_precision", 2)):StateLabels.display(raw);
        String unit=a.optString("unit_of_measurement");
        return value+(unit.isEmpty()?"":" "+unit);
    }

    static String updated(JSONObject state) {
        if (state==null||state.optString("last_updated").isEmpty()) return "Aktualisierungszeit nicht gemeldet";
        try {
            return "Aktualisiert · "+OffsetDateTime.parse(state.optString("last_updated")).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd.MM. · HH:mm:ss", Locale.GERMAN));
        } catch (Exception invalid) {
            return "Aktualisierungszeit nicht lesbar";
        }
    }
}
