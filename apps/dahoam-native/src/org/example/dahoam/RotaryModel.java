package org.example.dahoam;
import org.json.*;
import java.util.*;

/** Pure capability/range model shared by real rotary frames and AVD inputs. */
final class RotaryModel {
    static final class Accumulator {
        private int remainder, turns;
        boolean add(int delta, int counts, boolean reverse) {
            if (!Arrays.asList(1, 2, 4, 8).contains(counts)) throw new IllegalArgumentException("Rotary counts");
            remainder+=Math.max(-10000, Math.min(10000, delta))*(reverse?-1:1);
            int steps=remainder/counts;
            remainder%=counts;
            turns=Math.max(-20, Math.min(20, turns+Math.max(-20, Math.min(20, steps))));
            return steps!=0;
        }

        int drain() {
            int result=turns;
            turns=0;
            return result;
        }

        void clear() {
            remainder=turns=0;
        }
    }

    static final class Control {
        final String id, label, service, key, unit;
        final double value, min, max, step, increment;
        final boolean integer;
        boolean reverseWire;
        double wireScale=1;
        Control(String id, String label, String service, String key, String unit, double value, double min, double max, double step,
                double increment, boolean integer) {
            this.id=id;
            this.label=label;
            this.service=service;
            this.key=key;
            this.unit=unit;
            this.value=value;
            this.min=min;
            this.max=max;
            this.step=step;
            this.increment=increment;
            this.integer=integer;
        }

        boolean known() {
            return Double.isFinite(value)&&Double.isFinite(min)&&Double.isFinite(max)&&Double.isFinite(step)&&Double.isFinite(increment)
                    &&max>min&&step>0&&increment>0&&value>=min&&value<=max;
        }

        double adjusted(int turns, int multiplier) {
            if (!known()||!Arrays.asList(1, 2, 5).contains(multiplier)) return Double.NaN;
            double ceiling=min+Math.floor((max-min)/step+1e-7)*step;
            double result=min+Math.round((value+turns*increment*multiplier-min)/step)*step;
            return Math.max(min, Math.min(ceiling, Math.rint(result*1000000)/1000000));
        }

        Object payload(double n) {
            if (integer) return Long.valueOf(Math.round(n));
            return Double.valueOf(n);
        }

        String wire(double n) {
            if (reverseWire) n=100-n;
            n*=wireScale;
            return integer||wireScale!=1?Long.toString(Math.round(n)):String.format(Locale.ROOT, "%.1f", n);
        }

        String display(double n) {
            if (id.equals("volume")) return Math.round(n*100)+" %";
            return (Math.abs(n-Math.rint(n))<.000001?Long.toString(Math.round(n)):String.format(Locale.GERMANY, "%.2f", n))+unit;
        }

        String signature() {
            return id+":"+service+":"+key+":"+min+":"+max+":"+step+":"+increment+":"+reverseWire+":"+wireScale;
        }
    }

    /** Stable defaults independent of entity identity and control-list ordering. Explicit choices never fall back. */
    static Control select(List<Control> controls, String action) {
        if (action.equals("none")||action.equals("general")) return null;
        if (!action.equals("auto")) {
            for (Control control:controls) if (control.id.equals(action)) return control;
            return null;
        }
        for (String preferred:Arrays.asList("volume", "brightness", "temperature", "position", "percentage", "value", "tilt",
                "white")) for (Control control:controls) if (control.id.equals(preferred)) return control;
        return null;
    }

    static int delta(Protocol.Frame frame) {
        if (!frame.command.equals("octrl")||!"4.1".equals(frame.values.get("uid"))||!"4".equals(frame.values.get("ofun"))) return 0;
        boolean cw=frame.values.containsKey("a01"), ccw=frame.values.containsKey("a02");
        if (cw==ccw) return 0;
        try {
            int n=Integer.parseInt(frame.values.get(cw?"a01":"a02"));
            return n<1||n>10000?0:cw?n:-n;
        } catch (Exception ignored) {
            return 0;
        }
    }

