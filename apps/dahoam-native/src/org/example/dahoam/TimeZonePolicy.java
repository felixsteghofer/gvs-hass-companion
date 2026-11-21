package org.example.dahoam;

import java.util.*;

/** Exact installed zone IDs; never accepts TimeZone.getTimeZone's silent GMT fallback. */
final class TimeZonePolicy {
    private static final Set<String> IDS=new HashSet<>(Arrays.asList(TimeZone.getAvailableIDs()));
    interface Port {
        String zone() throws Exception;
        boolean automatic() throws Exception;
        void automatic(boolean value) throws Exception;
        void zone(String id) throws Exception;
    }

    static boolean valid(String id) {
        return id!=null&&id.length()<=80&&IDS.contains(id);
    }

    static List<String> zones() {
        List<String> ids=new ArrayList<>(IDS);
        Collections.sort(ids);
        return ids;
    }

    static String apply(String id, boolean allowed, Port port) {
        if (!allowed) return "DENIED";
        if (!valid(id)) return "INVALID";
        String before;
        boolean auto;
        try {
            before=port.zone();
            auto=port.automatic();
            if (!valid(before)) return "FAILED";
        } catch (Exception failure) {
            return "FAILED";
        }
        try {
            port.automatic(false);
            port.zone(id);
            if (!id.equals(port.zone())||port.automatic()) throw new IllegalStateException("Time zone not applied");
            return "TIME_SET";
        }
        catch (Exception failure) {
            boolean restored=true;
            try {
                port.zone(before);
            } catch (Exception rollback) {
                restored=false;
            }
            try {
                port.automatic(auto);
            } catch (Exception rollback) {
                restored=false;
            }
            try {
                restored&=before.equals(port.zone())&&auto==port.automatic();
            } catch (Exception rollback) {
                restored=false;
            }
            return restored?"FAILED":"CHECK_TIME";
        }
    }
}
