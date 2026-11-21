package org.example.dahoam;

import android.content.Context;
import android.content.SharedPreferences;

/** Device presentation preferences, independent of HA authentication and entity sync. */
final class Appearance {
    private final SharedPreferences prefs;
    Appearance(Context c) {
        prefs=c.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }

    boolean sidebar() {
        return prefs.getBoolean("sidebar_visible", true);
    }

    void sidebar(boolean value) {
        prefs.edit().putBoolean("sidebar_visible", value).apply();
    }

    boolean dark() {
        return prefs.getBoolean("dark_mode", false);
    }

    void dark(boolean value) {
        prefs.edit().putBoolean("dark_mode", value).apply();
    }
}
