package com.ilmi.termon.config;

import android.content.Context;
import android.content.SharedPreferences;
import com.ilmi.termon.security.SecurePrefs;

public class ScreenApiConfig {
    private static final String PREF = "termon_screen_api_cfg";
    private static final String VAULT = "termon_screen_api_vault";
    private static final String K_KEY = "screen_api_key";
    private static final String K_URL = "screen_base_url";
    private static final String K_MODEL = "screen_model";

    private static volatile SecurePrefs cachedVault;

    private static SecurePrefs vault(Context ctx) {
        SecurePrefs v = cachedVault;
        if (v == null) {
            synchronized (ScreenApiConfig.class) {
                v = cachedVault;
                if (v == null) {
                    v = new SecurePrefs(ctx.getApplicationContext(), VAULT);
                    cachedVault = v;
                }
            }
        }
        return v;
    }

    public static boolean isConfigured(Context ctx) {
        if (ctx == null) return false;
        String k = getApiKey(ctx);
        String u = getBaseUrl(ctx);
        String m = getModel(ctx);
        return !k.isEmpty() && !u.isEmpty() && !m.isEmpty();
    }

    public static String getApiKey(Context ctx) {
        if (ctx == null) return "";
        String enc = vault(ctx).getString(K_KEY, "").trim();
        if (!enc.isEmpty()) return enc;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String legacy = sp.getString(K_KEY, "").trim();
        if (!legacy.isEmpty()) {
            vault(ctx).putString(K_KEY, legacy);
            sp.edit().remove(K_KEY).apply();
            return legacy;
        }
        return "";
    }

    public static String getBaseUrl(Context ctx) {
        if (ctx == null) return "";
        return ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(K_URL, "").trim();
    }

    public static String getModel(Context ctx) {
        if (ctx == null) return "";
        return ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(K_MODEL, "").trim();
    }

    public static void save(Context ctx, String apiKey, String baseUrl, String model) {
        if (ctx == null) return;
        vault(ctx).putString(K_KEY, apiKey != null ? apiKey.trim() : "");
        ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .remove(K_KEY)
            .putString(K_URL, baseUrl != null ? baseUrl.trim() : "")
            .putString(K_MODEL, model != null ? model.trim() : "")
            .apply();
    }

    public static void clear(Context ctx) {
        if (ctx == null) return;
        vault(ctx).clear();
        ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply();
    }
}
