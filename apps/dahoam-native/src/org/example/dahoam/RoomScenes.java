package org.example.dahoam;

import org.json.*;
import java.util.*;

/**
 * How a room shows its scenes: a one-line bar above the devices (default), tiles after the devices, or not at all. Scenes keep
 * their own order (scope {@link #scope}); rooms without one start from the room's saved device order.
 */
final class RoomScenes {
    static final String BAR="bar", TILES="tiles", HIDDEN="hidden";
    static final List<String> MODES=Arrays.asList(BAR, TILES, HIDDEN);
    static final List<String> MODE_NAMES=Arrays.asList("Leiste", "Kacheln", "Ausgeblendet");
    /** A scene counts as the room's current one for this long after Home Assistant last ran it. */
    static final long LAST_RUN_MS=12L*60*60*1000;

    private RoomScenes() {}

    static String scope(String room) {
        return "@scenes:"+room;
    }

    static String modeName(String mode) {
        return MODE_NAMES.get(Math.max(0, MODES.indexOf(mode)));
    }

    /** Scene keys in the room's scene order; before any scene was moved, in the room's device order. */
    static List<String> order(PanelLayout layout, String room, List<String> scenes) {
        return layout.order(scope(room), layout.order(room, scenes));
    }

    /**
     * The HA scene run most recently (a scene's state is the time it was last activated), if that was within {@link #LAST_RUN_MS}.
     * Empty when none qualifies.
     */
    static String lastRun(Collection<String> entities, Map<String, JSONObject> states, long now) {
        String best="";
        long newest=Long.MIN_VALUE;
        for (String entity:entities) {
            JSONObject state=states.get(entity);
            long at=state==null?Long.MIN_VALUE:time(state.optString("state"));
            if (at==Long.MIN_VALUE||at>now+60_000||now-at>LAST_RUN_MS) continue;
            if (at>newest) {
                newest=at;
                best=entity;
            }
        }
        return best;
    }

    static long time(String value) {
        try {
            return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();
        } catch (RuntimeException notATime) {
            return Long.MIN_VALUE;
        }
    }
}
