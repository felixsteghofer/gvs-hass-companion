package org.example.dahoam;

import org.json.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Typed local module presentation. Wire values are module commands, not raw KNX DPT bytes. */
final class KnxTypes {
    static final class Reading {
        final String key, label, value, unit;
        Reading(String key, String label, String value, String unit) {
            this.key=key;
            this.label=label;
            this.value=value;
            this.unit=unit;
        }

        String display() {
            return value==null?"Unbekannt":value+(unit.isEmpty()?"":" "+unit);
        }
    }

    static final class Action {
        final String key, value, label;
        final boolean confirm;
        Action(String key, String value, String label, boolean confirm) {
            this.key=key;
            this.value=value;
            this.label=label;
            this.confirm=confirm;
        }
    }

    static boolean music(String f) {
        return Arrays.asList("25", "26", "27", "28", "29").contains(f);
    }

    static boolean energy(String f) {
        return Arrays.asList("30", "31", "32").contains(f);
    }

    static boolean environment(String f) {
        return Arrays.asList("33", "34", "35", "36", "37", "38", "39", "40", "41").contains(f);
    }

    static boolean sensor(String f) {
        return energy(f)||environment(f)||f.equals("42");
    }

    static boolean valueSender(String f) {
        return f.equals("43");
    }

    static boolean supported(String f) {
        return music(f)||sensor(f)||valueSender(f);
    }

    static String category(String f) {
        return music(f)?"Medien":energy(f)?"Energie":sensor(f)?"Sensoren":valueSender(f)?"Aktionen":"Weitere";
    }

    static int bits(JSONObject meta) {
        double bits=Capabilities.number(meta, "ocfg", 0);
        return bits>=0&&bits<=Integer.MAX_VALUE&&bits==Math.rint(bits)?(int) bits:0;
    }

    static boolean feature(JSONObject meta, int flag) {
        return (bits(meta)&flag)!=0;
    }

    static int minimum(JSONObject meta) {
        return volumeBound(meta, "ospmin", 0);
    }

    static int maximum(JSONObject meta) {
        return volumeBound(meta, "ospmax", 100);
    }

    private static int volumeBound(JSONObject meta, String key, int fallback) {
        if (!meta.has(key)) return fallback;
        Double n=number(meta.optString(key));
        return n!=null&&n>=0&&n<=100&&n==Math.rint(n)?n.intValue():-1;
    }

    static boolean volumeBounds(JSONObject meta) {
        return minimum(meta)>=0&&maximum(meta)>minimum(meta);
    }

    static Double volume(JSONObject meta, Map<String, String> state) {
        Double n=number(state.get("a05"));
        return n!=null&&n==Math.rint(n)&&volumeBounds(meta)&&n>=minimum(meta)&&n<=maximum(meta)?n:null;
    }

    static boolean allowed(JSONObject meta, String key, String value) {
        String f=meta.optString("ofun");
        if (valueSender(f)) return key.equals("c02")&&Arrays.asList("1", "2").contains(value);
        if (!music(f)) return false;
        if (key.equals("c02")) return feature(meta, 2)&&binary(value);
        if (key.equals("c03")) return feature(meta, 4)&&binary(value);
        if (key.equals("c04")) return feature(meta, 8)&&binary(value);
        if (key.equals("c06")) return feature(meta, 32)&&binary(value);
        if (key.equals("c07")) return feature(meta, 64)&&Arrays.asList("0", "1", "2").contains(value);
        if (key.equals("c08")) return feature(meta, 2048)&&binary(value);
        if (key.equals("c05")) {
            Double n=number(value);
            return value!=null&&value.matches("(?:0|[1-9][0-9]{0,2})")&&feature(meta, 16)&&volumeBounds(meta)&&n!=null&&n>=minimum(meta)
                    &&n<=maximum(meta);
        }
        return false;
    }

    private static boolean binary(String s) {
        return "0".equals(s)||"1".equals(s);
    }

