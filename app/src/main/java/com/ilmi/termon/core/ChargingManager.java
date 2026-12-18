package com.ilmi.termon.core;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Looper;
import android.os.SystemClock;
import com.ilmi.termon.Logger;
import com.ilmi.termon.config.ProfileState;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChargingManager {
    private static final String PREFS = "charging_prefs";
    private static final String KEY_LIMIT_ENABLED = "charge_limit_80";
    private static final String BYPASS_WD_PID = "/data/adb/termon_bypass_wd.pid";
    private static final String BYPASS_WD_MARKER = "termon_bypass_wd";
    private static final int LIMIT_PERCENT = 80;
    private static final int RESUME_PERCENT = 77;
    private static volatile boolean limitBypassActive = false;
    private static volatile long lastLimitApplyMs = 0L;
    private static final long LIMIT_REAPPLY_COOLDOWN_MS = 15000L;
    private static final class VerifiedBypassCache {
        final String candidate;
        final String verifiedNode;
        VerifiedBypassCache(String candidate, String verifiedNode) {
            this.candidate = candidate;
            this.verifiedNode = verifiedNode;
        }
    }
    private static volatile VerifiedBypassCache verifiedCache = null;
    private static final AtomicBoolean verifyingNode = new AtomicBoolean(false);
    private static volatile long lastRescanMs = 0L;
    private static final long RESCAN_COOLDOWN_MS = 10000L;
    private static final AtomicBoolean rescanningNode = new AtomicBoolean(false);
    private static volatile boolean scanCompletedThisBoot = false;
    private static final Object SCAN_LOCK = new Object();

    public static void prewarmVerifiedBypassNode(String node) {
        if (isValidBypassPath(node)) {
            verifiedCache = new VerifiedBypassCache(node, node);
        }
    }

    private static void triggerAsyncVerify(final String candidate) {
        if (!verifyingNode.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                if (!RootHandler.isRooted()) return;
                String checkOut = RootHandler.executeCommand("[ -f '" + candidate + "' ] && [ -w '" + candidate + "' ] && echo 1 || echo 0");
                if (checkOut != null) {
                    String trimmed = checkOut.trim();
                    if ("1".equals(trimmed)) {
                        verifiedCache = new VerifiedBypassCache(candidate, candidate);
                    } else if ("0".equals(trimmed)) {
                        verifiedCache = new VerifiedBypassCache(candidate, null);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                verifyingNode.set(false);
            }
        }, "termon-bypass-verify");
        t.setDaemon(true);
        t.start();
    }

    private static boolean isValidBypassPath(String node) {
        return node != null && !node.contains("..") && node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$");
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

    private static void triggerAsyncRescan() {
        if (!rescanningNode.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                if (!RootHandler.isRooted()) return;
                synchronized (SCAN_LOCK) {
                    CapabilityScanner.scan();
                    NodeCapability.loadBypassNode();
                    scanCompletedThisBoot = true;
                }
            } catch (Throwable ignored) {
            } finally {
                rescanningNode.set(false);
            }
        }, "termon-bypass-rescan");
        t.setDaemon(true);
        t.start();
    }

    private static String resolveVerifiedBypassNode(boolean allowRescan) {
        if (!RootHandler.isRooted()) return null;
        NodeCapability.loadBypassNode();
        String candidate = NodeCapability.bypassNode;
        if (!NodeCapability.bypassSupported || !isValidBypassPath(candidate)) {
            long now = android.os.SystemClock.elapsedRealtime();
            boolean shouldScan = !scanCompletedThisBoot || (allowRescan && (now - lastRescanMs) >= RESCAN_COOLDOWN_MS);
            if (shouldScan) {
                lastRescanMs = now;
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    triggerAsyncRescan();
                } else {
                    synchronized (SCAN_LOCK) {
                        CapabilityScanner.scan();
                        NodeCapability.loadBypassNode();
                        scanCompletedThisBoot = true;
                    }
                    candidate = NodeCapability.bypassNode;
                }
            }
            if (!NodeCapability.bypassSupported || !isValidBypassPath(candidate)) {
                verifiedCache = new VerifiedBypassCache(null, null);
                return null;
            }
        }
        VerifiedBypassCache cache = verifiedCache;
        if (cache != null && candidate.equals(cache.candidate)) {
            if (cache.verifiedNode != null || !allowRescan) {
                return cache.verifiedNode;
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            triggerAsyncVerify(candidate);
            return null;
        }
        String checkOut = RootHandler.executeCommand("[ -f '" + candidate + "' ] && [ -w '" + candidate + "' ] && echo 1 || echo 0");
        if (checkOut != null) {
            String trimmed = checkOut.trim();
            if ("1".equals(trimmed)) {
                verifiedCache = new VerifiedBypassCache(candidate, candidate);
                return candidate;
            }
            if ("0".equals(trimmed)) {
                verifiedCache = new VerifiedBypassCache(candidate, null);
                return null;
            }
        }
        return null;
    }

    public static boolean isBypassSupported() {
        return isBypassSupported(false);
    }

    public static boolean isBypassSupported(boolean forceRescan) {
        return resolveVerifiedBypassNode(forceRescan) != null;
    }

    public static boolean isKnownUnsupported() {
        if (!RootHandler.isRooted()) return false;
        VerifiedBypassCache cache = verifiedCache;
        return (scanCompletedThisBoot && !NodeCapability.bypassSupported)
            || (cache != null && cache.verifiedNode == null);
    }

    private static String buildSafeKillWatchdogCmd() {
        return "if [ -f '" + BYPASS_WD_PID + "' ]; then "
            + "p=$(cat '" + BYPASS_WD_PID + "' 2>/dev/null); "
            + "case \"$p\" in ''|*[!0-9]*) ;; *) "
            + "if [ -r \"/proc/$p/cmdline\" ] && grep -qa '" + BYPASS_WD_MARKER + "' \"/proc/$p/cmdline\" 2>/dev/null; then kill \"$p\" 2>/dev/null; fi ;; esac; "
            + "rm -f '" + BYPASS_WD_PID + "'; fi; "
            + "for d in /proc/[0-9]*; do "
            + "pid=${d#/proc/}; [ \"$pid\" = \"$$\" ] && continue; "
            + "if [ -r \"$d/cmdline\" ] && grep -qa '" + BYPASS_WD_MARKER + "' \"$d/cmdline\" 2>/dev/null; then kill \"$pid\" 2>/dev/null; fi; "
            + "done; ";
    }

    public static synchronized boolean bypass(boolean enabled) {
        if (!RootHandler.isRooted()) return false;
        String node = resolveVerifiedBypassNode(enabled);
        if (node == null) {
            limitBypassActive = false;
            if (!enabled) {
                RootHandler.executeCommand(buildSafeKillWatchdogCmd());
            }
            Logger.add("Bypass skipped: no writable bypass node on kernel");
            return false;
        }
        boolean enablePolarity = isEnablePolarityNode(node);
        String bypassVal = enablePolarity ? "0" : "1";
        String normalVal = enablePolarity ? "1" : "0";
        String qNode = "'" + node + "'";
        String killWd = buildSafeKillWatchdogCmd();
        if (enabled) {
            String wdScript = "'echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null || echo $$ > /acct/tasks 2>/dev/null; "
                + "(umask 077; echo $$ > \"$4\"); "
                + "while [ -d \"/proc/$1\" ]; do sleep 15; done; "
                + "echo \"$2\" > \"$3\" 2>/dev/null; rm -f \"$4\"' ";
            String wdArgs = BYPASS_WD_MARKER + " " + android.os.Process.myPid() + " " + normalVal + " " + qNode + " '" + BYPASS_WD_PID + "'";
            String verifyCond = enablePolarity
                ? "[ \"$rb\" = \"0\" ] || [ \"$rb\" = \"disabled\" ]"
                : "[ \"$rb\" = \"1\" ] || [ \"$rb\" = \"enabled\" ]";
            String cmd =
                "if [ -w " + qNode + " ] && echo " + bypassVal + " > " + qNode + " 2>/dev/null; then "
                + "rb=$(cat " + qNode + " 2>/dev/null | tr -d '\\r\\n '); "
                + "if " + verifyCond + "; then "
                + killWd
                + "if command -v setsid >/dev/null 2>&1; then "
                + "setsid sh -c " + wdScript + wdArgs + " </dev/null >/dev/null 2>&1 & "
                + "else "
                + "sh -c " + wdScript + wdArgs + " </dev/null >/dev/null 2>&1 & "
                + "fi; "
                + "i=0; while [ $i -lt 5 ] && [ ! -s '" + BYPASS_WD_PID + "' ]; do sleep 0.1 2>/dev/null || usleep 100000 2>/dev/null || break; i=$((i+1)); done; "
                + "(umask 077; [ -s '" + BYPASS_WD_PID + "' ] || echo $! > '" + BYPASS_WD_PID + "'); "
                + "echo __TERMON_BP_OK__; "
                + "else echo __TERMON_BP_DENIED__; fi; "
                + "else echo __TERMON_BP_DENIED__; fi";
            String out = RootHandler.executeCommand(cmd);
            if (out == null || !out.contains("__TERMON_BP_OK__")) {
                boolean denied = out != null
                    && !out.trim().isEmpty()
                    && !out.contains("Root not available")
                    && out.contains("__TERMON_BP_DENIED__");
                if (denied) {
                    verifiedCache = new VerifiedBypassCache(node, null);
                    Logger.add("Bypass rejected by kernel (" + node + ")");
                } else {
                    Logger.add("Bypass shell timeout or root error (" + node + ")");
                }
                limitBypassActive = false;
                return false;
            }
            Logger.add("Bypass ON (" + node + ")");
            return true;
        } else {
            String out = RootHandler.executeCommand(
                killWd
                + "if [ -w " + qNode + " ] && echo " + normalVal + " > " + qNode + " 2>/dev/null; then "
                + "echo __TERMON_BP_OFF_OK__; "
                + "else echo __TERMON_BP_OFF_FAIL__; fi"
            );
            if (out == null || !out.contains("__TERMON_BP_OFF_OK__")) {
                Logger.add("Bypass OFF failed (" + node + ")");
                return false;
            }
            limitBypassActive = false;
            Logger.add("Bypass OFF (" + node + ")");
            return true;
        }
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
        if (!enabled) {
            boolean shouldRelease = false;
            synchronized (ChargingManager.class) {
                if (limitBypassActive) {
                    if (ProfileState.isBypassEnabled(context)) {
                        limitBypassActive = false;
                    } else {
                        shouldRelease = true;
                    }
                }
            }
            if (shouldRelease) {
                new Thread(() -> {
                    synchronized (ChargingManager.class) {
                        if (limitBypassActive && !ProfileState.isBypassEnabled(context)) {
                            if (bypass(false)) {
                                limitBypassActive = false;
                            }
                        }
                    }
                }).start();
            }
        }
        Logger.add(enabled ? "Charge Limit ON" : "Charge Limit OFF");
    }

    public static boolean isChargeLimitEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getBoolean(KEY_LIMIT_ENABLED, false);
    }

    private static boolean isDeviceActivelyCharging(Context context, String node) {
        boolean plugged = false;
        boolean chargingStatus = false;
        try {
            Intent bi = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int plug = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                plugged = plug != 0;
                chargingStatus = status == BatteryManager.BATTERY_STATUS_CHARGING;
            }
        } catch (Throwable ignored) {}
        if (!plugged) return false;
        if (chargingStatus) return true;
        if (node != null && isValidBypassPath(node)) {
            String val = RootHandler.readThermalNode(node);
            if (val != null && !"N/A".equals(val)) {
                String trimmed = val.trim();
                String normalVal = isEnablePolarityNode(node) ? "1" : "0";
                if (normalVal.equals(trimmed)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void enforceChargeLimit(Context context, int batteryPercent) {
        enforceChargeLimit(context, batteryPercent, false);
    }

    public static void enforceChargeLimit(Context context, int batteryPercent, boolean forceReapply) {
        if (context == null || batteryPercent <= 0 || !RootHandler.isRooted()) return;
        if (!isChargeLimitEnabled(context)) return;
        String node = resolveVerifiedBypassNode(false);
        if (node == null) {
            if (isKnownUnsupported()) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LIMIT_ENABLED, false).apply();
            }
            return;
        }
        int dynLimit = getChargeLimitPercent(context);
        int dynResume = Math.max(50, dynLimit - 3);
        if (batteryPercent >= dynLimit) {
            synchronized (ChargingManager.class) {
                long now = SystemClock.elapsedRealtime();
                boolean shouldApply = !limitBypassActive
                    || forceReapply
                    || ((now - lastLimitApplyMs) >= LIMIT_REAPPLY_COOLDOWN_MS && isDeviceActivelyCharging(context, node));
                if (shouldApply) {
                    boolean wasActive = limitBypassActive;
                    if (bypass(true)) {
                        limitBypassActive = true;
                        lastLimitApplyMs = now;
                        Logger.add((wasActive ? "Charge Limit re-applied at " : "Charge Limit triggered at ") + batteryPercent + "% (target " + dynLimit + "%)");
                    } else {
                        limitBypassActive = false;
                        if (isKnownUnsupported()) {
                            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LIMIT_ENABLED, false).apply();
                        }
                    }
                }
            }
        } else if (batteryPercent <= dynResume) {
            synchronized (ChargingManager.class) {
                if (limitBypassActive) {
                    if (!ProfileState.isBypassEnabled(context)) {
                        if (bypass(false)) {
                            limitBypassActive = false;
                            Logger.add("Charge Limit resumed at " + batteryPercent + "%");
                        }
                    } else {
                        limitBypassActive = false;
                        Logger.add("Charge Limit released at " + batteryPercent + "% (manual bypass active)");
                    }
                }
            }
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
