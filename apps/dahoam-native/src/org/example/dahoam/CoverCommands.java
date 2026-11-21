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
}
