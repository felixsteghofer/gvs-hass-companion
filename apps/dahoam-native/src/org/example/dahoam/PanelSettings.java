package org.example.dahoam;
import org.json.*;
import java.util.*;

/**
 * Panel-local settings mirrored to Home Assistant. The panel stays the owner: it reports
 * these values and applies changes requested by HA through the same validators as its own
 * settings screens. Only this fixed, enumerated set is ever read or written.
 */
final class PanelSettings {
    static final class Key {
        final String id, section, field, type;
        final Object fallback;
        Key(String id, String section, String field, String type, Object fallback) {
            this.id=id;
            this.section=section;
            this.field=field;
            this.type=type;
            this.fallback=fallback;
        }
    }

    /** Layout scale in percent. The S7 is about 224 dpi but reports 160, so at 100 % every dp is ~30 % too small. */
    static final int[] SCALES={100, 115, 125, 140};
    static final int DEFAULT_SCALE=125;

    static boolean validScale(int value) {
        for (int s:SCALES) if (s==value) return true;
        return false;
    }

    static final List<Key> KEYS=Arrays.asList(
            new Key("display.screensaver", "display", "screensaver", "bool", false),
            new Key("display.holiday_christmas", "display", AmbientHoliday.CHRISTMAS.field, "bool", true),
            new Key("display.holiday_new_year_eve", "display", AmbientHoliday.NEW_YEAR_EVE.field, "bool", true),
            new Key("display.holiday_new_year", "display", AmbientHoliday.NEW_YEAR.field, "bool", true),
            new Key("display.holiday_easter", "display", AmbientHoliday.EASTER.field, "bool", true),
            new Key("display.timeout_seconds", "display", "timeout_seconds", "int", 0),
            new Key("display.wake_on_approach", "display", "wake_on_approach", "bool", true),
            new Key("display.sensitivity", "display", "sensitivity", "string", "normal"),
            new Key("appearance.dark_mode", "appearance", "dark_mode", "bool", false),
            new Key("appearance.ui_scale", "appearance", "ui_scale", "int", DEFAULT_SCALE),
            new Key("rotary.reverse", "rotary", "reverse", "bool", false),
            new Key("rotary.counts_per_step", "rotary", "counts_per_step", "int", 1),
            new Key("rotary.step_multiplier", "rotary", "step_multiplier", "int", 1),
            new Key("lighting.indicators", "lighting", "indicators", "bool", false),
            new Key("lighting.ambient", "lighting", "ambient", "bool", false),
            new Key("lighting.follow_state", "lighting", "follow_state", "bool", true),
            new Key("lighting.night", "lighting", "night", "bool", true),
            new Key("lighting.brightness", "lighting", "brightness", "int", 20),
            new Key("lighting.night_brightness", "lighting", "night_brightness", "int", 5),
            new Key("lighting.standby_brightness", "lighting", "standby_brightness", "int", 2),
            new Key("lighting.night_start", "lighting", "night_start", "int", 22),
            new Key("lighting.night_end", "lighting", "night_end", "int", 7));

    static Key key(String id) {
        for (Key k:KEYS) if (k.id.equals(id)) return k;
        return null;
    }

    /** Current values, with each section's own defaults for unset fields. */
    static JSONObject snapshot(Config config, boolean dark) throws JSONException {
        return snapshot(config, dark, DEFAULT_SCALE);
    }

    static JSONObject snapshot(Config config, boolean dark, int scale) throws JSONException {
        JSONObject out=new JSONObject();
        for (Key k:KEYS) {
            if (k.section.equals("appearance")) {
                out.put(k.id, k.field.equals("dark_mode")?(Object) dark:(Object) scale);
                continue;
            }
            JSONObject section=config.data.optJSONObject(k.section);
            Object value=section==null?null:section.opt(k.field);
            out.put(k.id, value==null?k.fallback:value);
        }
        return out;
    }

    /** Result of applying HA's requested changes: new section objects and the theme, if changed. */
    static final class Change {
        final Map<String, JSONObject> sections=new LinkedHashMap<>();
        Boolean dark;
        Integer scale;
        final List<String> rejected=new ArrayList<>();
        boolean empty() {
            return sections.isEmpty()&&dark==null&&scale==null;
        }
    }

    /**
     * Validate requested values per key and per section (with the section's own validator).
     * Unknown keys or invalid values are rejected individually; a section that fails as a
     * whole keeps its current value. Unchanged values produce no change.
     */
    static Change apply(Config config, boolean dark, JSONObject desired) throws JSONException {
        return apply(config, dark, DEFAULT_SCALE, desired);
    }

    static Change apply(Config config, boolean dark, int scale, JSONObject desired) throws JSONException {
        Change change=new Change();
        if (desired==null) return change;
        Map<String, JSONObject> drafts=new LinkedHashMap<>();
        Map<String, List<String>> keysBySection=new HashMap<>();
        Iterator<String> ids=desired.keys();
        while (ids.hasNext()) {
            String id=ids.next();
            Key k=key(id);
            Object value=desired.opt(id);
            if (k==null||!typeOk(k, value)) {
                change.rejected.add(id);
                continue;
            }
            if (k.field.equals("dark_mode")) {
                if ((Boolean) value!=dark) change.dark=(Boolean) value;
                continue;
            }
            if (k.field.equals("ui_scale")) {
                int requested=((Number) value).intValue();
                if (!validScale(requested)) change.rejected.add(id);
                else if (requested!=scale) change.scale=requested;
                continue;
            }
            JSONObject draft=drafts.get(k.section);
            if (draft==null) {
                JSONObject current=config.data.optJSONObject(k.section);
                draft=current==null?new JSONObject():new JSONObject(current.toString());
                drafts.put(k.section, draft);
            }
            Object before=draft.has(k.field)?draft.opt(k.field):k.fallback;
            if (!same(before, value)) {
                draft.put(k.field, k.type.equals("int")?(Object) ((Number) value).intValue():value);
                keysBySection.computeIfAbsent(k.section, s->new ArrayList<>()).add(id);
            }
        }
        for (Map.Entry<String, JSONObject> entry:drafts.entrySet()) {
            List<String> changed=keysBySection.get(entry.getKey());
            if (changed==null) continue;
            try {
                validate(entry.getKey(), entry.getValue());
                change.sections.put(entry.getKey(), entry.getValue());
            } catch (JSONException invalid) {
                change.rejected.addAll(changed);
            }
        }
        return change;
    }

    static void validate(String section, JSONObject value) throws JSONException {
        if (section.equals("display")) DisplayPrefs.validate(value);
        else if (section.equals("rotary")) RotaryPrefs.validate(value);
        else if (section.equals("lighting")) LightingPrefs.validate(value);
        else throw new JSONException("Unknown settings section");
    }

    private static boolean typeOk(Key k, Object value) {
        if (k.type.equals("bool")) return value instanceof Boolean;
        if (k.type.equals("string")) return value instanceof String&&((String) value).length()<=32;
        if (!(value instanceof Number)) return false;
        double n=((Number) value).doubleValue();
        return Double.isFinite(n)&&n==Math.rint(n)&&Math.abs(n)<=100000;
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Number&&b instanceof Number) return ((Number) a).doubleValue()==((Number) b).doubleValue();
        return Objects.equals(a, b);
    }
}
