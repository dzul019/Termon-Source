package com.ilmi.termon.core;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import com.ilmi.termon.service.TermonAccessibilityService;
import java.util.List;
import java.util.Locale;

public class GameDetector {
    private static volatile long lastShellFgMs = 0L;
    private static volatile String cachedShellFg = "";
    private static volatile long lastUsageFgMs = 0L;
    private static volatile String cachedUsageFg = "";

    public static String getForegroundPackage(Context context) {
        if (context == null) return "";
        long nowQuick = System.currentTimeMillis();
        if (cachedUsageFg != null && !cachedUsageFg.isEmpty() && (nowQuick - lastUsageFgMs) < 1500L) {
            return cachedUsageFg;
        }
        String bestPkg = "";
        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                long time = System.currentTimeMillis();
                List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 60000L, time);
                if (stats != null) {
                    long bestTime = 0L;
                    for (UsageStats s : stats) {
                        if (s != null && s.getLastTimeUsed() > bestTime && s.getPackageName() != null) {
                            bestTime = s.getLastTimeUsed();
                            bestPkg = s.getPackageName();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (bestPkg.isEmpty()) {
            try {
                String acc = TermonAccessibilityService.getLastScreenPackage();
                if (acc != null && !acc.isEmpty()) bestPkg = acc;
            } catch (Throwable ignored) {}
        }
        if (bestPkg.isEmpty()) {
            long now = System.currentTimeMillis();
            boolean isMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
            if (!isMain && (now - lastShellFgMs) >= 10000L) {
                lastShellFgMs = now;
                try {
                    String cmd = "dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -n 1";
                    String out = RootHandler.isRooted()
                        ? RootHandler.executeCommand(cmd)
                        : (ShizukuBridge.isReady() ? ShizukuBridge.exec(cmd) : null);
                    if (out != null && !out.isEmpty()) {
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([a-zA-Z0-9._]+)/[a-zA-Z0-9._$]+").matcher(out);
                        if (m.find()) cachedShellFg = m.group(1);
                    }
                } catch (Throwable ignored) {}
            }
            if (cachedShellFg != null && !cachedShellFg.isEmpty()) bestPkg = cachedShellFg;
        }
        if (!bestPkg.isEmpty()) {
            cachedUsageFg = bestPkg;
            lastUsageFgMs = System.currentTimeMillis();
        }
        return bestPkg;
    }

    public static boolean isGamePackage(Context context, String pkg) {
        if (context == null || pkg == null || pkg.isEmpty()) return false;
        if (pkg.equals(context.getPackageName())) return false;
        try {
            if ("gaming".equals(AppProfileManager.getProfile(pkg))) return true;
        } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                ApplicationInfo ai = context.getPackageManager().getApplicationInfo(pkg, 0);
                if (ai != null && ai.category == ApplicationInfo.CATEGORY_GAME) return true;
                if (ai != null && (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return true;
            } catch (PackageManager.NameNotFoundException ignored) {
            } catch (Throwable ignored) {}
        }
        String low = pkg.toLowerCase(Locale.US);
        return low.contains("mobilelegends")
            || low.contains("pubg")
            || low.contains("genshin")
            || low.contains("freefire")
            || low.contains("callofduty")
            || low.contains("codm")
            || low.contains(".cod.")
            || low.endsWith(".cod")
            || low.contains("roblox")
            || low.contains("honkai")
            || low.contains("efootball")
            || low.contains("wildrift")
            || low.contains("minecraft")
            || low.contains("valorant")
            || low.contains("sgame")
            || low.contains("garena");
    }

    public static boolean isGaming(Context context) {
        String pkg = getForegroundPackage(context);
        return isGamePackage(context, pkg);
    }
}
