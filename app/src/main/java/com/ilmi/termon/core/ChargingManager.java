package com.ilmi.termon.core;

import android.content.Context;
import android.content.SharedPreferences;
import com.ilmi.termon.RootShell;
import com.ilmi.termon.Logger;

public class ChargingManager {
    private static final String PREFS = "charging_prefs";
    private static final String KEY_LIMIT_ENABLED = "charge_limit_80";
    private static final int LIMIT_PERCENT = 80;
    private static final int RESUME_PERCENT = 77;
    private static volatile boolean limitBypassActive = false;

    public static void bypass(boolean enabled) {
        if (!RootHandler.isRooted()) return;
        NodeCapability.loadBypassNode();
        String node = NodeCapability.bypassNode;
        if (node == null || !node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$")) {
            node = "/sys/class/power_supply/battery/bypass_charging";
        }
        String qNode = "'" + node + "'";
        if (enabled) {
            RootShell.cmd(
                "echo 1 > " + qNode + " 2>/dev/null; "
                + "if [ -f /data/local/tmp/tm_bypass_wd.pid ]; then kill $(cat /data/local/tmp/tm_bypass_wd.pid) 2>/dev/null; fi; "
                + "(while pm path com.ilmi.termon >/dev/null 2>&1; do sleep 15; done; "
                + "echo 0 > " + qNode + " 2>/dev/null; rm -f /data/local/tmp/tm_bypass_wd.pid) </dev/null >/dev/null 2>&1 & "
                + "echo $! > /data/local/tmp/tm_bypass_wd.pid; true"
            );
        } else {
            RootShell.cmd(
                "if [ -f /data/local/tmp/tm_bypass_wd.pid ]; then kill $(cat /data/local/tmp/tm_bypass_wd.pid) 2>/dev/null; rm -f /data/local/tmp/tm_bypass_wd.pid; fi; "
                + "echo 0 > " + qNode + " 2>/dev/null; true"
            );
        }
        Logger.add((enabled ? "Bypass ON" : "Bypass OFF") + " (" + node + ")");
    }

    public static void setChargeLimitEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putBoolean(KEY_LIMIT_ENABLED, enabled).apply();
        if (!enabled && limitBypassActive) {
            limitBypassActive = false;
            new Thread(() -> bypass(false)).start();
        }
        Logger.add(enabled ? "Charge Limit 80% ON" : "Charge Limit 80% OFF");
    }

    public static boolean isChargeLimitEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getBoolean(KEY_LIMIT_ENABLED, false);
    }

    public static void enforceChargeLimit(Context context, int batteryPercent) {
        if (context == null || batteryPercent <= 0 || !RootHandler.isRooted()) return;
        if (!isChargeLimitEnabled(context)) return;
        int dynLimit = getChargeLimitPercent(context);
        int dynResume = Math.max(50, dynLimit - 3);
        if (batteryPercent >= dynLimit && !limitBypassActive) {
            limitBypassActive = true;
            bypass(true);
            Logger.add("Charge Limit triggered at " + batteryPercent + "% (target " + dynLimit + "%)");
        } else if (batteryPercent <= dynResume && limitBypassActive) {
            limitBypassActive = false;
            bypass(false);
            Logger.add("Charge Limit resumed at " + batteryPercent + "%");
        }
    }

    public static void setChargeLimitPercent(Context context, int pct) {
        if (context == null) return;
        int clamped = (pct == 85 || pct == 90) ? pct : 80;
        context.getSharedPreferences("termon_charge_prefs", Context.MODE_PRIVATE).edit().putInt("charge_limit_pct", clamped).apply();
    }

    public static int getChargeLimitPercent(Context context) {
        if (context == null) return 80;
        return context.getSharedPreferences("termon_charge_prefs", Context.MODE_PRIVATE).getInt("charge_limit_pct", 80);
    }

}
