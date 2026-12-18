package com.ilmi.termon;

import android.content.Context;

public class NativeBridge {
    private static volatile boolean nativeLoaded = false;

    static {
        try {
            System.loadLibrary("thermald_native");
            nativeLoaded = true;
            Logger.add("Native library loaded ✓");
        } catch (UnsatisfiedLinkError e) {
            Logger.add("Native library not found: " + e.getMessage());
        }
    }

    private static boolean isNativeLoaded() {
        return nativeLoaded;
    }

    public static native boolean initNative(String deviceId);
    public static native int executeRoot(int commandId, String payload);
    public static native String encryptData(String data);
    public static native boolean verifyIntegrity();
    public static native String getThermalStatus();
    public static native String getGpuStatus();
    public static native String scanMalwareNative();
    public static native String scanPortsNative();
    public static native boolean checkNetworkIntrusionNative();
    public static native boolean isPortSafeNative(int port);
    public static native String generateSecurityReportNative();

    public static native boolean sysmanInit(String deviceId);
    public static native void sysmanStartAll();
    public static native void sysmanStopAll();
    public static native void sysmanFreezeBackground();
    public static native void sysmanThawAll();
    public static native void sysmanOptimizeRAM();
    public static native void sysmanFocusForeground();
    public static native void sysmanAutoThermal();
    public static native void sysmanEmergencyThrottle();
    public static native void sysmanProtectSelf();
    public static native void sysmanAddWhitelist(String pkg);
    public static native void sysmanRemoveWhitelist(String pkg);
    public static native int sysmanGetCPUTemp();
    public static native int sysmanGetGPUTemp();
    public static native int sysmanGetBatteryTemp();

    public static native void sysmanInjectTap(int x, int y);
    public static native void sysmanInjectSwipe(int x1, int y1, int x2, int y2, int dur);
    public static native void sysmanInjectKey(int keycode);
    public static native void sysmanInjectText(String text);
    public static native void sysmanOpenApp(String pkg);
    public static native void sysmanOpenUrl(String url);
    public static native void sysmanExecShell(String cmd);
    public static native String sysmanGetStats();
    public static native int sysmanGetProcessCount();
    public static native int sysmanGetTotalRAM();
    public static native int sysmanGetAvailRAM();
    public static native String analyzeScreenImage(byte[] rgba, String goal);

    public static native boolean verifyLibraryCRC();
    public static native boolean verifyApkHash(String apkPath);
    public static native String getNativeConfig(int keyIndex);

    public static boolean init(Context context) {
        if (!isNativeLoaded()) return false;
        try {
            String deviceId = android.os.Build.FINGERPRINT;
            return initNative(deviceId);
        } catch (Throwable e) {
            Logger.add("Native init error: " + e.getMessage());
            return false;
        }
    }

    public static String safeScanMalwareNative() {
        if (!nativeLoaded) return "[]";
        try {
            return scanMalwareNative();
        } catch (UnsatisfiedLinkError e) {
            return "[]";
        }
    }

