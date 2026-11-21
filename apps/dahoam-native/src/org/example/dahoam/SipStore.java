package org.example.dahoam;

import android.content.Context;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Encrypt the complete SIP configuration, never persist engine account files. */
final class SipStore {
    private final Context context;
    SipStore(Context context) {
        this.context=context.getApplicationContext();
    }

    private javax.crypto.SecretKey key() throws Exception {
        synchronized (SipStore.class) {
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (!store.containsAlias("dahoam_sip")) {
                KeyGenerator generator=KeyGenerator.getInstance("AES", "AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder("dahoam_sip", KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
                generator.generateKey();
            }
            return (javax.crypto.SecretKey) store.getKey("dahoam_sip", null);
        }
    }

    SipPrefs load() throws Exception {
        String value=context.getSharedPreferences("sip_private", 0).getString("config", "");
        if (value.isEmpty()) return new SipPrefs(null);
        byte[] all=Base64.decode(value, Base64.NO_WRAP);
        if (all.length<29) throw new IllegalStateException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, java.util.Arrays.copyOfRange(all, 0, 12)));
        return new SipPrefs(new JSONObject(new String(cipher.doFinal(java.util.Arrays.copyOfRange(all, 12, all.length)), "UTF-8")));
    }

    void save(SipPrefs prefs) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv=cipher.getIV(), body=cipher.doFinal(prefs.data.toString().getBytes("UTF-8")), all=new byte[iv.length+body.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(body, 0, all, iv.length, body.length);
        if (!context.getSharedPreferences("sip_private", 0).edit().putString("config", Base64.encodeToString(all, Base64.NO_WRAP))
                .commit()) throw new java.io.IOException();
    }
}
