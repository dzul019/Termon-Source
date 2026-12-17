package com.ilmi.termon.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import com.ilmi.termon.Logger;
import com.ilmi.termon.RootShell;
import java.io.File;
import java.util.Locale;

public class ChargingManager {
    private static final String PREFS = "charging_prefs";
    private static final String KEY_LIMIT_ENABLED = "charge_limit_80";
    private static final String BYPASS_WD_PID = "/data/adb/termon_bypass_wd.pid";
    private static final int LIMIT_PERCENT = 80;
    private static final int RESUME_PERCENT = 77;
    private static volatile boolean limitBypassActive = false;
    private static volatile String cachedVerifiedNode = null;
    private static volatile boolean cachedVerifiedChecked = false;

    private static boolean isValidBypassPath(String node) {
        return node != null && node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$");
    }

    private static boolean isEnablePolarityNode(String node) {
        if (node == null) return false;
        int slash = node.lastIndexOf('/');
        String base = (slash >= 0 ? node.substring(slash + 1) : node).toLowerCase(Locale.US);
        if (base.contains("disable") || base.contains("bypass") || base.contains("suspend")) {
            return false;
        }
        return base.contains("enable");
    }

    private static String resolveVerifiedBypassNode() {
        if (!RootHandler.isRooted()) return null;
        NodeCapability.loadBypassNode();
        String candidate = NodeCapability.bypassNode;
        if (!NodeCapability.bypassSupported || !isValidBypassPath(candidate)) {
            cachedVerifiedNode = null;
            cachedVerifiedChecked = true;
            return null;
        }
        if (cachedVerifiedChecked && candidate.equals(cachedVerifiedNode)) {
            return cachedVerifiedNode;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            File f = new File(candidate);
            if (f.exists() && f.isFile()) {
                return candidate;
            }
            return cachedVerifiedNode != null && cachedVerifiedNode.equals(candidate) ? candidate : null;
        }
        String checkOut = RootHandler.executeCommand("[ -f '" + candidate + "' ] && [ -w '" + candidate + "' ] && echo 1");
        boolean writable = checkOut != null && checkOut.trim().equals("1");
        cachedVerifiedChecked = true;
        cachedVerifiedNode = writable ? candidate : null;
        return cachedVerifiedNode;
    }

    public static boolean isBypassSupported() {
        return resolveVerifiedBypassNode() != null;
    }

    private static String buildSafeKillWatchdogCmd() {
        return "if [ -f '" + BYPASS_WD_PID + "' ]; then "
            + "p=$(cat '" + BYPASS_WD_PID + "' 2>/dev/null); "
            + "case \"$p\" in ''|*[!0-9]*) ;; *) "
            + "if [ -r \"/proc/$p/cmdline\" ] && grep -qa 'sh' \"/proc/$p/cmdline\" 2>/dev/null; then kill \"$p\" 2>/dev/null; fi ;; esac; "
            + "rm -f '" + BYPASS_WD_PID + "'; fi; ";
    }

    public static void bypass(boolean enabled) {
        if (!RootHandler.isRooted()) return;
        String node = resolveVerifiedBypassNode();
        if (node == null) {
            limitBypassActive = false;
            Logger.add("Bypass skipped: no writable bypass node on kernel");
            return;
        }
        boolean enablePolarity = isEnablePolarityNode(node);
        String bypassVal = enablePolarity ? "0" : "1";
        String normalVal = enablePolarity ? "1" : "0";
        String qNode = "'" + node + "'";
        String killWd = buildSafeKillWatchdogCmd();
        if (enabled) {
            RootShell.cmd(
                "if [ -w " + qNode + " ] && echo " + bypassVal + " > " + qNode + " 2>/dev/null; then "
                + killWd
                + "(while pm path com.ilmi.termon >/dev/null 2>&1; do sleep 15; done; "
                + "echo " + normalVal + " > " + qNode + " 2>/dev/null; rm -f '" + BYPASS_WD_PID + "') </dev/null >/dev/null 2>&1 & "
                + "(umask 077; echo $! > '" + BYPASS_WD_PID + "'); fi"
            );
        } else {
            RootShell.cmd(
                killWd
                + "[ -w " + qNode + " ] && echo " + normalVal + " > " + qNode + " 2>/dev/null"
            );
        }
        Logger.add((enabled ? "Bypass ON" : "Bypass OFF") + " (" + node + ")");
    }

    public static void setChargeLimitEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (enabled && !isBypassSupported()) {
            sp.edit().putBoolean(KEY_LIMIT_ENABLED, false).apply();
            Logger.add("Charge Limit rejected: kernel does not support bypass charging");
            return;
        }
        sp.edit().putBoolean(KEY_LIMIT_ENABLED, enabled).apply();
        if (!enabled && limitBypassActive) {
            limitBypassActive = false;
            new Thread(() -> bypass(false)).start();
        }
        Logger.add(enabled ? "Charge Limit ON" : "Charge Limit OFF");
    }

    public static boolean isChargeLimitEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getBoolean(KEY_LIMIT_ENABLED, false);
    }

    public static void enforceChargeLimit(Context context, int batteryPercent) {
        if (context == null || batteryPercent <= 0 || !RootHandler.isRooted()) return;
        if (!isChargeLimitEnabled(context)) return;
        if (!isBypassSupported()) return;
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