    static List<Action> actions(JSONObject meta, Map<String, String> state) {
        List<Action> out=new ArrayList<>();
        String f=meta.optString("ofun");
        if (valueSender(f)) {
            out.add(new Action("c02", "1", "Kurz ausführen", true));
            out.add(new Action("c02", "2", "Lang ausführen", true));
            return out;
        }
        if (!music(f)) return out;
        if (feature(meta, 2)) {
            out.add(new Action("c02", "1", "Wiedergabe starten", false));
            out.add(new Action("c02", "0", "Pause", false));
        }
        if (feature(meta, 4)) {
            out.add(new Action("c03", "0", "Vorheriger Titel", false));
            out.add(new Action("c03", "1", "Nächster Titel", false));
        }
        if (feature(meta, 8)) {
            out.add(new Action("c04", "0", "Leiser", false));
            out.add(new Action("c04", "1", "Lauter", false));
        }
        if (feature(meta, 32)&&binary(state.get("a04"))) {
            boolean muted="1".equals(state.get("a04"));
            out.add(new Action("c06", muted?"0":"1", muted?"Ton einschalten":"Stummschalten", false));
        }
        if (feature(meta, 64)) for (int i=0;i<3;i++) out.add(new Action("c07", String.valueOf(i), mode(String.valueOf(i)), false));
        if (feature(meta, 2048)) {
            out.add(new Action("c08", "0", "Vorherige Wiedergabeliste", false));
            out.add(new Action("c08", "1", "Nächste Wiedergabeliste", false));
        }
        return out;
    }

    /** Panel icon for a typed object; ``name`` refines energy meters (PV) and unknown alarm objects. */
    static String icon(String f, String name) {
        String n=name==null?"":name.toLowerCase(Locale.GERMAN);
        if (music(f)) return "music";
        if (energy(f)) return n.matches(".*(pv|solar|photovolt|wechselrichter).*")?"solar":"energy";
        if (valueSender(f)) return "play";
        switch (f) {
            case "33":
                return "climate";
            case "40":
                return "sun";
            case "41":
                return "wind";
        }
        return n.matches(".*(alarm|einbruch|sicherheit).*")?"shield":"sensor";
    }

    /** Grenzwert state: 0 normal, 1 alarm, 2 high alarm; -1 unknown. */
    static int alarmLevel(Reading r) {
        if (r==null||!r.key.equals("a05")||r.value==null) return -1;
        return r.value.equals("Normal")?0:r.value.equals("Alarm")?1:r.value.equals("Hoher Alarm")?2:-1;
    }

