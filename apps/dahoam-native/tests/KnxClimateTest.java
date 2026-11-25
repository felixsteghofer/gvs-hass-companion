package org.example.dahoam;
import org.json.*;
import java.util.*;

public final class KnxClimateTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static Map<String, String> state(String... pairs) {
        Map<String, String> s=new HashMap<>();
        for (int i=0;i+1<pairs.length;i+=2) s.put(pairs[i], pairs[i+1]);
        return s;
    }

    public static void main(String[] args) throws Exception {
        run();
    }

    static void run() throws Exception {
        // Heizen/Kühlen object as captured: setpoint, heat+cool modes, profiles, half-degree steps, 18–25 °C.
        JSONObject meta=new JSONObject().put("ofun", "19").put("ocfg", "19470").put("ospmin", "18").put("ospmax", "25");
        KnxClimate k=KnxClimate.of(meta, state("a02", "22.5", "a03", "29.1", "a04", "1", "a05", "0", "a08", "21"));
        check(k.step==.5&&k.min==18&&k.max==25&&k.setpoint==22.5&&k.current==29.1, "Readings and setpoint grid");
        check(k.next(1)==23&&k.next(-1)==22&&KnxClimate.wire(k.next(1)).equals("23.0"), "Half-degree steps in wire format");
        check(Capabilities.allowed(meta, "c03", KnxClimate.wire(k.next(-1)), k.protection), "Stepped value passes the command check");
        check("Heizen".equals(k.modeLabel())&&"Komfort".equals(k.profileLabel()), "Mode and profile labels");
        check(k.modes().size()==2&&k.hasModes()&&k.hasProfiles()&&k.hasSetpoint(), "Configured choices");
        check(k.modesLocked()&&!k.profilesLocked()&&!k.setpointLocked(), "Protection 21 blocks only the mode");
        check(k.summary().equals("29,1 °C · Ziel 22,5 · Heizen"), "Tile summary: "+k.summary());
        KnxClimate top=KnxClimate.of(meta, state("a02", "25", "a08", "0"));
        check(Double.isNaN(top.next(1))&&top.next(-1)==24.5, "Upper limit stops the stepper");
        KnxClimate odd=KnxClimate.of(meta, state("a02", "21.3", "a08", "0"));
        check(odd.next(1)==21.5&&odd.next(-1)==21, "Off-grid setpoint snaps to the grid");
        KnxClimate unknown=KnxClimate.of(meta, state("a03", "100"));
        check(Double.isNaN(unknown.current)&&Double.isNaN(unknown.setpoint)&&Double.isNaN(unknown.next(1)), "No sensor and no setpoint");
        check(unknown.setpointLocked()&&unknown.modesLocked()&&unknown.profilesLocked(), "Unknown protection blocks everything");
        check(unknown.summary().equals("Raumklima"), "Empty summary falls back");
        JSONObject whole=new JSONObject().put("ofun", "19").put("ocfg", String.valueOf(16384|32768)).put("ospmin", "16").put("ospmax", "28");
        KnxClimate w=KnxClimate.of(whole, state("a02", "20", "a08", "0"));
        check(w.step==1&&w.next(1)==21&&!w.hasModes()&&!w.hasProfiles()&&w.modes().isEmpty(), "Whole-degree object without modes");
        check(KnxClimate.of(meta, state("a02", "40")).setpoint!=KnxClimate.of(meta, state("a02", "40")).setpoint, "Out-of-range setpoint is unknown");
        check(KnxClimate.of(meta, state("a05", "3")).profileLabel().equals("Frostschutz"), "Frost protection profile label");
    }
}
