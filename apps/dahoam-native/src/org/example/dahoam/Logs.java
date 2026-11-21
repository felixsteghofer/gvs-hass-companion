package org.example.dahoam;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Records exceptions that are deliberately not shown to the user (best-effort cleanup,
 * optional parsing, fallbacks). Only the exception type is logged, never its message,
 * because messages may contain URLs, tokens or SIP addresses. Each call site logs at
 * most once per minute so render loops cannot flood logcat.
 */
final class Logs {
    private static final String TAG="Dahoam";
    private static final long INTERVAL_MS=60000;
    private static final ConcurrentHashMap<String, Long> last=new ConcurrentHashMap<>();

    private Logs() {}

    static void ignored(String where, Throwable error) {
        long now=System.currentTimeMillis();
        Long previous=last.get(where);
        if (previous!=null&&now-previous<INTERVAL_MS) return;
        last.put(where, now);
        try {
            android.util.Log.d(TAG, "ignored "+error.getClass().getSimpleName()+" in "+where);
        } catch (Throwable unavailable) {
            // Host-side unit tests run without the Android runtime.
        }
    }
}
