package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Capability-selected direct controls; no arbitrary service or raw command binding. */
final class ButtonActions {
    static final class Option {
        final String id, label;
        Option(String id, String label) {
            this.id=id;
            this.label=label;
        }
    }

    static final class Command {
        String service="", key="", value="";
        JSONObject data=new JSONObject();
        RotaryModel.Control control;
        double number;
        boolean confirm;
    }

    static boolean valid(String action) {
        if (Arrays.asList("toggle", "on", "off", "open", "close", "stop", "play", "pause", "next", "previous", "mute", "activate",
                "short_action", "long_action").contains(action)) return true;
        for (String id:RotaryPrefs.ACTIONS) if (action.equals(id+"_up")||action.equals(id+"_down")) return true;
        return false;
    }

    static void option(List<Option> out, String id, String label) {
        out.add(new Option(id, label));
    }

    private static void numeric(List<Option> out, List<RotaryModel.Control> controls) {
        for (RotaryModel.Control c:controls) {
            option(out, c.id+"_up", c.label+" +"+c.display(c.increment));
            option(out, c.id+"_down", c.label+" −"+c.display(c.increment));
        }
    }

    static List<Option> ha(String entity, JSONObject state) {
        List<Option> out=new ArrayList<>();
        String domain=EntitySync.domain(entity);
        JSONObject a=HaCommands.attrs(state);
        if (Arrays.asList("light", "switch", "input_boolean").contains(domain)) {
            option(out, "toggle", "Ein / Aus umschalten");
            option(out, "on", "Einschalten");
            option(out, "off", "Ausschalten");
        }
        if (domain.equals("fan")) {
            if (HaCommands.feature(a, 32)) option(out, "on", "Einschalten");
            if (HaCommands.feature(a, 16)) option(out, "off", "Ausschalten");
        }
        if (domain.equals("cover")) {
            if (HaCommands.feature(a, 1)) option(out, "open", "Öffnen");
            if (HaCommands.feature(a, 2)) option(out, "close", "Schließen");
            if (HaCommands.feature(a, 8)) option(out, "stop", "Stopp");
        }
        if (domain.equals("media_player")) {
            if (HaCommands.feature(a, 16384)) option(out, "play", "Wiedergabe starten");
            if (HaCommands.feature(a, 1)) option(out, "pause", "Pause");
            if (HaCommands.feature(a, 32)) option(out, "next", "Nächster Titel");
            if (HaCommands.feature(a, 16)) option(out, "previous", "Vorheriger Titel");
            if (HaCommands.feature(a, 8)&&a.opt("is_volume_muted") instanceof Boolean) option(out, "mute", "Stummschaltung umschalten");
        }
        if (Arrays.asList("scene", "button", "input_button").contains(domain)) option(out, "activate", "Ausführen · mit Bestätigung");
        numeric(out, RotaryModel.ha(entity, state));
        return out;
    }

    static List<Option> knx(JSONObject meta, Map<String, String> state) {
        List<Option> out=new ArrayList<>();
        String fun=meta.optString("ofun");
        if (Capabilities.light(fun)) {
            option(out, "toggle", "Ein / Aus umschalten");
            option(out, "on", "Einschalten");
            option(out, "off", "Ausschalten");
        }
        if (Capabilities.cover(fun)) {
            option(out, "open", "Öffnen");
            option(out, "stop", "Stopp");
            option(out, "close", "Schließen");
        }
        if (KnxTypes.music(fun)) {
            if (KnxTypes.feature(meta, 2)) {
                option(out, "play", "Wiedergabe starten");
                option(out, "pause", "Pause");
            }
            if (KnxTypes.feature(meta, 4)) {
                option(out, "previous", "Vorheriger Titel");
                option(out, "next", "Nächster Titel");
            }
            if (KnxTypes.feature(meta, 32)&&Arrays.asList("0", "1").contains(state.get("a04"))) option(out, "mute",
                    "Stummschaltung umschalten");
        }
        if (KnxTypes.valueSender(fun)) {
            option(out, "short_action", "Kurz ausführen · mit Bestätigung");
            option(out, "long_action", "Lang ausführen · mit Bestätigung");
        }
        if (fun.equals("44")) option(out, "activate", "Szene ausführen · mit Bestätigung");
        numeric(out, RotaryModel.knx(meta, state));
        return out;
    }

