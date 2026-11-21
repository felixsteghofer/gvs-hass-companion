package org.example.dahoam;
import org.json.*;
import java.util.*;

/**
 * Offline fallback for HA-owned room lighting cards.
 *
 * While HA is connected the card keeps using HA (permissions, scenes, KNX relative routes on HA).
 * Without HA, the cached card can still act through the panel's own KNX module, but only through
 * routes the owner already approved and the panel applied (entity -> knx_uid), and only for members
 * HA last reported as allowed/controllable. Nothing here invents a route.
 */
final class RoomLightingLocal {
    interface Bus {
        boolean live();
        JSONObject metadata(String uid);
        String state(String uid, String key);
    }

    static final class Command {
        final String uid, key, value;
        final boolean relative, brighter;
        Command(String uid, String key, String value) {
            this.uid=uid;
            this.key=key;
            this.value=value;
            relative=false;
            brighter=false;
        }
        Command(String uid, boolean brighter) {
            this.uid=uid;
            key="";
            value="";
            relative=true;
            this.brighter=brighter;
        }
        @Override public String toString() {
            return relative?uid+":relative:"+(brighter?"up":"down"):uid+":"+key+"="+value;
        }
    }

    static final int STEP=10;

    static String uid(Config config, String entity) {
        JSONObject model=config.haEntities().optJSONObject(entity);
        return model==null||model.optBoolean("disabled")||model.optBoolean("removed")?"":model.optString("knx_uid");
    }

    /** Local scene object for the On/Off scene, if HA allowed it and the panel has its route. */
    static String scene(JSONObject card, Config config, Bus bus, boolean on) {
        if (!card.optBoolean(on?"scene_on_allowed":"scene_off_allowed")) return "";
        String uid=uid(config, card.optString(on?"scene_on":"scene_off"));
        return !uid.isEmpty()&&"44".equals(bus.metadata(uid).optString("ofun"))?uid:"";
    }

    /** Card lights HA permitted to control that have a local KNX light route. */
    static List<String> lights(JSONObject card, Config config, Bus bus) {
        List<String> result=new ArrayList<>();
        JSONArray controls=card.optJSONArray("controllable");
        for (int i=0;controls!=null&&i<controls.length();i++) {
            String uid=uid(config, controls.optString(i));
            if (!uid.isEmpty()&&Capabilities.light(bus.metadata(uid).optString("ofun"))&&!result.contains(uid)) result.add(uid);
        }
        return result;
    }

    /**
     * "on" if any local light reports on; "off" only if every card light has a local route and
     * all report off; otherwise "unknown" (lights without a route cannot be observed offline).
     */
    static String power(JSONObject card, Config config, Bus bus) {
        if (!bus.live()) return "unknown";
        JSONArray all=card.optJSONArray("lights");
        boolean complete=all!=null&&all.length()>0;
        int off=0;
        for (int i=0;all!=null&&i<all.length();i++) {
            String uid=uid(config, all.optString(i));
            if (uid.isEmpty()||!Capabilities.light(bus.metadata(uid).optString("ofun"))) {
                complete=false;
                continue;
            }
            String value=bus.state(uid, "a01");
            if ("1".equals(value)) return "on";
            if ("0".equals(value)) off++;
            else complete=false;
        }
        return complete&&off==all.length()?"off":"unknown";
    }

    static boolean canPower(JSONObject card, Config config, Bus bus, boolean on) {
        return bus.live()&&!scene(card, config, bus, on).isEmpty();
    }

    static boolean canDim(JSONObject card, Config config, Bus bus) {
        return bus.live()&&!dimmers(card, config, bus, false).isEmpty();
    }

    /** True if the card can do anything locally right now. */
    static boolean usable(JSONObject card, Config config, Bus bus) {
        return canPower(card, config, bus, true)||canPower(card, config, bus, false)||canDim(card, config, bus);
    }

    private static List<String> dimmers(JSONObject card, Config config, Bus bus, boolean litOnly) {
        List<String> result=new ArrayList<>();
        for (String uid:lights(card, config, bus)) {
            String fun=bus.metadata(uid).optString("ofun");
            if (!Capabilities.relativeBrightness(fun)&&!Capabilities.brightness(fun)) continue;
            if (litOnly&&!"1".equals(bus.state(uid, "a01"))) continue;
            result.add(uid);
        }
        return result;
    }

    /** Commands for one card action; empty if the action is not possible locally. */
    static List<Command> commands(JSONObject card, Config config, Bus bus, String action) {
        List<Command> result=new ArrayList<>();
        if (!bus.live()) return result;
        if (action.equals("on")||action.equals("off")) {
            String uid=scene(card, config, bus, action.equals("on"));
            if (!uid.isEmpty()) result.add(new Command(uid, "c02", "1"));
            return result;
        }
        if (!action.equals("brighter")&&!action.equals("darker")) return result;
        boolean up=action.equals("brighter");
        // Like the HA path: only currently lit, compatible lights are adjusted.
        for (String uid:dimmers(card, config, bus, true)) {
            JSONObject meta=bus.metadata(uid);
            String fun=meta.optString("ofun");
            if (Capabilities.relativeBrightness(fun)) {
                result.add(new Command(uid, up));
                continue;
            }
            double current;
            try {
                current=Double.parseDouble(bus.state(uid, "a02"));
            } catch (Exception unknown) {
                continue;
            }
            double min=Capabilities.min(meta, "c03"), max=Capabilities.max(meta, "c03");
            long next=Math.round(Math.max(min, Math.min(max, current+(up?STEP:-STEP))));
            // Never switch a light off by dimming: stay at least one step above the minimum.
            if (!up) next=Math.max(next, Math.round(min)+1);
            if (next!=Math.round(current)) result.add(new Command(uid, "c03", Long.toString(next)));
        }
        return result;
    }

    /** Toggle target without HA: any local light on -> off; known all-off -> on; else none. */
    static String toggle(JSONObject card, Config config, Bus bus) {
        String power=power(card, config, bus);
        if (power.equals("on")) return canPower(card, config, bus, false)?"off":"";
        if (power.equals("off")) return canPower(card, config, bus, true)?"on":"";
        return "";
    }
}
