package com.ilmi.termon.core;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.security.SecurityToolkit;
import com.ilmi.termon.utils.Lang;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DailyPerfEngine {
    public static final String PREFS = "termon_daily_perf_prefs";
    public static final String KEY_CHARGE_ALARM_ON = "charge_alarm_on";
    public static final String KEY_CHARGE_ALARM_PCT = "charge_alarm_pct";
    public static final String KEY_THERMAL_GUARD_ON = "thermal_guard_on";
    public static final String KEY_THERMAL_LIMIT_C = "thermal_limit_c";
    public static final String KEY_FROZEN_APPS = "frozen_apps_set";
    public static final String KEY_ANTI_FC_ON = "anti_fc_enabled";
    public static final String KEY_KILL_SCREEN_OFF = "kill_on_screen_off";
    public static final String KEY_RAM_THRESH_PCT = "smart_ram_thresh_pct";

    private static final String CH_GUARD = "termon_guard_alerts";
    private static final long RAM_TRIM_COOLDOWN_MS = 120_000L;
    private static final ExecutorService BG_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-daily-perf");
        t.setDaemon(true);
        return t;
    });
    private static volatile long lastChargeAlarmMs = 0L;
    private static volatile boolean chargeAlarmFiredThisCycle = false;
    private static volatile Ringtone activeAlarmRingtone;
    private static final android.os.Handler ALARM_HANDLER = new android.os.Handler(Looper.getMainLooper());
    private static final Runnable STOP_ALARM_TASK = DailyPerfEngine::stopActiveAlarmRingtone;
    private static volatile long lastThermalCooldownMs = 0L;
    private static volatile String lastAppliedPerAppPkg = "";
    private static volatile int lastAppliedPerAppHz = -1;
    private static volatile long lastAntiFcMs = 0L;
    private static volatile boolean lastScreenInteractive = true;

    private static boolean isRootAvailableSafe() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            BG_EXEC.execute(SecurityToolkit::isRootAvailable);
            return RootHandler.isRooted();
        }
        return RootHandler.isRooted() || SecurityToolkit.isRootAvailable();
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isChargeAlarmEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_CHARGE_ALARM_ON, false);
    }

    public static void setChargeAlarmEnabled(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_CHARGE_ALARM_ON, on).apply();
    }

    public static int getChargeAlarmPct(Context ctx) {
        return ctx != null ? prefs(ctx).getInt(KEY_CHARGE_ALARM_PCT, 80) : 80;
    }

    public static void setChargeAlarmPct(Context ctx, int pct) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_CHARGE_ALARM_PCT, Math.max(70, Math.min(95, pct))).apply();
    }

    public static boolean isThermalGuardEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_THERMAL_GUARD_ON, true);
    }

    public static void setThermalGuardEnabled(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_THERMAL_GUARD_ON, on).apply();
    }

    public static int getThermalLimitC(Context ctx) {
        return ctx != null ? prefs(ctx).getInt(KEY_THERMAL_LIMIT_C, 40) : 40;
    }

    public static void setThermalLimitC(Context ctx, int c) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_THERMAL_LIMIT_C, Math.max(38, Math.min(45, c))).apply();
    }

    public static int getAppTargetHz(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.isEmpty()) return 0;
        return prefs(ctx).getInt("app_hz_" + pkg, 0);
    }

    public static void setAppTargetHz(Context ctx, String pkg, int hz) {
        if (ctx == null || pkg == null || pkg.isEmpty()) return;
        prefs(ctx).edit().putInt("app_hz_" + pkg, hz).apply();
    }

    public static Set<String> getFrozenApps(Context ctx) {
        if (ctx == null) return new HashSet<>();
        Set<String> s = prefs(ctx).getStringSet(KEY_FROZEN_APPS, null);
        return s != null ? new HashSet<>(s) : new HashSet<>();
    }

    public static boolean isAppFrozen(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return false;
        return getFrozenApps(ctx).contains(pkg);
    }

    public static boolean isProtectedCorePkg(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (ctx != null && pkg.equals(ctx.getPackageName())) return true;
        String low = pkg.toLowerCase(Locale.US);
        return low.contains("shizuku") || low.contains("systemui") || low.contains("launcher")
            || low.contains("inputmethod") || low.contains("keyboard") || low.equals("android");
    }

    public static boolean setAppBackgroundFrozen(Context ctx, String pkg, boolean freeze) {
        if (freeze && isProtectedCorePkg(ctx, pkg)) return false;
        if (ctx == null || pkg == null || !pkg.matches("^[a-zA-Z0-9._]+$")) return false;
        boolean rooted = isRootAvailableSafe();
        boolean shz = !rooted && ShizukuBridge.isReady();
        if (!rooted && !shz) return false;

        final Context app = ctx.getApplicationContext();
        final String cmd = freeze
            ? ("am set-standby-bucket " + pkg + " restricted 2>/dev/null; "
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND ignore 2>/dev/null; "
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND ignore 2>/dev/null; "
                + "cmd appops set " + pkg + " WAKE_LOCK ignore 2>/dev/null; "
                + "am force-stop " + pkg + " 2>/dev/null; true")
            : ("am set-standby-bucket " + pkg + " active 2>/dev/null; "
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND allow 2>/dev/null; "
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null; "
                + "cmd appops set " + pkg + " WAKE_LOCK allow 2>/dev/null; true");
        if (Looper.myLooper() == Looper.getMainLooper()) {
            BG_EXEC.execute(() -> {
                boolean ok = rooted ? (SecurityToolkit.runRootCmd(cmd) != null) : (ShizukuBridge.exec(cmd) != null);
                if (ok) {
                    Set<String> set = getFrozenApps(app);
                    if (freeze) set.add(pkg);
                    else set.remove(pkg);
                    prefs(app).edit().putStringSet(KEY_FROZEN_APPS, set).apply();
                }
            });
            return true;
        }
        boolean ok = rooted ? (SecurityToolkit.runRootCmd(cmd) != null) : (ShizukuBridge.exec(cmd) != null);
        if (ok) {
            Set<String> set = getFrozenApps(app);
            if (freeze) set.add(pkg);
            else set.remove(pkg);
            prefs(app).edit().putStringSet(KEY_FROZEN_APPS, set).apply();
        }
        return ok;
    }

    public static void applyPerAppRefreshIfConfigured(Context ctx, String fgPkg) {
        if (ctx == null || fgPkg == null || fgPkg.isEmpty()) return;
        if (GameDetector.isGamePackage(ctx, fgPkg)) return;
        if (fgPkg.equals(lastAppliedPerAppPkg)) return;
        boolean rooted = isRootAvailableSafe();
        boolean shz = !rooted && ShizukuBridge.isReady();
        if (!rooted && !shz) return;
        int panelMax = ShizukuBridge.getPanelMaxRefreshHz(ctx);
        if (panelMax <= 65) return;
        int customHz = getAppTargetHz(ctx, fgPkg);
        if (customHz <= 0) {
            if (lastAppliedPerAppHz > 0) {
                int userHz = ctx.getSharedPreferences("termon_hz_prefs", Context.MODE_PRIVATE).getInt("refresh_hz", 60);
                AdaptiveRefresh.setRate(userHz);
                lastAppliedPerAppHz = -1;
            }
            lastAppliedPerAppPkg = fgPkg;
            return;
        }
        int maxHz = ShizukuBridge.getPanelMaxRefreshHz(ctx);
        int target = Math.min(maxHz, customHz);
        lastAppliedPerAppPkg = fgPkg;
        lastAppliedPerAppHz = target;
        AdaptiveRefresh.setRate(target);
    }

    public static String forceCooldownNow(Context ctx) {
        if (ctx == null) return Lang.t("Context unavailable", "Context tidak tersedia");
        ProfileState.setSmartModeEnabled(ctx, false);
        ProfileState.setMode(ctx, ProfileState.MODE_COOL);
        ProfileState.setGamingBoostEnabled(ctx, false);
        ProfileState.syncAllSurfaces(ctx);

        int maxHz = ShizukuBridge.getPanelMaxRefreshHz(ctx);
        if (maxHz > 65) {
            ctx.getSharedPreferences("termon_hz_prefs", Context.MODE_PRIVATE).edit().putInt("refresh_hz", 60).apply();
            BG_EXEC.execute(() -> AdaptiveRefresh.setRate(60));
        }

        boolean rooted = isRootAvailableSafe();
        boolean shz = !rooted && ShizukuBridge.isReady();
        if (rooted) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                BG_EXEC.execute(() -> {
                    try { GovernorEngine.cool(); } catch (Throwable ignored) {}
                    try { GPUManager.cool(); } catch (Throwable ignored) {}
                    SecurityToolkit.runRootCmd("settings put global disable_window_blurs 1 2>/dev/null; sync 2>/dev/null; true");
                });
            } else {
                try { GovernorEngine.cool(); } catch (Throwable ignored) {}
                try { GPUManager.cool(); } catch (Throwable ignored) {}
                SecurityToolkit.runRootCmd("settings put global disable_window_blurs 1 2>/dev/null; sync 2>/dev/null; true");
            }
            return Lang.t(ctx, "Force Cooldown active (Cooling Mode + 60Hz + Background Trim)", "Pendinginan Paksa aktif (Mode Cooling + 60Hz + Trim Background)");
        } else if (shz) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                BG_EXEC.execute(() -> {
                    ShizukuBridge.applyTurboShizuku(false, "");
                    ShizukuBridge.exec("settings put global disable_window_blurs 1 2>/dev/null; true");
                });
            } else {
                ShizukuBridge.applyTurboShizuku(false, "");
                ShizukuBridge.exec("settings put global disable_window_blurs 1 2>/dev/null; true");
            }
            return Lang.t(ctx, "Force Cooldown active via Shizuku (Cooling Mode + 60Hz + Background Trim)", "Pendinginan Paksa aktif via Shizuku (Mode Cooling + 60Hz + Trim Background)");
        }
        return Lang.t(ctx, "Cooling Mode enabled (enable Shizuku/Root for auto trim & 60Hz)", "Mode Cooling diaktifkan (aktifkan Shizuku/Root untuk trim & 60Hz otomatis)");
    }

    public static void checkChargingAndThermalGuard(Context ctx, int batPct, int batTempC, boolean isCharging, int cpuTempC, boolean inGame) {
        if (ctx == null) return;
        long now = SystemClock.uptimeMillis();

        if (!isCharging) {
            lastChargeAlarmMs = 0L;
            chargeAlarmFiredThisCycle = false;
            stopActiveAlarmRingtone();
        } else if (batPct >= 0 && isChargeAlarmEnabled(ctx)) {
            int limitPct = getChargeAlarmPct(ctx);
            if (batPct < limitPct - 3) {
                chargeAlarmFiredThisCycle = false;
            } else if (batPct >= limitPct && !chargeAlarmFiredThisCycle) {
                chargeAlarmFiredThisCycle = true;
                lastChargeAlarmMs = now;
                fireGuardAlert(ctx, 9101,
                    Lang.t(ctx, "Healthy Charge Limit (" + batPct + "%)", "Batas Cas Sehat (" + batPct + "%)"),
                    Lang.t(ctx, "Battery reached target " + limitPct + "%. Unplug the charger now to protect battery health.", "Baterai sudah mencapai target " + limitPct + "%. Cabut charger sekarang untuk menjaga kesehatan baterai."),
                    true);
            }
        }

        if (isThermalGuardEnabled(ctx)) {
            int limitC = getThermalLimitC(ctx);
            int effectiveBatLimit = inGame ? Math.max(46, limitC + 4) : limitC;
            boolean hot = (batTempC >= effectiveBatLimit) || (!inGame && isCharging && cpuTempC >= limitC + 14);
            if (hot && (lastThermalCooldownMs == 0L || (now - lastThermalCooldownMs) > 180_000L)) {
                lastThermalCooldownMs = now;
                String coolRes = forceCooldownNow(ctx);
                String tLabel = batTempC >= effectiveBatLimit ? (Lang.t(ctx, "Battery ", "Baterai ") + batTempC + "°C") : ("CPU " + cpuTempC + "°C");
                fireGuardAlert(ctx, 9102,
                    Lang.t(ctx, "High Temperature (" + tLabel + ")", "Suhu Tinggi (" + tLabel + ")"),
                    coolRes,
                    isCharging);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static void fireGuardAlert(Context ctx, int notifId, String title, String body, boolean ringAndVibrate) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel ch = new NotificationChannel(CH_GUARD, Lang.t(ctx, "Charge & Thermal Alerts", "Peringatan Cas & Suhu"), NotificationManager.IMPORTANCE_HIGH);
                    ch.enableVibration(true);
                    nm.createNotificationChannel(ch);
                }
                NotificationCompat.Builder nb = new NotificationCompat.Builder(ctx, CH_GUARD)
                    .setSmallIcon(R.drawable.ic_notif_termon)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true);
                nm.notify(notifId, nb.build());
            }
        } catch (Throwable ignored) {}

        if (!ringAndVibrate) return;
        try {
            stopActiveAlarmRingtone();
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri != null) {
                Ringtone rt = RingtoneManager.getRingtone(ctx.getApplicationContext(), uri);
                if (rt != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        rt.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    }
                    activeAlarmRingtone = rt;
                    rt.play();
                    ALARM_HANDLER.removeCallbacks(STOP_ALARM_TASK);
                    ALARM_HANDLER.postDelayed(STOP_ALARM_TASK, 2200L);
                }
            }
        } catch (Throwable ignored) {}

        try {
            Vibrator vib = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) vib = vm.getDefaultVibrator();
            } else {
                vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vib != null && vib.hasVibrator()) {
                long[] pat = {0L, 180L, 100L, 220L};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createWaveform(pat, -1),
                        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
                } else {
                    vib.vibrate(pat, -1);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void stopActiveAlarmRingtone() {
        try {
            ALARM_HANDLER.removeCallbacks(STOP_ALARM_TASK);
            Ringtone rt = activeAlarmRingtone;
            activeAlarmRingtone = null;
            if (rt != null && rt.isPlaying()) {
                rt.stop();
            }
        } catch (Throwable ignored) {}
    }

    public static String compileDailyApps(Context ctx) {
        if (ctx == null) return Lang.t("Failed: context unavailable", "Gagal: context kosong");
        boolean rooted = isRootAvailableSafe();
        boolean shz = !rooted && ShizukuBridge.isReady();
        if (!rooted && !shz) return Lang.t(ctx, "Requires Shizuku or Root to compile apps", "Memerlukan Shizuku atau Root untuk kompilasi aplikasi");

        PackageManager pm = ctx.getPackageManager();
        List<String> targets = new ArrayList<>();
        String selfPkg = ctx.getPackageName();
        android.content.Intent batIntent = ctx.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        int plugged = batIntent != null ? batIntent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) : 0;
        long[] ramInfo = AntiFpsDropEngine.readRamInfo(ctx);
        boolean lowRam = ramInfo.length >= 2 && ramInfo[1] > 0L && ramInfo[1] <= 3200L;
        if (lowRam && plugged == 0) {
            return Lang.t(ctx, "Plug in charger first for safe compilation on 3 GB RAM", "Colok charger dulu untuk kompilasi aman di RAM 3 GB");
        }
        int maxTargets = lowRam ? 5 : 10;
        String fgPkg = GameDetector.getForegroundPackage(ctx);
        if (fgPkg != null && fgPkg.matches("^[a-zA-Z0-9._]+$") && !fgPkg.equals(selfPkg) && GameDetector.isGamePackage(ctx, fgPkg)) {
            targets.add(fgPkg);
        }
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (ai.packageName.equals(selfPkg) || targets.contains(ai.packageName)) continue;
            if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
            if (!ai.packageName.matches("^[a-zA-Z0-9._]+$")) continue;
            targets.add(ai.packageName);
            if (targets.size() >= maxTargets) break;
        }
        if (targets.isEmpty()) return Lang.t(ctx, "No daily apps found", "Tidak ada aplikasi harian ditemukan");
        int ok = 0;
        for (String pkg : targets) {
            String cmd = "cmd package compile -m speed-profile -f " + pkg + " >/dev/null 2>&1; true";
            String res = rooted ? SecurityToolkit.runRootCmd(cmd) : ShizukuBridge.exec(cmd);
            if (res != null) ok++;
        }
        return Lang.t(ctx, "speed-profile compilation completed for " + ok + " daily apps", "Kompilasi speed-profile selesai untuk " + ok + " aplikasi harian");
    }

    public static class AppDrainItem {
        public final String pkg;
        public final String label;
        public final long fgMinutes;
        public final boolean frozen;

        public AppDrainItem(String pkg, String label, long fgMinutes, boolean frozen) {
            this.pkg = pkg;
            this.label = label;
            this.fgMinutes = fgMinutes;
            this.frozen = frozen;
        }
    }

    public static List<AppDrainItem> queryTopActiveUserApps(Context ctx) {
        List<AppDrainItem> list = new ArrayList<>();
        if (ctx == null) return list;
        PackageManager pm = ctx.getPackageManager();
        Set<String> frozen = getFrozenApps(ctx);
        String self = ctx.getPackageName();
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                long end = System.currentTimeMillis();
                long start = end - 24L * 3600L * 1000L;
                Map<String, UsageStats> map = usm.queryAndAggregateUsageStats(start, end);
                if (map != null && !map.isEmpty()) {
                    for (UsageStats us : map.values()) {
                        String pkg = us.getPackageName();
                        if (pkg == null || pkg.equals(self)) continue;
                        long min = us.getTotalTimeInForeground() / 60000L;
                        if (min <= 0) continue;
                        try {
                            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                            String lbl = String.valueOf(pm.getApplicationLabel(ai));
                            list.add(new AppDrainItem(pkg, lbl, min, frozen.contains(pkg)));
                        } catch (Throwable ignored) {}
                    }
                    Collections.sort(list, (a, b) -> Long.compare(b.fgMinutes, a.fgMinutes));
                    if (list.size() > 15) return new ArrayList<>(list.subList(0, 15));
                    if (!list.isEmpty()) return list;
                }
            }
        } catch (Throwable ignored) {}

        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (ai.packageName.equals(self)) continue;
            if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
            String lbl = String.valueOf(pm.getApplicationLabel(ai));
            list.add(new AppDrainItem(ai.packageName, lbl, 0L, frozen.contains(ai.packageName)));
        }
        Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
        if (list.size() > 20) return new ArrayList<>(list.subList(0, 20));
        return list;
    }

    public static boolean isAntiFcEnabled(Context ctx) {
        return ctx != null
            && (isRootAvailableSafe() || ShizukuBridge.isReady())
            && prefs(ctx).getBoolean(KEY_ANTI_FC_ON, true);
    }

    public static void setAntiFcEnabled(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_ANTI_FC_ON, on).apply();
    }

    public static boolean isKillOnScreenOffEnabled(Context ctx) {
        return ctx != null
            && (isRootAvailableSafe() || ShizukuBridge.isReady())
            && prefs(ctx).getBoolean(KEY_KILL_SCREEN_OFF, false);
    }

    public static void setKillOnScreenOffEnabled(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_KILL_SCREEN_OFF, on).apply();
    }

    public static int getRamThresholdPct(Context ctx) {
        return ctx != null ? prefs(ctx).getInt(KEY_RAM_THRESH_PCT, 80) : 80;
    }

    public static void setRamThresholdPct(Context ctx, int pct) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_RAM_THRESH_PCT, Math.max(70, Math.min(92, pct))).apply();
    }

    public static String runPanicFreezeForFrozenList(Context ctx, String protectFgPkg) {
        if (ctx == null) return Lang.t("Context unavailable", "Context tidak tersedia");
        boolean rooted = isRootAvailableSafe();
        boolean shz = !rooted && ShizukuBridge.isReady();
        if (!rooted && !shz) return Lang.t(ctx, "Requires Shizuku or Root", "Memerlukan Shizuku atau Root");
        Set<String> frozen = getFrozenApps(ctx);
        if (frozen.isEmpty()) {
            return Lang.t(ctx, "Restricted list is empty; no apps frozen", "Daftar Batasi kosong; tidak ada aplikasi yang dibekukan");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("device_config put activity_manager_native_boot use_freezer true 2>/dev/null; ");
        int count = 0;
        for (String pkg : frozen) {
            if (isProtectedCorePkg(ctx, pkg) || pkg.equals(protectFgPkg)) continue;
            if (!pkg.matches("^[a-zA-Z0-9._]+$")) continue;
            sb.append("am set-standby-bucket ").append(pkg).append(" restricted 2>/dev/null; ")
              .append("cmd appops set ").append(pkg).append(" RUN_IN_BACKGROUND ignore 2>/dev/null; ")
              .append("cmd appops set ").append(pkg).append(" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null; ")
              .append("cmd appops set ").append(pkg).append(" WAKE_LOCK ignore 2>/dev/null; ")
              .append("am force-stop ").append(pkg).append(" 2>/dev/null; ");
            count++;
            if (count >= 25) break;
        }
        if (count == 0) {
            return Lang.t(ctx, "Restricted list is empty; no apps frozen", "Daftar Batasi kosong; tidak ada aplikasi yang dibekukan");
        }
        sb.append("true");
        String cmd = sb.toString();
        boolean ok;
        if (rooted) {
            ok = SecurityToolkit.runRootCmd(cmd) != null;
            if (ok && protectFgPkg != null && protectFgPkg.matches("^[a-zA-Z0-9._]+$")) {
                SecurityToolkit.runRootCmd("for p in $(pidof " + protectFgPkg + " 2>/dev/null); do [ -w /proc/$p/oom_score_adj ] && echo -200 > /proc/$p/oom_score_adj 2>/dev/null; done; true");
            }
        } else {
            ok = ShizukuBridge.exec(cmd) != null;
        }
        if (!ok) {
            return Lang.t(ctx, "Failed to run Panic Freeze (Shizuku/Root not responding)", "Gagal menjalankan Panic Freeze (Shizuku/Root tidak merespons)");
        }
        return Lang.t(ctx, "Panic Freeze done: " + count + " apps frozen + RAM freed", "Panic Freeze selesai: " + count + " app dibekukan + RAM dilegakan");
    }

    private static void runNonDestructiveRamTrim(Context ctx, String protectFgPkg, boolean rooted) {
        Set<String> frozen = getFrozenApps(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("device_config put activity_manager_native_boot use_freezer true 2>/dev/null; ");
        int count = 0;
        for (String pkg : frozen) {
            if (isProtectedCorePkg(ctx, pkg) || pkg.equals(protectFgPkg)) continue;
            if (!pkg.matches("^[a-zA-Z0-9._]+$")) continue;
            sb.append("am set-standby-bucket ").append(pkg).append(" restricted 2>/dev/null; ")
              .append("am send-trim-memory ").append(pkg).append(" RUNNING_CRITICAL 2>/dev/null; ");
            count++;
            if (count >= 12) break;
        }
        sb.append("true");
        String cmd = sb.toString();
        if (rooted) {
            SecurityToolkit.runRootCmd(cmd);
        } else {
            ShizukuBridge.exec(cmd);
        }
    }

    public static void checkSmartRamAndAntiFc(Context ctx, String fgPkg, boolean screenInteractive) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        final boolean screenJustLocked = lastScreenInteractive && !screenInteractive;
        lastScreenInteractive = screenInteractive;

        BG_EXEC.execute(() -> {
            boolean rooted = RootHandler.isRooted() || SecurityToolkit.isRootAvailable();
            boolean shz = !rooted && ShizukuBridge.isReady();
            if (!rooted && !shz) return;

            long now = SystemClock.uptimeMillis();
            if (screenJustLocked && prefs(app).getBoolean(KEY_KILL_SCREEN_OFF, false)) {
                lastAntiFcMs = now;
                runNonDestructiveRamTrim(app, fgPkg, rooted);
                return;
            }

            if (!screenInteractive || !prefs(app).getBoolean(KEY_ANTI_FC_ON, true)) return;
            if (lastAntiFcMs != 0L && (now - lastAntiFcMs) < RAM_TRIM_COOLDOWN_MS) return;
            long[] ram = AntiFpsDropEngine.readRamInfo(app);
            int ramPct = (int) ram[2];
            if (ramPct >= getRamThresholdPct(app)) {
                lastAntiFcMs = now;
                runNonDestructiveRamTrim(app, fgPkg, rooted);
            }
        });
    }

    public static String formatTempSummary(int batTempC) {
        return String.format(Locale.US, "%d°C", batTempC);
    }
}
