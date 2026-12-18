package com.ilmi.termon.core;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import com.ilmi.termon.Logger;
import com.ilmi.termon.config.ProfileState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

public class AppProfileManager {
    private static final String PREFS_NAME = "app_profiles";
    private static final String KEY_PROFILES = "profiles";

    private static final Map<String, String> appProfiles = new java.util.concurrent.ConcurrentHashMap<>();
    private static UsageStatsManager usageStatsManager;

    public static void init(Context context) {
        if (context == null) return;
        usageStatsManager = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        loadProfiles(context);
    }

    public static void addProfile(String packageName, String profile) {
        if (packageName == null || packageName.isEmpty() || profile == null || profile.isEmpty()) return;
        appProfiles.put(packageName, profile);
        Logger.add("Profile added: " + packageName + " -> " + profile);
    }

    public static void removeProfile(String packageName) {
        if (packageName == null) return;
        appProfiles.remove(packageName);
    }

    public static String getProfile(String packageName) {
        if (packageName == null) return "balanced";
        return appProfiles.getOrDefault(packageName, "balanced");
    }

    public static Map<String, String> getAllProfiles() {
        return new HashMap<>(appProfiles);
    }

    public static void autoDetectAndApply(Context context) {
        if (usageStatsManager == null) return;

        long endTime = System.currentTimeMillis();
        long startTime = endTime - (5 * 60 * 1000);

        List<UsageStats> stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY, startTime, endTime
        );

        if (stats == null || stats.isEmpty()) return;

        SortedMap<Long, UsageStats> sortedMap = new TreeMap<>();
        for (UsageStats usageStats : stats) {
            if (usageStats != null) {
                sortedMap.put(usageStats.getLastTimeUsed(), usageStats);
            }
        }

        if (!sortedMap.isEmpty()) {
            UsageStats recentApp = sortedMap.get(sortedMap.lastKey());
            if (recentApp == null || recentApp.getPackageName() == null) return;
            String packageName = recentApp.getPackageName();
            String profile = getProfile(packageName);

            if (!profile.equals("balanced")) {
                Logger.add("Auto-applying profile for " + packageName + ": " + profile);
                applyProfile(context, profile);
            }
        }
    }

    private static void applyProfile(Context context, String profile) {
        switch (profile.toLowerCase(Locale.ROOT)) {
            case "gaming":
                ThermalEngine.setProfile("performance");
                if (RootHandler.isRooted()) {
                    boolean ok = ChargingManager.bypass(true);
                    ProfileState.setBypassEnabled(context, ok);
                    ProfileState.syncAllSurfaces(context);
                }
                break;
            case "power_save":
                ThermalEngine.setProfile("powersave");
                ChargingManager.bypass(false);
                ProfileState.setBypassEnabled(context, false);
                ProfileState.syncAllSurfaces(context);
                break;
            case "balanced":
            default:
                ThermalEngine.setProfile("balanced");
                break;
        }
    }

    private static void loadProfiles(Context context) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String profilesStr = prefs.getString(KEY_PROFILES, "");

        if (!profilesStr.isEmpty()) {
            String[] pairs = profilesStr.split(",");
            for (String pair : pairs) {
                String[] parts = pair.split(":");
                if (parts.length == 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
                    appProfiles.put(parts[0], parts[1]);
                }
            }
        }
    }

    public static void saveProfiles(Context context) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : appProfiles.entrySet()) {
            sb.append(entry.getKey()).append(":").append(entry.getValue()).append(",");
        }
        prefs.edit().putString(KEY_PROFILES, sb.toString()).apply();
    }

    public static List<String> getAvailableProfiles() {
        List<String> profiles = new ArrayList<>();
        profiles.add("gaming");
        profiles.add("balanced");
        profiles.add("power_save");
        profiles.add("custom");
        return profiles;
    }
}
