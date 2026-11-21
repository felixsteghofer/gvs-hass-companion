package org.example.dahoam;
import android.content.Context;
/** Synthetic in-memory sign-in; never opens real app storage or keys. */
final class TokenStore {
    private int loads;
    private final Context context;
    TokenStore(Context c) {
        context=c;
    }

    String load() {
        if (++loads>1) throw new IllegalStateException("Simulated Keystore reread failure");
        return context.getSharedPreferences("auth", 0).getString("refresh", null);
    }

    boolean hasToken() {
        return context.getSharedPreferences("auth", 0).contains("refresh");
    }

    void save(String value) {
        context.getSharedPreferences("auth", 0).edit().putString("refresh", value).apply();
    }

    void clear() {
        context.getSharedPreferences("auth", 0).edit().clear().apply();
    }
}
