package com.ilmi.termon.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class SecurePrefs {
    private final SharedPreferences prefs;
    private static final String KEY_PREFIX = "enc_";
    private static final String KS_PREFIX = "ks1:";
    private static final String GCM_PREFIX = "gcm1:";
    private static final String KS_ALIAS = "termon_vault_aes256_v1";
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;

    public SecurePrefs(Context context, String name) {
        prefs = context.getApplicationContext().getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    public void putString(String key, String value) {
        if (value == null || value.isEmpty()) {
            prefs.edit().remove(KEY_PREFIX + key).apply();
            return;
        }
        String encrypted = encryptKeystore(value);
        if (encrypted == null) {
            encrypted = encryptFallbackGcm(value);
        }
        prefs.edit().putString(KEY_PREFIX + key, encrypted).apply();
    }

    public String getString(String key, String defaultValue) {
        String encrypted = prefs.getString(KEY_PREFIX + key, null);
        if (encrypted == null) return defaultValue;
        if (encrypted.startsWith(KS_PREFIX)) {
            return decryptKeystore(encrypted.substring(KS_PREFIX.length()), defaultValue);
        }
        if (encrypted.startsWith(GCM_PREFIX)) {
            String plain = decryptFallbackGcm(encrypted.substring(GCM_PREFIX.length()), defaultValue);
            if (plain != null && !plain.equals(defaultValue)) {
                String upgraded = encryptKeystore(plain);
                if (upgraded != null) prefs.edit().putString(KEY_PREFIX + key, upgraded).apply();
            }
            return plain;
        }
        return decryptLegacyXor(encrypted);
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

    private static final Object KS_LOCK = new Object();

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
                return (SecretKey) ks.getKey(KS_ALIAS, null);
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

    private String encryptKeystore(String plain) {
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
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String decryptKeystore(String payload, String fallback) {
        try {
            SecretKey key = getOrCreateKeystoreKey();
            if (key == null) return fallback;
            byte[] combined = Base64.decode(payload, Base64.NO_WRAP);
            if (combined.length < 14) return fallback;
            int ivLen = combined[0] & 0xFF;
            if (ivLen < 8 || combined.length <= 1 + ivLen) return fallback;
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[combined.length - 1 - ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            System.arraycopy(combined, 1 + ivLen, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private String encryptFallbackGcm(String plain) {
        try {
            byte[] iv = new byte[GCM_IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKeySpec keySpec = new SecretKeySpec(getFallbackKey(), "AES");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ct, 0, combined, iv.length, ct.length);
            return GCM_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private String decryptFallbackGcm(String payload, String fallback) {
        try {
            byte[] combined = Base64.decode(payload, Base64.NO_WRAP);
            if (combined.length <= GCM_IV_LEN) return fallback;
            byte[] iv = new byte[GCM_IV_LEN];
            byte[] ct = new byte[combined.length - GCM_IV_LEN];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_LEN);
            System.arraycopy(combined, GCM_IV_LEN, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKeySpec keySpec = new SecretKeySpec(getFallbackKey(), "AES");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return fallback;
        }
    }

    private byte[] getFallbackKey() throws Exception {
        String seed = "TermonVault2026|" + Build.FINGERPRINT + "|" + Build.BOARD + "|" + Build.HARDWARE;
        return MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
    }

    private String decryptLegacyXor(String encrypted) {
        try {
            byte[] data = Base64.decode(encrypted, Base64.NO_WRAP);
            byte[] key = getFallbackKey();
            byte[] out = new byte[data.length];
            for (int i = 0; i < data.length; i++) {
                out[i] = (byte) (data[i] ^ key[i % key.length]);
            }
            return new String(out, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
