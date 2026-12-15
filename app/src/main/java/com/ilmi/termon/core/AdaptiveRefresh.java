package com.ilmi.termon.core;

import com.ilmi.termon.utils.RootSession;

public class AdaptiveRefresh {
    public static void hz60() {
        setRate(60);
    }

    public static void hz120() {
        setRate(120);
    }

    public static void setRate(int hz) {
        int clamped = Math.max(60, Math.min(144, hz));
        String v = clamped + ".0";
        String cmd = "settings put system peak_refresh_rate " + v + " 2>/dev/null; "
            + "settings put system min_refresh_rate " + v + " 2>/dev/null; "
            + "settings put system user_refresh_rate " + v + " 2>/dev/null; true";
        if (RootHandler.isRooted()) RootSession.exec(cmd);
        else ShizukuBridge.exec(cmd);
    }
}
