package com.ilmi.termon.security;

import android.content.Context;
import android.util.Log;
import com.ilmi.termon.BuildConfig;
import com.ilmi.termon.NativeBridge;

public class SecurityManager {
    private static final String TAG = "SecurityManager";
    private static volatile boolean initialized = false;
    private static volatile boolean compromised = false;

    public static void init(Context context) {
        if (initialized) return;
        if (context == null) return;

        Log.d(TAG, "Initializing security...");
        boolean failed = false;

        if (!SignatureChecker.verify(context)) {
            Log.w(TAG, "WARNING: Signature verification failed!");
            if (!BuildConfig.DEBUG) {
                failed = true;
            }
        } else {
            Log.d(TAG, "Signature verified");
        }

        try {
            boolean nativeInit = NativeBridge.init(context);
            if (nativeInit) {
                Log.d(TAG, "Native security initialized");

                if (!NativeBridge.verifyIntegrity()) {
                    Log.w(TAG, "Native integrity check FAILED!");
                    if (!BuildConfig.DEBUG) failed = true;
                }

                if (!NativeBridge.verifyLibraryCRC()) {
                    Log.w(TAG, "Library CRC check FAILED!");
                    if (!BuildConfig.DEBUG) failed = true;
                }
            } else {
                Log.w(TAG, "Native init failed - possible tampering!");
                if (!BuildConfig.DEBUG) failed = true;
            }
        } catch (Throwable e) {
            Log.w(TAG, "Native bridge error: " + e.getMessage());
            if (!BuildConfig.DEBUG) failed = true;
        }

        new SecurePrefs(context, "secure_prefs");
        checkRootStatus();

        compromised = failed;
        initialized = !failed;
        if (initialized) {
            Log.d(TAG, "Security initialized");
        } else {
            Log.e(TAG, "Security initialization failed closed");
        }
    }

    private static void checkRootStatus() {
        String[] rootPaths = {
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su"
        };

        for (String path : rootPaths) {
            java.io.File file = new java.io.File(path);
            if (file.exists()) {
                Log.d(TAG, "Root detected at: " + path);
            }
        }
    }

    public static boolean isSecure() {
        return initialized && !compromised && SignatureChecker.isAppValid();
    }

    public static boolean isCompromised() {
        return compromised;
    }

    public static String getThermalStatusNative() {
        try {
            return NativeBridge.getThermalStatus();
        } catch (Exception e) {
            return "unavailable";
        }
    }

    public static String getGpuStatusNative() {
        try {
            return NativeBridge.getGpuStatus();
        } catch (Exception e) {
            return "unavailable";
        }
    }
}
