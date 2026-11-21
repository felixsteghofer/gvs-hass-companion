package org.example.dahoam;

import android.content.Context;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Refresh tokens are encrypted with a device-local Android Keystore key. */
final class TokenStore {
    private static final String ALIAS="dahoam_refresh";
    private final Context ctx;
    TokenStore(Context c) {
        ctx=c;
    }

    private SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator gen=KeyGenerator.getInstance("AES", "AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            gen.generateKey();
        }
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    void save(String token) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        ctx.getSharedPreferences("auth", 0).edit().putString("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                .putString("refresh", Base64.encodeToString(c.doFinal(token.getBytes("UTF-8")), Base64.NO_WRAP)).apply();
    }

    String load() throws Exception {
        android.content.SharedPreferences p=ctx.getSharedPreferences("auth", 0);
        String s=p.getString("refresh", null);
        if (s==null) return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p.getString("iv", ""), Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(s, Base64.NO_WRAP)), "UTF-8");
    }

    boolean hasToken() {
        return ctx.getSharedPreferences("auth", 0).contains("refresh");
    }

    void clear() {
        ctx.getSharedPreferences("auth", 0).edit().clear().apply();
    }
}
