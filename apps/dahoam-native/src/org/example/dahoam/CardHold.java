package org.example.dahoam;
/** A normal hold arms movement; only a stationary extended hold opens editing. */
final class CardHold {
    static final long EDIT_MS=1800;
    static long editAfter(long longPressMs) {
        return Math.max(EDIT_MS, longPressMs+1200);
    }

    static boolean drag(float x, float y, int slop) {
        return Math.hypot(x, y)>slop;
    }
}
