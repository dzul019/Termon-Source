package com.ilmi.termon.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class SecurePrefs {
    private final SharedPreferences prefs;
    private final SharedPreferences keyPrefs;
    private static final String KEY_PREFIX = "enc_";
    private static final String KS_PREFIX = "ks1:";
    private static final String GCM_PREFIX = "gcm1:";
    private static final String KS_ALIAS = "termon_vault_aes256_v1";
    private static final String FALLBACK_KEY_PREFS = "termon_vault_key_store";
    private static final String FALLBACK_KEY_ENTRY = "app_aes256_key_v2";
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final Object KS_LOCK = new Object();

    public SecurePrefs(Context context, String name) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE);
        keyPrefs = app.getSharedPreferences(FALLBACK_KEY_PREFS, Context.MODE_PRIVATE);
    }

    public void putString(String key, String value) {
        if (value == null || value.isEmpty()) {
            prefs.edit().remove(KEY_PREFIX + key).apply();
            return;
        }
        String encrypted = encryptKeystore(value);
        if (encrypted == null || encrypted.isEmpty()) {
            Log.w("SecurePrefs", "AndroidKeyStore unavailable, falling back to app-key AES-GCM");
            encrypted = encryptFallbackGcm(value);
        }
        if (encrypted != null && !encrypted.isEmpty()) {
            prefs.edit().putString(KEY_PREFIX + key, encrypted).apply();
        } else {
            Log.e("SecurePrefs", "Failed to encrypt preference value");
        }
    }

    public String getString(String key, String defaultValue) {
        String encrypted = prefs.getString(KEY_PREFIX + key, null);
        if (encrypted == null) return defaultValue;
        if (encrypted.startsWith(KS_PREFIX)) {
            String plain = decryptKeystore(encrypted.substring(KS_PREFIX.length()));
            return plain != null ? plain : defaultValue;
        }
        if (encrypted.startsWith(GCM_PREFIX)) {
            String plain = decryptFallbackGcm(encrypted.substring(GCM_PREFIX.length()));
            if (plain == null) return defaultValue;
            String upgraded = encryptKeystore(plain);
            if (upgraded != null && !upgraded.isEmpty()) {
                prefs.edit().putString(KEY_PREFIX + key, upgraded).apply();
            }
            return plain;
        }
        return defaultValue;
    }

    public void putBoolean(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return prefs.getBoolean(key, defaultValue);
    }

    public void putInt(String key, int value) {
        prefs.edit().putInt(key, value).apply();
    }

    public int getInt(String key, int defaultValue) {
        return prefs.getInt(key, defaultValue);
    }

    public void clear() {
        prefs.edit().clear().apply();
    }

    private SecretKey getOrCreateKeystoreKey() {
        synchronized (KS_LOCK) {
            return getOrCreateKeystoreKeyLocked();
        }
    }

    private SecretKey getOrCreateKeystoreKeyLocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null;
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KS_ALIAS)) {
                try {
                    SecretKey existing = (SecretKey) ks.getKey(KS_ALIAS, null);
                    if (existing != null) {
                        return existing;
                    }
                    ks.deleteEntry(KS_ALIAS);
                } catch (java.security.UnrecoverableKeyException uke) {
                    ks.deleteEntry(KS_ALIAS);
                }
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
            kg.init(spec);
            return kg.generateKey();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void resetKeystoreKey() {
        synchronized (KS_LOCK) {
            try {
                KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
                ks.load(null);
                if (ks.containsAlias(KS_ALIAS)) {
                    ks.deleteEntry(KS_ALIAS);
                }
            } catch (Throwable ignored) {}
        }
    }

    private byte[] getOrCreateAppRandomKey() {
        synchronized (KS_LOCK) {
            String b64 = keyPrefs.getString(FALLBACK_KEY_ENTRY, null);
            if (b64 != null && !b64.isEmpty()) {
                try {
                    byte[] existing = Base64.decode(b64, Base64.NO_WRAP);
                    if (existing.length == 32) return existing;
                } catch (Throwable ignored) {}
            }
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            String encoded = Base64.encodeToString(key, Base64.NO_WRAP);
            keyPrefs.edit().putString(FALLBACK_KEY_ENTRY, encoded).commit();
            return key;
        }
    }

    private String encryptKeystore(String plain) {
        return encryptKeystoreInternal(plain, true);
    }

    private String encryptKeystoreInternal(String plain, boolean allowResetOnInvalidated) {
        try {
            SecretKey key = getOrCreateKeystoreKey();
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[1 + iv.length + ct.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(ct, 0, combined, 1 + iv.length, ct.length);
            return KS_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (android.security.keystore.KeyPermanentlyInvalidatedException e) {
            if (allowResetOnInvalidated) {
                resetKeystoreKey();
                return encryptKeystoreInternal(plain, false);
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String decryptKeystore(String payload) {
        try {
            SecretKey key = getOrCreateKeystoreKey();
            if (key == null) return null;
            byte[] combined = Base64.decode(payload, Base64.NO_WRAP);
            if (combined.length < 14) return null;
            int ivLen = combined[0] & 0xFF;
            if (ivLen != GCM_IV_LEN || combined.length <= 1 + ivLen) return null;
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[combined.length - 1 - ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            System.arraycopy(combined, 1 + ivLen, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String encryptFallbackGcm(String plain) {
        try {
            byte[] keyBytes = getOrCreateAppRandomKey();
            if (keyBytes == null || keyBytes.length != 32) return null;
            byte[] iv = new byte[GCM_IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ct, 0, combined, iv.length, ct.length);
            return GCM_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String decryptFallbackGcm(String payload) {
        try {
            byte[] keyBytes = getOrCreateAppRandomKey();
            if (keyBytes == null || keyBytes.length != 32) return null;
            byte[] combined = Base64.decode(payload, Base64.NO_WRAP);
            if (combined.length <= GCM_IV_LEN) return null;
            byte[] iv = new byte[GCM_IV_LEN];
            byte[] ct = new byte[combined.length - GCM_IV_LEN];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_LEN);
            System.arraycopy(combined, GCM_IV_LEN, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