    static List<Control> ha(String entity, JSONObject state) {
        List<Control> controls=new ArrayList<>();
        JSONObject a=HaCommands.attrs(state);
        String domain=EntitySync.domain(entity);
        if (domain.equals("light")) {
            if (HaCommands.dimmable(a)) controls.add(new Control("brightness", "Helligkeit", "turn_on", "brightness_pct", " %", state!=null
                    &&state.optString("state").equals("off")?0:a.optDouble("brightness", Double.NaN)*100/255, 0, 100, 1, 5, true));
            if (HaCommands.has(a, "supported_color_modes", "color_temp")) controls.add(new Control("white", "Weißton", "turn_on",
                    "color_temp_kelvin", " K", a.optDouble("color_temp_kelvin", Double.NaN), a.optDouble("min_color_temp_kelvin", 2000),
                    a.optDouble("max_color_temp_kelvin", 6500), 1, 100, true));
        }
        if (domain.equals("cover")) {
            if (HaCommands.feature(a, 4)) controls.add(new Control("position", "Öffnung", "set_cover_position", "position", " %",
                    a.optDouble("current_position", Double.NaN), 0, 100, 1, 5, true));
            if (HaCommands.feature(a, 128)) controls.add(new Control("tilt", "Lamellen", "set_cover_tilt_position", "tilt_position", " %",
                    a.optDouble("current_tilt_position", Double.NaN), 0, 100, 1, 5, true));
        }
        if (domain.equals("climate")&&HaCommands.feature(a, 1)&&!ClimateModel.isRange(state)) {
            double step=a.optDouble("target_temp_step", .5);
            controls.add(new Control("temperature", "Solltemperatur", "set_temperature", "temperature",
                    a.optString("temperature_unit", "°"), a.optDouble("temperature", Double.NaN), a.optDouble("min_temp", 7),
                    a.optDouble("max_temp", 35), step, step, false));
        }
        if (domain.equals("media_player")
                &&HaCommands.feature(a, 4)) controls.add(new Control("volume", "Lautstärke", "volume_set", "volume_level", "",
                a.optDouble("volume_level", Double.NaN), 0, 1, .01, .01, false));
        if (domain.equals("fan")&&HaCommands.feature(a, 1)) {
            double step=a.optDouble("percentage_step", 1);
            controls.add(new Control("percentage", "Geschwindigkeit", "set_percentage", "percentage", " %",
                    a.optDouble("percentage", Double.NaN), 0, 100, step, Math.max(5, step), false));
        }
        if (Arrays.asList("number", "input_number").contains(domain)) {
            double value;
            try {
                value=Double.parseDouble(state.optString("state"));
            } catch (Exception error) {
                value=Double.NaN;
            }
            double step=a.optDouble("step", 1);
            controls.add(new Control("value", "Wert", "set_value", "value", a.optString("unit_of_measurement"), value,
                    a.optDouble("min", 0), a.optDouble("max", 100), step, step, false));
        }
        return controls;
    }

    private static double number(Map<String, String> state, String key) {
        try {
            return Double.parseDouble(state.get(key));
        } catch (Exception ignored) {
            return Double.NaN;
        }
    }

    static List<Control> knx(JSONObject meta, Map<String, String> state) {
        List<Control> c=new ArrayList<>();
        String fun=meta.optString("ofun");
        if (Capabilities.brightness(fun)) c.add(new Control("brightness", "Helligkeit", "", "c03", " %", number(state, "a02"),
                Capabilities.min(meta, "c03"), Capabilities.max(meta, "c03"), 1, 5, true));
        if (fun.equals("9")) c.add(new Control("white", "Farbtemperatur", "", "c04", "", number(state, "a04"),
                Capabilities.min(meta, "c04"), Capabilities.max(meta, "c04"), Math.max(1, Capabilities.number(meta, "ocfg", 100)),
                Math.max(1, Capabilities.number(meta, "ocfg", 100)), true));
        if (CoverCommands.position(fun)) {
            Control control=new Control("position", "Öffnung", "", "c03", " %", CoverCommands.opening(number(state, "a02")), 0, 100, 1, 5,
                    true);
            control.reverseWire=true;
            c.add(control);
        }
        if (fun.equals("14")) {
            Control control=new Control("tilt", "Lamellen", "", "c04", " %", CoverCommands.opening(number(state, "a03")), 0, 100, 1, 5,
                    true);
            control.reverseWire=true;
            c.add(control);
        }
        if (KnxTypes.music(fun)&&KnxTypes.feature(meta, 16)&&KnxTypes.volumeBounds(meta)) {
            Double raw=KnxTypes.volume(meta, state);
            Control volume=new Control("volume", "Lautstärke", "", "c05", "", raw==null?Double.NaN:raw/100, KnxTypes.minimum(meta)/100.0,
                    KnxTypes.maximum(meta)/100.0, .01, .01, false);
            volume.wireScale=100;
            c.add(volume);
        }
        int bits=(int) Capabilities.number(meta, "ocfg", 0);
        if (fun.equals("19")&&(bits&16384)!=0) {
            double value=number(state, "a02"), step=(bits&32768)!=0?1:.5;
            c.add(new Control("temperature", "Solltemperatur", "", "c03", "", value==100?Double.NaN:value, Capabilities.min(meta, "c03"),
                    Capabilities.max(meta, "c03"), step, step, false));
        }
        return c;
    }
}
