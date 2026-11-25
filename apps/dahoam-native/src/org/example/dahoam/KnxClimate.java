package org.example.dahoam;

import org.json.*;
import java.util.*;

/**
 * Presentation of a local KNX room-climate object (function 19): readings, the setpoint stepper and
 * which choices the object's configuration and protection mask allow. Commands still pass
 * Capabilities.allowed; this class only decides what to show.
 */
final class KnxClimate {
    /** a03 reports 100 when the object has no room temperature sensor. */
    static final double NO_READING=100;
    final double current, setpoint, min, max, step;
    final int bits, protection;
    final boolean protectionKnown;
    final String mode, profile;

    private KnxClimate(JSONObject meta, Map<String, String> state) {
        bits=(int) Capabilities.number(meta, "ocfg", 0);
        min=Capabilities.min(meta, "c03");
        max=Capabilities.max(meta, "c03");
        step=(bits&32768)!=0?1:.5;
        double room=number(state.get("a03"));
        current=room==NO_READING?Double.NaN:room;
        double target=number(state.get("a02"));
        setpoint=target>=min&&target<=max?target:Double.NaN;
        int mask=31;
        boolean known=false;
        try {
            mask=Integer.parseInt(state.get("a08"));
            known=true;
        } catch (Exception unknown) {
            // Missing protection feedback blocks every command, as in Knx.command.
        }
        protection=mask;
        protectionKnown=known;
        mode=state.get("a04");
        profile=state.get("a05");
    }

    static KnxClimate of(JSONObject meta, Map<String, String> state) {
        return new KnxClimate(meta, state==null?Collections.emptyMap():state);
    }

    private static double number(String value) {
        try {
            double n=Double.parseDouble(value);
            return Double.isFinite(n)?n:Double.NaN;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    boolean hasSetpoint() {
        return (bits&16384)!=0;
    }

    boolean setpointLocked() {
        return !protectionKnown||(protection&2)!=0;
    }

    /** Next setpoint one step down (-1) or up (+1) on the object's grid, or NaN at the limit/unknown. */
    double next(int direction) {
        if (!Double.isFinite(setpoint)) return Double.NaN;
        double at=(setpoint-min)/step;
        double value=min+(direction<0?Math.ceil(at-1e-9)-1:Math.floor(at+1e-9)+1)*step;
        return value<min-1e-9||value>max+1e-9?Double.NaN:value;
    }

    /** Wire value for c03, as the setpoint slider sends it. */
    static String wire(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    boolean hasModes() {
        return (bits&4)!=0&&((bits&1024)!=0||(bits&2048)!=0);
    }

    boolean modesLocked() {
        return !protectionKnown||(protection&4)!=0;
    }

    /** {value, label} pairs the object offers for c04. */
    List<String[]> modes() {
        List<String[]> out=new ArrayList<>();
        if ((bits&4)==0) return out;
        if ((bits&1024)!=0) out.add(new String[]{"1", "Heizen"});
        if ((bits&2048)!=0) out.add(new String[]{"2", "Kühlen"});
        return out;
    }

    boolean hasProfiles() {
        return (bits&8)!=0;
    }

    boolean profilesLocked() {
        return !protectionKnown||(protection&8)!=0;
    }

    static final String[][] PROFILES={{"0", "Komfort"}, {"1", "Standby"}, {"2", "Sparen"}};

    String modeLabel() {
        return "1".equals(mode)?"Heizen":"2".equals(mode)?"Kühlen":null;
    }

    String profileLabel() {
        if (profile==null) return null;
        for (String[] p:PROFILES) if (p[0].equals(profile)) return p[1];
        return "3".equals(profile)?"Frostschutz":null;
    }

    static String temperature(double value) {
        return Double.isFinite(value)?SensorPresentation.decimal(value, 1)+" °C":"—";
    }

    /** Compact tile line, e.g. "21,5 °C · Ziel 22,5 · Heizen". */
    String summary() {
        StringBuilder out=new StringBuilder();
        if (Double.isFinite(current)) out.append(temperature(current));
        if (Double.isFinite(setpoint)) out.append(out.length()==0?"Ziel ":" · Ziel ").append(SensorPresentation.decimal(setpoint, 1));
        String m=modeLabel();
        if (m!=null) out.append(out.length()==0?"":" · ").append(m);
        return out.length()==0?"Raumklima":out.toString();
    }
}
