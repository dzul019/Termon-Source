package com.ilmi.termon.core;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import com.ilmi.termon.utils.Lang;
import java.util.List;
import java.util.Locale;

public class BatteryDrainTracker {
    private static final String PREFS = "termon_battery_drain_db";
    private static final String KEY_LAST_PCT = "last_pct";
    private static final String KEY_LAST_TS = "last_ts";
    private static final String KEY_LAST_CHG = "last_chg";
    private static final String KEY_RATE_HISTORY = "rate_hist";
    private static final String KEY_TOP_APP_CACHE = "top_app_cache";
    private static final String KEY_TOP_APP_LANG = "top_app_lang";
    private static final String KEY_TOP_APP_TS = "top_app_ts";

    public static synchronized void recordSample(Context ctx, int pct, boolean charging) {
        if (ctx == null || pct < 0 || pct > 100) return;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        int lastPct = sp.getInt(KEY_LAST_PCT, -1);
        long lastTs = sp.getLong(KEY_LAST_TS, 0L);
        boolean lastChg = sp.getBoolean(KEY_LAST_CHG, false);

        if (charging) {
            sp.edit()
                .putInt(KEY_LAST_PCT, pct)
                .putLong(KEY_LAST_TS, now)
                .putBoolean(KEY_LAST_CHG, true)
                .apply();
            return;
        }

        if (lastPct < 0 || lastChg || lastTs <= 0L || pct > lastPct) {
            sp.edit()
                .putInt(KEY_LAST_PCT, pct)
                .putLong(KEY_LAST_TS, now)
                .putBoolean(KEY_LAST_CHG, false)
                .apply();
            return;
        }

        int drop = lastPct - pct;
        long dtMs = now - lastTs;
        if (drop >= 1 && dtMs >= 15000L && dtMs <= 6L * 3600L * 1000L) {
            double hours = dtMs / 3600000.0;
            double pctPerHour = drop / hours;
            if (pctPerHour >= 0.4 && pctPerHour <= 60.0) {
                String existing = sp.getString(KEY_RATE_HISTORY, "");
                String[] parts = existing.isEmpty() ? new String[0] : existing.split(",");
                StringBuilder sb = new StringBuilder();
                int start = Math.max(0, parts.length - 15);
                for (int i = start; i < parts.length; i++) {
                    if (!parts[i].trim().isEmpty()) {
                        if (sb.length() > 0) sb.append(",");
                        sb.append(parts[i].trim());
                    }
                }
                if (sb.length() > 0) sb.append(",");
                sb.append(String.format(Locale.US, "%.2f", pctPerHour));
                sp.edit()
                    .putString(KEY_RATE_HISTORY, sb.toString())
                    .putInt(KEY_LAST_PCT, pct)
                    .putLong(KEY_LAST_TS, now)
                    .putBoolean(KEY_LAST_CHG, false)
                    .apply();
                return;
            }
            sp.edit()
                .putInt(KEY_LAST_PCT, pct)
                .putLong(KEY_LAST_TS, now)
                .putBoolean(KEY_LAST_CHG, false)
                .apply();
        }
    }

    public static double getMeasuredPctPerHour(Context ctx) {
        if (ctx == null) return -1.0;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_RATE_HISTORY, "");
        if (raw == null || raw.isEmpty()) return -1.0;
        String[] parts = raw.split(",");
        double weightedSum = 0.0;
        double weightTotal = 0.0;
        int valid = 0;
        for (int i = 0; i < parts.length; i++) {
            try {
                double v = Double.parseDouble(parts[i].trim());
                if (v >= 0.4 && v <= 60.0) {
                    double w = 1.0 + (i * 0.25);
                    weightedSum += v * w;
                    weightTotal += w;
                    valid++;
                }
            } catch (Throwable ignored) {}
        }
        if (valid == 0 || weightTotal <= 0.0) return -1.0;
        return weightedSum / weightTotal;
    }

    public static int getSampleCount(Context ctx) {
        if (ctx == null) return 0;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_RATE_HISTORY, "");
        if (raw == null || raw.isEmpty()) return 0;
        return raw.split(",").length;
    }

    public static int estimateRemainingMinutes(Context ctx, int pct, int smoothMa, long chargeCounterUah) {
        if (pct <= 0) return -1;
        double measuredRate = getMeasuredPctPerHour(ctx);
        int samples = getSampleCount(ctx);
        int histMins = -1;
        if (measuredRate > 0.3) {
            histMins = (int) Math.min(48 * 60, Math.round((pct / measuredRate) * 60.0));
        }

        int currentMins = -1;
        if (smoothMa >= 80 && chargeCounterUah > 100000L) {
            double remMah = chargeCounterUah / 1000.0;
            currentMins = (int) Math.min(36 * 60, Math.round((remMah / smoothMa) * 60.0));
        }

        if (histMins > 0 && currentMins > 0) {
            double histWeight = samples >= 3 ? 0.65 : 0.40;
            return (int) Math.round(histMins * histWeight + currentMins * (1.0 - histWeight));
        }
        if (histMins > 0) return histMins;
        return currentMins;
    }

    public static String getTopDrainAppSummary(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP_MR1) return "";
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long cachedTs = sp.getLong(KEY_TOP_APP_TS, 0L);
        String curLang = Lang.isIndonesian(ctx) ? "id" : "en";
        if (now - cachedTs < 90000L && curLang.equals(sp.getString(KEY_TOP_APP_LANG, ""))) {
            return sp.getString(KEY_TOP_APP_CACHE, "");
        }
        String result = "";
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 6L * 3600L * 1000L, now);
                if (stats != null && !stats.isEmpty()) {
                    String topPkg = null;
                    long topMs = 0L;
                    String selfPkg = ctx.getPackageName();
                    for (UsageStats u : stats) {
                        if (u == null || u.getPackageName() == null) continue;
                        String p = u.getPackageName();
                        if (p.equals(selfPkg) || p.contains("launcher") || p.contains("systemui")) continue;
                        long fg = u.getTotalTimeInForeground();
                        if (fg > topMs) {
                            topMs = fg;
                            topPkg = p;
                        }
                    }
                    if (topPkg != null && topMs >= 60000L) {
                        PackageManager pm = ctx.getPackageManager();
                        String appName = topPkg;
                        try {
                            ApplicationInfo ai = pm.getApplicationInfo(topPkg, 0);
                            CharSequence cs = pm.getApplicationLabel(ai);
                            if (cs != null && cs.length() > 0) appName = cs.toString();
                        } catch (Throwable ignored) {}
                        long mins = Math.max(1L, topMs / 60000L);
                        result = Lang.t(ctx, "Most active: ", "Teraktif: ") + appName + " (" + mins + "m)";
                    }
                }
            }
        } catch (Throwable ignored) {}
        sp.edit().putString(KEY_TOP_APP_CACHE, result).putString(KEY_TOP_APP_LANG, curLang).putLong(KEY_TOP_APP_TS, now).apply();
        return result;
    }
}
