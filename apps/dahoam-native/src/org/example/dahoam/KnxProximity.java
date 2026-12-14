package org.example.dahoam;

/** Receive-only system proximity input. ETS owns the group address assignments. */
final class KnxProximity {
    static final String UID="0.1";
    private volatile boolean active;

    boolean occupied(boolean live) {
        return live&&active;
    }

    void reset() {
        active=false;
    }

    /** Returns true only for a change that can affect idle display visibility. */
    boolean receive(Protocol.Frame frame) {
        if (!"octrl".equals(frame.command)||!UID.equals(frame.values.get("uid"))
                ||!"0".equals(frame.values.get("ofun"))||!frame.values.containsKey("a08")) return false;
        boolean next="1".equals(frame.values.get("a08"));
        boolean changed=active!=next;
        active=next;
        return changed;
    }
}
