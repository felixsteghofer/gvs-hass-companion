package org.example.dahoam;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class KnxTypesTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static String encoded(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static JSONObject meta(String f, int cfg) throws Exception {
        return new JSONObject().put("ofun", f).put("ocfg", cfg);
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("Passed typed local KNX readings, media capability/bounds and configured sender command checks.");
    }

    static void run() throws Exception {
        KnxTypes.Reading power=new KnxTypes.Reading("a03", "Leistung", "482.3", "W"), meter=new KnxTypes.Reading("a04", "Energie", "21957966", "Wh");
        check(String.join(" ", KnxTypes.pretty(power)).equals("482 W")&&String.join(" ", KnxTypes.pretty(meter)).equals("21.958 kWh"),
                "Energy readings scale and use German grouping");
        check(String.join(" ", KnxTypes.pretty(new KnxTypes.Reading("a02", "Wind", "2.8", "m/s"))).equals("2,8 m/s")
                &&KnxTypes.pretty(new KnxTypes.Reading("a02", "Wind", null, "m/s"))[0].equals("—"), "Decimal comma and unknown value");
        KnxTypes.Reading normal=new KnxTypes.Reading("a05", "Grenzwert", "Normal", ""), alarm=new KnxTypes.Reading("a05", "Grenzwert", "Alarm", "");
        check(KnxTypes.summary(Arrays.asList(power, meter)).equals("482 W · 21.958 kWh"), "Energy tile summary");
        check(KnxTypes.summary(Arrays.asList(new KnxTypes.Reading("a02", "Wind", "2.8", "m/s"), normal)).equals("2,8 m/s")
                &&KnxTypes.summary(Arrays.asList(new KnxTypes.Reading("a02", "Wind", "14", "m/s"), alarm)).equals("Alarm · 14 m/s"),
                "Normal limit stays quiet, an alarm leads");
        check(KnxTypes.summary(Arrays.asList(new KnxTypes.Reading("a02", "Luftqualität", "3", ""))).equals("Luftqualität 3"), "Label without unit");
        check(KnxTypes.alarmLevel(normal)==0&&KnxTypes.alarmLevel(alarm)==1&&KnxTypes.alarmLevel(power)==-1, "Alarm levels");
        check(KnxTypes.icon("30", "PV Erzeugung").equals("solar")&&KnxTypes.icon("31", "Wärmepumpe").equals("energy")&&KnxTypes.icon("41", "x").equals("wind")
                &&KnxTypes.icon("46", "Alarm").equals("shield")&&KnxTypes.icon("43", "Gang aus").equals("play")&&KnxTypes.icon("42", "x").equals("sensor"),
                "Icons by type and name");

        ModelTest.check(KnxTypes.mediaTitle("ZPSTR_CONNECT")==null&&KnxTypes.mediaTitle("  ")==null&&KnxTypes.mediaTitle(null)==null
                &&KnxTypes.mediaTitle("Bohemian Rhapsody").equals("Bohemian Rhapsody")&&KnxTypes.mediaTitle("ABBA").equals("ABBA"),
                "Technical media titles are hidden");
        Map<String, String> raw=new HashMap<>();
        raw.put("a01", encoded("25"));
        raw.put("a02", encoded("230"));
        raw.put("a03", encoded("1.25"));
        raw.put("a04", encoded("42.5"));
        List<KnxTypes.Reading> energy=KnxTypes.readings(meta("32", 2|(2<<2)|(2<<4)|(2<<6)), raw);
        check(energy.size()==4&&energy.get(0).display().equals("25 A")&&energy.get(1).display().equals("230 V")&&energy.get(2).display()
                .equals("1.25 kW")&&energy.get(3).display().equals("42.5 kWh"),
                "Typed current/voltage/power/energy values stay separate without scale guesses");
        check(KnxTypes.readings(meta("30", 80), raw).size()==2&&KnxTypes.readings(meta("31", 80), raw).size()==3,
                "Only configured energy families expose current/voltage");
        raw.put("a03", encoded("NaN"));
        check(KnxTypes.readings(meta("30", 80), raw).get(0).value==null, "Nonfinite measurement remains unknown");
        raw.clear();
        check(KnxTypes.readings(meta("41", 1), raw).get(0).display().equals("Unbekannt"), "Absent feedback is not zero or unit-only");
        raw.put("a02", encoded("12.3"));
        check(KnxTypes.readings(meta("41", 2), raw).get(0).display().equals("12.3 km/h"), "Wind unit follows actual configuration");
        check(KnxTypes.readings(meta("33", 1), raw).get(0).unit.isEmpty(), "No invented Celsius unit for an unresolved configuration");
        check(KnxTypes.readings(meta("35", 1), raw).get(0).unit.equals("µg/m³"), "Particulate unit follows config");
        raw.put("a02", encoded("Custom value"));
        raw.put("a03", encoded("units"));
        check(KnxTypes.readings(meta("42", 0), raw).get(0).display().equals("Custom value units"),
                "Generic display feedback remains textual");
        JSONObject music=meta("29", 3902).put("ospmin", 5).put("ospmax", 60);
        check(Capabilities.allowed(music, "c02", "1", 0)&&Capabilities.allowed(music, "c03", "0", 0)
                &&Capabilities.allowed(music, "c05", "60", 0)&&Capabilities.allowed(music, "c06", "1", 0)
                &&Capabilities.allowed(music, "c04", "1", 0)&&Capabilities.allowed(music, "c08", "1", 0),
                "Recorded media functions expose exact typed commands");
        for (String value:Arrays.asList("4", "NaN", "61", "5.5", "-1", "1e1", "010", "10.0")) check(!Capabilities.allowed(music, "c05",
                value, 0), "Volume outside bounds/canonical integer domain rejected");
        check(!Capabilities.allowed(music, "c07", "2", 0)&&!Capabilities.allowed(meta("29", 64), "c07", "3", 0)
                &&Capabilities.allowed(meta("29", 64), "c07", "2", 0)&&!Capabilities.allowed(meta("25", 0), "c02", "1", 0)
                &&!Capabilities.allowed(meta("25", 2), "c04", "1", 0), "No unconfigured commands or mode ordinals");
        check(!Capabilities.allowed(meta("29", 16).put("ospmin", 90).put("ospmax", 10), "c05", "50", 0),
                "Reversed configured volume bounds block output");
        check(!Capabilities.allowed(meta("29", 16).put("ospmin", "oops"), "c05", "50", 0)
                &&!Capabilities.allowed(meta("29", 16).put("ospmax", "NaN"), "c05", "50", 0),
                "Malformed explicit bounds do not become permissive defaults");
        raw.clear();
        check(KnxTypes.volume(music, raw)==null, "Unknown volume is never zero");
        raw.put("a05", "27");
        check(KnxTypes.volume(music, raw)==27, "Integer volume feedback follows configured range");
        raw.put("a05", "80");
        check(KnxTypes.volume(music, raw)==null, "Out-of-range volume feedback is unknown");
        raw.clear();
        raw.put("a07", encoded("Title\nName"));
        check(KnxTypes.readings(music, raw).stream().anyMatch(v->v.key.equals("a07")&&v.value.equals("Title Name")),
                "Base64 media text is safely normalized");
        check(KnxTypes.actions(music, raw).stream().noneMatch(v->v.key.equals("c06")), "Mute toggle needs confirmed binary feedback");
        raw.put("a04", "1");
        check(KnxTypes.actions(music, raw).stream().anyMatch(v->v.key.equals("c06")&&v.value.equals("0")),
                "Mute toggle uses confirmed state");
        check(Capabilities.allowed(meta("43", 0), "c02", "1", 0)&&Capabilities.allowed(meta("43", 0), "c02", "2", 0)
                &&!Capabilities.allowed(meta("43", 0), "c02", "3", 0)&&!Capabilities.allowed(meta("43", 0), "c01", "1", 0),
                "Value sender uses short/long module commands, never raw priority bits");
        check(KnxTypes.actions(meta("43", 0), raw).stream().allMatch(v->v.confirm),
                "Configured sender actions retain explicit confirmation");
        check(!Capabilities.allowed(meta("32", 255), "c01", "1", 0)&&!Capabilities.allowed(meta("42", 0), "c02", "1", 0),
                "Read-only measurements never gain generic switch commands");
        raw.clear();
        raw.put("a05", "27");
        RotaryModel.Control knob=RotaryModel.select(RotaryModel.knx(music, raw), "volume");
        check(knob!=null&&knob.known()&&knob.wire(knob.adjusted(1, 1)).equals("28"), "KNX rotary volume encodes integer module scale");
        check(ButtonActions.knxCommand(music, raw, "next").key.equals("c03")&&ButtonActions.knxCommand(music, raw, "next")
                .value.equals("1"), "Physical media next uses typed route");
        check(ButtonActions.knxCommand(meta("43", 0), raw, "long_action").confirm
                &&ButtonActions.knxCommand(meta("43", 0), raw, "long_action").value.equals("2"),
                "Physical long sender requires confirmation");
        raw.clear();
        check(!RotaryModel.select(RotaryModel.knx(music, raw), "volume").known(), "Unknown module volume blocks numeric rotary output");
        check(KnxTypes.decode("bad!")==null&&KnxTypes.decode("/w==")==null&&KnxTypes.decode("")==null,
                "Malformed Base64/UTF8/empty feedback is unknown");
    }
}