    /** {value, unit} for display: German number format, large Wh/W scaled to kWh/kW, "—" when unknown. */
    static String[] pretty(Reading r) {
        if (r.value==null) return new String[]{"—", r.unit};
        Double n=number(r.value);
        if (n==null) return new String[]{r.value, r.unit};
        double v=n;
        String unit=r.unit;
        if ((unit.equals("Wh")||unit.equals("W"))&&Math.abs(v)>=10000) {
            v/=1000;
            unit="k"+unit;
        }
        java.text.DecimalFormat format=new java.text.DecimalFormat(Math.abs(v)>=100?"#,##0":"#,##0.#",
                java.text.DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return new String[]{format.format(v), unit};
    }

    /** Compact tile line: values with units, labels only where a value has no unit, and a raised alarm. */
    static String summary(List<Reading> readings) {
        List<String> parts=new ArrayList<>();
        for (Reading r:readings) {
            if (r.key.equals("a05")) {
                if (alarmLevel(r)>0) parts.add(0, r.value);
                continue;
            }
            String[] p=pretty(r);
            parts.add(p[1].isEmpty()?r.label+" "+p[0]:p[0]+" "+p[1]);
            if (parts.size()>=3) break;
        }
        return String.join(" · ", parts);
    }

    /** Track title, or null for technical source codes such as Sonos "ZPSTR_CONNECT". */
    static String mediaTitle(String raw) {
        if (raw==null) return null;
        String t=raw.trim();
        return t.isEmpty()||t.matches("[A-Z0-9]+(_[A-Z0-9]+)+")?null:t;
    }

    static String mode(String value) {
        return "0".equals(value)?"Titel wiederholen":"1".equals(value)?"Der Reihe nach":"2".equals(value)?"Zufällig":null;
    }

    static List<Reading> readings(JSONObject meta, Map<String, String> raw) {
        List<Reading> out=new ArrayList<>();
        String f=meta.optString("ofun");
        int cfg=bits(meta);
        if (energy(f)) {
            if (!f.equals("30")) out.add(new Reading("a01", "Strom", measurement(raw.get("a01")), unit(cfg&3, "mA", "A")));
            if (f.equals("32")) out.add(new Reading("a02", "Spannung", measurement(raw.get("a02")), unit((cfg>>2)&3, "mV", "V")));
            out.add(new Reading("a03", "Leistung", measurement(raw.get("a03")), unit((cfg>>4)&3, "W", "kW")));
            out.add(new Reading("a04", "Energie", measurement(raw.get("a04")), unit((cfg>>6)&3, "Wh", "kWh")));
        } else if (environment(f)) {
            String label=environmentLabel(f), unit=environmentUnit(f, cfg&3);
            String override=decode(meta.optString("utext", null));
            if (override!=null&&!override.isEmpty()) unit=override;
            out.add(new Reading("a02", label, measurement(raw.get("a02")), unit));
            if (raw.get("a05")!=null) {
                String alarm=raw.get("a05");
                out.add(new Reading("a05", "Grenzwert", alarm!=null&&alarm.equals("0")?"Normal":alarm!=null
                        &&alarm.equals("1")?"Alarm":alarm!=null&&alarm.equals("2")?"Hoher Alarm":null, ""));
            }
        } else if (f.equals("42")) {
            String unit=decode(raw.get("a03"));
            out.add(new Reading("a02", "Messwert", decode(raw.get("a02")), unit==null?"":unit));
        } else if (music(f)) {
            if (feature(meta, 2)) out.add(new Reading("a02", "Wiedergabe",
                    binary(raw.get("a02"))?("1".equals(raw.get("a02"))?"Wiedergabe":"Pausiert"):null, ""));
            if (feature(meta, 16)) {
                Double v=volume(meta, raw);
                out.add(new Reading("a05", "Lautstärke", v==null?null:String.valueOf(v.intValue()), ""));
            }
            if (feature(meta, 32)) out.add(new Reading("a04", "Ton",
                    binary(raw.get("a04"))?("1".equals(raw.get("a04"))?"Stumm":"Ein"):null, ""));
            if (feature(meta, 64)) out.add(new Reading("a03", "Wiedergabemodus", mode(raw.get("a03")), ""));
            if (feature(meta, 256)) out.add(new Reading("a07", "Titel", decode(raw.get("a07")), ""));
            if (feature(meta, 1024)) out.add(new Reading("a09", "Interpret", decode(raw.get("a09")), ""));
            if (feature(meta, 512)) out.add(new Reading("a08", "Album", decode(raw.get("a08")), ""));
            if (feature(meta, 2048)) out.add(new Reading("a06", "Wiedergabeliste", decode(raw.get("a06")), ""));
        }
        return out;
    }

    private static String environmentLabel(String f) {
        switch (f) {
            case "33":
                return "Temperatur";
            case "34":
                return "Luftfeuchtigkeit";
            case "35":
                return "PM2,5";
            case "36":
                return "PM10";
            case "37":
                return "VOC";
            case "38":
                return "Luftqualität";
            case "39":
                return "CO₂";
            case "40":
                return "Helligkeit";
            case "41":
                return "Wind";
            default:
                return "Messwert";
        }
    }

    private static String environmentUnit(String f, int cfg) {
        switch (f) {
            case "35":
            case "36":
                return cfg==1?"µg/m³":"";
            case "37":
                return unit(cfg, "µg/m³", "ppm");
            case "39":
                return cfg==1?"ppm":"";
            case "40":
                return cfg==1?"lx":"";
            case "41":
                return unit(cfg, "m/s", "km/h");
            default:
                return "";
        }
    }

    private static String unit(int cfg, String first, String second) {
        return cfg==1?first:cfg==2?second:"";
    }

    private static Double number(String value) {
        try {
            double n=Double.parseDouble(value);
            return Double.isFinite(n)?n:null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String measurement(String raw) {
        String value=decode(raw);
        return number(value)==null?null:value;
    }

    static String decode(String raw) {
        if (raw==null||raw.isEmpty()||raw.length()>4096) return null;
        try {
            byte[] bytes=Base64.getDecoder().decode(raw);
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            StringBuilder clean=new StringBuilder();
            for (int i=0;i<text.length()&&clean.length()<512;i++) {
                char c=text.charAt(i);
                if (c=='\n'||c=='\r'||c=='\t') clean.append(' ');
                else if (!Character.isISOControl(c)&&c!='\u202e'&&c!='\u202d') clean.append(c);
            }
            String result=clean.toString().trim();
            return result.isEmpty()?null:result;
        } catch (Exception invalid) {
            return null;
        }
    }
}
