package org.example.dahoam;

/** Vendor position/angle are closure percentages; the UI follows HA opening percentages. */
final class CoverCommands {
    static boolean position(String function) {
        return function.equals("12")||function.equals("13")||function.equals("14");
    }

    static boolean percentage(String function, String key) {
        return position(function)&&key.equals("c03")||function.equals("14")&&key.equals("c04");
    }

    static double opening(double closure) {
        return Double.isFinite(closure)&&closure>=0&&closure<=100?100-closure:Double.NaN;
    }

    static String key(String function, String action) {
        return position(function)&&!action.equals("stop")?"c03":"c02";
    }

    static String value(String function, String action) {
        if (action.equals("stop")) return "33";
        if (position(function)) return action.equals("open")?"0":"100";
        return action.equals("open")?"18":"66";
    }

    /** "68 % offen", "Offen", "Geschlossen", "Öffnet …", "Position unbekannt". */
    static String status(double opening, String motion) {
        if ("opening".equals(motion)) return "Öffnet …";
        if ("closing".equals(motion)) return "Schließt …";
        if (!Double.isFinite(opening)) return "Position unbekannt";
        long value=Math.round(Math.max(0, Math.min(100, opening)));
        return value>=100?"Offen":value<=0?"Geschlossen":value+" % offen";
    }

    /** Garage doors and gates by name, for KNX objects that carry no device class. */
    static boolean garage(String name) {
        String n=name==null?"":name.trim().toLowerCase(java.util.Locale.GERMAN);
        return n.contains("garage")||n.endsWith("tor")||n.contains("einfahrt");
    }

}
