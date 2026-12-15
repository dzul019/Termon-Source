package com.ilmi.termon.config;

import android.content.Context;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.security.SecurePrefs;

public class WorkerConfig {
    private static final String PREFS_NAME = "worker_config";
    private static final String KEY_WORKER_URL = "worker_url";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_ENABLED = "worker_enabled";
    private static final String KEY_USE_OPENROUTER = "use_openrouter";

    private final SecurePrefs securePrefs;

    private static String getDefaultWorkerUrl() {
        try {
            return NativeBridge.getNativeConfig(0);
        } catch (UnsatisfiedLinkError e) {
            return "";
        }
    }

    private static String getDefaultApiKey() {
        try {
            return NativeBridge.getNativeConfig(1);
        } catch (UnsatisfiedLinkError e) {
            return "";
        }
    }

    public WorkerConfig(Context context) {
        securePrefs = new SecurePrefs(context, PREFS_NAME);
    }

    public void setWorkerUrl(String url) {
        if (url != null && !url.isEmpty()) {
            securePrefs.putString(KEY_WORKER_URL, url);
        }
    }

    public String getWorkerUrl() {
        String saved = securePrefs.getString(KEY_WORKER_URL, "");
        if (!saved.isEmpty()) return saved;
        return getDefaultWorkerUrl();
    }

    public void setApiKey(String apiKey) {
        if (apiKey != null && !apiKey.isEmpty()) {
            securePrefs.putString(KEY_API_KEY, apiKey);
        }
    }

    public String getApiKey() {
        String key = securePrefs.getString(KEY_API_KEY, "");
        if (!key.isEmpty()) return key;
        return getDefaultApiKey();
    }

    public void setEnabled(boolean enabled) {
        securePrefs.putBoolean(KEY_ENABLED, enabled);
    }

    public boolean isEnabled() {
        return securePrefs.getBoolean(KEY_ENABLED, true);
    }

    public void setUseOpenRouter(boolean useOpenRouter) {
        securePrefs.putBoolean(KEY_USE_OPENROUTER, useOpenRouter);
    }

    public boolean useOpenRouter() {
        return securePrefs.getBoolean(KEY_USE_OPENROUTER, false);
    }

    public boolean isConfigured() {
        String url = getWorkerUrl();
        return url != null && !url.isEmpty();
    }

    public void clear() {
        securePrefs.clear();
    }
}