    private static boolean offered(List<Option> options, String id) {
        for (Option option:options) if (option.id.equals(id)) return true;
        return false;
    }

    private static Command numeric(String id, List<RotaryModel.Control> controls) {
        for (RotaryModel.Control control:controls) if (id.equals(control.id+"_up")||id.equals(control.id+"_down")) {
            if (!control.known()) return null;
            Command command=new Command();
            command.control=control;
            command.number=control.adjusted(id.endsWith("_up")?1:-1, 1);
            if (!Double.isFinite(command.number)||Math.abs(command.number-control.value)<.000001) return null;
            return command;
        }
        return null;
    }

    static Command haCommand(String entity, JSONObject state, String action) throws JSONException {
        if (!offered(ha(entity, state), action)||state==null||state.optString("state").equals("unavailable")||state.optString("state")
                .equals("unknown")&&!Arrays.asList("scene", "button", "input_button").contains(EntitySync.domain(entity))) return null;
        Command number=numeric(action, RotaryModel.ha(entity, state));
        if (action.endsWith("_up")||action.endsWith("_down")) return number;
        Command c=new Command();
        switch (action) {
            case "toggle":
                String value=state.optString("state");
                if (!Arrays.asList("on", "off").contains(value)) return null;
                c.service=value.equals("on")?"turn_off":"turn_on";
                break;
            case "on":
                c.service="turn_on";
                break;
            case "off":
                c.service="turn_off";
                break;
            case "open":
                c.service="open_cover";
                break;
            case "close":
                c.service="close_cover";
                break;
            case "stop":
                c.service="stop_cover";
                break;
            case "play":
                c.service="media_play";
                break;
            case "pause":
                c.service="media_pause";
                break;
            case "next":
                c.service="media_next_track";
                break;
            case "previous":
                c.service="media_previous_track";
                break;
            case "mute":
                c.service="volume_mute";
                c.data.put("is_volume_muted", !HaCommands.attrs(state).optBoolean("is_volume_muted"));
                break;
            case "activate":
                c.service=EntitySync.domain(entity).equals("scene")?"turn_on":"press";
                c.confirm=true;
                break;
            default:
                return null;
        }
        return c;
    }

    static Command knxCommand(JSONObject meta, Map<String, String> state, String action) {
        if (!offered(knx(meta, state), action)) return null;
        Command number=numeric(action, RotaryModel.knx(meta, state));
        if (action.endsWith("_up")||action.endsWith("_down")) return number;
        Command c=new Command();
        if (KnxTypes.music(meta.optString("ofun"))) {
            switch (action) {
                case "play":
                    c.key="c02";
                    c.value="1";
                    break;
                case "pause":
                    c.key="c02";
                    c.value="0";
                    break;
                case "previous":
                    c.key="c03";
                    c.value="0";
                    break;
                case "next":
                    c.key="c03";
                    c.value="1";
                    break;
                case "mute":
                    c.key="c06";
                    c.value="1".equals(state.get("a04"))?"0":"1";
                    break;
                default:
                    return null;
            }
            return KnxTypes.allowed(meta, c.key, c.value)?c:null;
        }
        if (KnxTypes.valueSender(meta.optString("ofun"))) {
            c.key="c02";
            c.value=action.equals("short_action")?"1":"2";
            c.confirm=true;
            return c;
        }
        switch (action) {
            case "toggle":
                String power=state.get("a01");
                if (!Arrays.asList("0", "1").contains(power)) return null;
                c.key="c01";
                c.value=power.equals("1")?"0":"1";
                break;
            case "on":
                c.key="c01";
                c.value="1";
                break;
            case "off":
                c.key="c01";
                c.value="0";
                break;
            case "open":
                c.key=CoverCommands.key(meta.optString("ofun"), "open");
                c.value=CoverCommands.value(meta.optString("ofun"), "open");
                break;
            case "stop":
                c.key="c02";
                c.value="33";
                break;
            case "close":
                c.key=CoverCommands.key(meta.optString("ofun"), "close");
                c.value=CoverCommands.value(meta.optString("ofun"), "close");
                break;
            case "activate":
                c.key="c02";
                c.value="1";
                c.confirm=true;
                break;
            default:
                return null;
        }
        return c;
    }
}