    public static boolean safeCheckNetworkIntrusionNative() {
        if (!nativeLoaded) return false;
        try {
            return checkNetworkIntrusionNative();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    public static String safeAnalyzeScreenImage(byte[] rgba, String goal) {
        if (!nativeLoaded) return null;
        try {
            return analyzeScreenImage(rgba, goal);
        } catch (UnsatisfiedLinkError e) {
            return null;
        }
    }

    public static String scanMalware(Context context) {
        return safeScanMalwareNative();
    }

    public static String scanPorts(Context context) {
        if (!nativeLoaded) return "[]";
        try {
            return scanPortsNative();
        } catch (UnsatisfiedLinkError e) {
            return "[]";
        }
    }

    public static boolean checkNetworkIntrusion(Context context) {
        return safeCheckNetworkIntrusionNative();
    }

    public static boolean isPortSafe(int port) {
        if (!nativeLoaded) return true;
        try {
            return isPortSafeNative(port);
        } catch (UnsatisfiedLinkError e) {
            return true;
        }
    }

    public static String generateSecurityReport(Context context) {
        if (!nativeLoaded) return "Native security unavailable";
        try {
            return generateSecurityReportNative();
        } catch (UnsatisfiedLinkError e) {
            return "Native security unavailable";
        }
    }

    public static boolean startSystemManager() {
        if (!nativeLoaded) return false;
        try {
            String deviceId = android.os.Build.FINGERPRINT;
            return sysmanInit(deviceId);
        } catch (UnsatisfiedLinkError e) {
            Logger.add("sysman not available: " + e.getMessage());
            return false;
        }
    }

    public static void startAllServices() {
        if (!nativeLoaded) return;
        try { sysmanStartAll(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanStartAll: " + e); }
    }

    public static void stopAllServices() {
        if (!nativeLoaded) return;
        try { sysmanStopAll(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanStopAll: " + e); }
    }

    public static void freezeBackground() {
        if (!nativeLoaded) return;
        try { sysmanFreezeBackground(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanFreeze: " + e); }
    }

    public static void thawAllProcesses() {
        if (!nativeLoaded) return;
        try { sysmanThawAll(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanThaw: " + e); }
    }

    public static void optimizeRAM() {
        if (!nativeLoaded) return;
        try { sysmanOptimizeRAM(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanRAM: " + e); }
    }

    public static void focusForegroundApp() {
        if (!nativeLoaded) return;
        try { sysmanFocusForeground(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanFocus: " + e); }
    }

    public static void runAutoThermal() {
        if (!nativeLoaded) return;
        try { sysmanAutoThermal(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanThermal: " + e); }
    }

    public static void emergencyThrottle() {
        if (!nativeLoaded) return;
        try { sysmanEmergencyThrottle(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanEmergency: " + e); }
    }

    public static void protectFromKill() {
        if (!nativeLoaded) return;
        try { sysmanProtectSelf(); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanProtect: " + e); }
    }

    public static void whitelistApp(String pkg) {
        if (!nativeLoaded) return;
        try { sysmanAddWhitelist(pkg); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanAddWhitelist: " + e); }
    }

    public static void unwhitelistApp(String pkg) {
        if (!nativeLoaded) return;
        try { sysmanRemoveWhitelist(pkg); } catch (UnsatisfiedLinkError e) { Logger.add("sysmanRemoveWhitelist: " + e); }
    }

    public static int readCPUTemp() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetCPUTemp(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static int readGPUTemp() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetGPUTemp(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static int readBatteryTemp() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetBatteryTemp(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static void tapScreen(int x, int y) {
        if (!nativeLoaded) return;
        try { sysmanInjectTap(x, y); } catch (UnsatisfiedLinkError e) { Logger.add("tapScreen: " + e); }
    }

    public static void swipeScreen(int x1, int y1, int x2, int y2, int durMs) {
        if (!nativeLoaded) return;
        try { sysmanInjectSwipe(x1, y1, x2, y2, durMs); } catch (UnsatisfiedLinkError e) { Logger.add("swipeScreen: " + e); }
    }

    public static void pressKey(int keycode) {
        if (!nativeLoaded) return;
        try { sysmanInjectKey(keycode); } catch (UnsatisfiedLinkError e) { Logger.add("pressKey: " + e); }
    }

    public static void typeText(String text) {
        if (!nativeLoaded) return;
        try { sysmanInjectText(text); } catch (UnsatisfiedLinkError e) { Logger.add("typeText: " + e); }
    }

    public static void launchApp(String pkg) {
        if (!nativeLoaded) return;
        try { sysmanOpenApp(pkg); } catch (UnsatisfiedLinkError e) { Logger.add("launchApp: " + e); }
    }

    public static void launchUrl(String url) {
        if (!nativeLoaded) return;
        try { sysmanOpenUrl(url); } catch (UnsatisfiedLinkError e) { Logger.add("launchUrl: " + e); }
    }

    public static void runShell(String cmd) {
        if (!nativeLoaded) return;
        try { sysmanExecShell(cmd); } catch (UnsatisfiedLinkError e) { Logger.add("runShell: " + e); }
    }

    public static String getSystemStatsJson() {
        if (!nativeLoaded) return "{}";
        try { return sysmanGetStats(); } catch (UnsatisfiedLinkError e) { return "{}"; }
    }

    public static int getRunningProcessCount() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetProcessCount(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static int getTotalRAMMB() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetTotalRAM(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static int getAvailRAMMB() {
        if (!nativeLoaded) return 0;
        try { return sysmanGetAvailRAM(); } catch (UnsatisfiedLinkError e) { return 0; }
    }

    public static native boolean agentInit(String configJson);
    public static native void agentSetConfig(String key, String value);
    public static native String agentGetConfig(String key);
    public static native void agentLogAction(String action);
    public static native void agentLogError(String error);
    public static native int agentGetActionCount();
    public static native int agentGetErrorCount();
    public static native long agentGetUptime();
    public static native String agentGetActionLog(int limit);
    public static native String agentGetStatus();
    public static native void agentReset();
    public static native void agentDestroy();

    public static native String profilerGetTopProcesses(int limit);
    public static native String profilerGetProcessByName(String name);
    public static native int profilerGetTotalProcesses();
    public static native long profilerGetTotalRss();
    public static native String profilerGetSystemStats();

    public static native void sysmanSetCpuGovernor(String governor);
    public static native void sysmanSetCpuFreq(int minFreq, int maxFreq);
    public static native void sysmanSetGpuFreq(int minFreq, int maxFreq);
    public static native void sysmanSetIoScheduler(String scheduler);
    public static native void sysmanSetVmParams(String param, String value);
    public static native void sysmanSetTcpParams(String param, String value);
    public static native void sysmanDisableCpuCore(int core);
    public static native void sysmanEnableCpuCore(int core);
    public static native void sysmanSetCpuset(int pid, String cpuset);
    public static native String sysmanGetCpuInfo();
    public static native String sysmanGetGpuInfo();
    public static native void sysmanOptimizeNetwork();
    public static native void sysmanOptimizeIO();
    public static native void sysmanFullOptimization();

    public static native boolean uinputInit();
    public static native void uinputTap(int x, int y);
    public static native void uinputSwipe(int x1, int y1, int x2, int y2, int duration);
    public static native void uinputKey(int keycode);
    public static native void uinputMultiTap(int[] points, int count);
    public static native void uinputPinch(int cx, int cy, int distance, boolean zoomIn);
    public static native void uinputLongPress(int x, int y, int duration);
    public static native void uinputDestroy();

    public static int getFrozenProcessCount() {
        if (!nativeLoaded) return 0;
        try {
            String stats = sysmanGetStats();
            if (stats != null && stats.contains("frozen")) {
                org.json.JSONObject obj = new org.json.JSONObject(stats);
                return obj.optInt("frozen", 0);
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }
}
