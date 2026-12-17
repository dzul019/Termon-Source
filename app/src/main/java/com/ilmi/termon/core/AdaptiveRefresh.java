package com.ilmi.termon.core;

import android.content.Context;
import android.provider.Settings;
import com.ilmi.termon.security.SecurityToolkit;

public class AdaptiveRefresh {
    public static void hz60() {
        setRate(60);
    }

    public static void hz120() {
        setRate(120);
    }

    public static void setRate(int hz) {
        setRateVerified(null, hz);
    }

    public static boolean setRateVerified(Context ctx, int hz) {
        int clamped = Math.max(60, Math.min(144, hz));
        String v = clamped + ".0";
        String cmd = "settings put system peak_refresh_rate " + v + " 2>/dev/null; "
            + "settings put system min_refresh_rate " + v + " 2>/dev/null; "
            + "settings put system user_refresh_rate " + clamped + " 2>/dev/null; "
            + "settings get system peak_refresh_rate 2>/dev/null";
        String out;
        if (RootHandler.isRooted() || SecurityToolkit.isRootAvailable()) {
            out = SecurityToolkit.runRootCmd(cmd);
        } else if (ShizukuBridge.isReady()) {
            out = ShizukuBridge.exec(cmd);
        } else {
            return false;
        }
        if (matchesTargetHz(out, clamped)) {
            return true;
        }
        if (ctx != null) {
            try {
                float cur = Settings.System.getFloat(ctx.getContentResolver(), "peak_refresh_rate", -1f);
                if (cur > 0f && Math.abs(cur - clamped) <= 1.5f) {
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static boolean matchesTargetHz(String out, int targetHz) {
        if (out == null) return false;
        String trimmed = out.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed)) return false;
        try {
            String[] lines = trimmed.split("\\r?\\n");
            String last = lines[lines.length - 1].trim();
            float applied = Float.parseFloat(last);
            return Math.abs(applied - targetHz) <= 1.5f;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
