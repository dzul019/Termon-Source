package com.ilmi.termon.security;

import android.content.Context;
import android.util.Log;
import com.ilmi.termon.NativeBridge;

public class SecurityManager {
    private static final String TAG = "SecurityManager";
    private static boolean initialized = false;

    public static void init(Context context) {
        if (initialized) return;

        Log.d(TAG, "Initializing security...");

        if (!SignatureChecker.verify(context)) {
            Log.w(TAG, "WARNING: Signature verification failed!");
        } else {
            Log.d(TAG, "Signature verified ✓");
        }

        try {
            boolean nativeInit = NativeBridge.init(context);
            if (nativeInit) {
                Log.d(TAG, "Native security initialized ✓");

                if (!NativeBridge.verifyIntegrity()) {
                    Log.w(TAG, "Native integrity check FAILED!");
                }

                if (!NativeBridge.verifyLibraryCRC()) {
                    Log.w(TAG, "Library CRC check FAILED!");
                }

                if (NativeBridge.detectDebug()) {
                    Log.w(TAG, "Debugger detected!");
                }
                if (NativeBridge.detectFrida()) {
                    Log.w(TAG, "Frida detected!");
                }
                if (NativeBridge.detectHook()) {
                    Log.w(TAG, "Hook framework detected!");
                }

                if (NativeBridge.wasTampered()) {
                    Log.w(TAG, "Previous tamper detected - wiping data!");
                    NativeBridge.triggerSelfDestruct("Recurring tamper");
                }
            } else {
                Log.w(TAG, "Native init failed - possible tampering!");
            }
        } catch (Throwable e) {
            Log.w(TAG, "Native bridge error: " + e.getMessage());
        }

        new SecurePrefs(context, "secure_prefs");
        checkRootStatus();

        initialized = true;
        Log.d(TAG, "Security initialized ✓");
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
        return initialized && SignatureChecker.isAppValid();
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
