package com.ilmi.termon.core;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

public class ThermalMap {
    private static final long RESCAN_COOLDOWN_MS = 15_000L;
    private static volatile String cachedCpuPath = null;
    private static volatile String cachedGpuPath = null;
    private static volatile boolean scanned = false;
    private static volatile long lastScanAttemptMs = 0L;

    private static final String[] CPU_KEYWORDS = {
        "mtktscpu", "cpu_thermal", "cpu-0", "cpu0", "cpuss", "soc_thermal",
        "tsens_tz_sensor", "ap_ntc", "cluster", "big", "little", "cpu"
    };

    private static final String[] GPU_KEYWORDS = {
        "mtktsgpu", "gpu_thermal", "gpuss", "mali", "kgsl", "adreno", "g3d", "gpu"
    };

    private static final String[] EXTRA_CPU_PATHS = {
        "/sys/devices/virtual/thermal/thermal_zone0/temp",
        "/sys/class/hwmon/hwmon0/temp1_input",
        "/sys/class/hwmon/hwmon1/temp1_input",
        "/sys/devices/platform/omap/omap_temp_sensor.0/temperature"
    };

    private static String readFirstLine(String path) {
        BufferedReader br = null;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return null;
            br = new BufferedReader(new FileReader(f));
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static int parseTempC(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        try {
            double v = Double.parseDouble(raw);
            if (v > 1000.0) v = v / 1000.0;
            else if (v > 115.0) v = v / 10.0;
            int c = (int) Math.round(v);
            return (c >= 10 && c <= 115) ? c : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isExcludedZone(String type) {
        if (type == null || type.isEmpty()) return false;
        String low = type.toLowerCase(Locale.US);
        return low.contains("batt") || low.contains("chg") || low.contains("usb") || low.contains("skin");
    }

    private static int matchPriority(String type, String[] keywords) {
        if (type == null || type.isEmpty() || isExcludedZone(type)) return -1;
        String low = type.toLowerCase(Locale.US);
        for (int i = 0; i < keywords.length; i++) {
            if (low.contains(keywords[i])) return i;
        }
        return -1;
    }

    private static synchronized void ensureScanned() {
        long now = SystemClock.uptimeMillis();
        if (scanned && cachedCpuPath != null) return;
        if (lastScanAttemptMs > 0L && (now - lastScanAttemptMs) < RESCAN_COOLDOWN_MS) return;
        lastScanAttemptMs = now;

        String bestCpu = null;
        int bestCpuScore = Integer.MAX_VALUE;
        String bestGpu = null;
        int bestGpuScore = Integer.MAX_VALUE;
        String firstReadableValid = null;

        for (int i = 0; i < 64; i++) {
            String base = "/sys/class/thermal/thermal_zone" + i;
            String tempPath = base + "/temp";
            int t = parseTempC(readFirstLine(tempPath));
            if (t <= 0) continue;

            String type = readFirstLine(base + "/type");
            if (isExcludedZone(type)) continue;

            if (firstReadableValid == null) firstReadableValid = tempPath;

            int cpuScore = matchPriority(type, CPU_KEYWORDS);
            if (cpuScore >= 0 && cpuScore < bestCpuScore) {
                bestCpuScore = cpuScore;
                bestCpu = tempPath;
            }
            int gpuScore = matchPriority(type, GPU_KEYWORDS);
            if (gpuScore >= 0 && gpuScore < bestGpuScore) {
                bestGpuScore = gpuScore;
                bestGpu = tempPath;
            }
        }

        if (bestCpu == null) {
            for (String p : EXTRA_CPU_PATHS) {
                if (parseTempC(readFirstLine(p)) > 0) {
                    bestCpu = p;
                    break;
                }
            }
        }
        if (bestCpu == null) bestCpu = firstReadableValid;

        if (bestCpu == null && RootHandler.isRooted()) {
            String out = RootHandler.executeCommand("for z in /sys/class/thermal/thermal_zone*; do t=$(cat \"$z/type\" 2>/dev/null); v=$(cat \"$z/temp\" 2>/dev/null); [ -n \"$v\" ] && echo \"$z/temp|$t|$v\"; done");
            if (out != null && !out.isEmpty()) {
                int bestRootCpuRank = Integer.MAX_VALUE;
                int bestRootGpuRank = Integer.MAX_VALUE;
                String firstRootValid = null;
                for (String ln : out.split("\n")) {
                    String[] parts = ln.split("\\|", -1);
                    if (parts.length < 3) continue;
                    String zp = parts[0].trim();
                    String zt = parts[1].trim().toLowerCase(Locale.ROOT);
                    int tv = parseTempC(parts[2].trim());
                    if (tv <= 0 || zp.contains("..") || !zp.matches("^/sys/[a-zA-Z0-9._/-]+$")) continue;
                    if (isExcludedZone(zt)) continue;
                    if (firstRootValid == null) firstRootValid = zp;
                    for (int i = 0; i < CPU_KEYWORDS.length; i++) {
                        if (zt.contains(CPU_KEYWORDS[i]) && i < bestRootCpuRank) {
                            bestRootCpuRank = i;
                            bestCpu = zp;
                            break;
                        }
                    }
                    for (int i = 0; i < GPU_KEYWORDS.length; i++) {
                        if (zt.contains(GPU_KEYWORDS[i]) && i < bestRootGpuRank) {
                            bestRootGpuRank = i;
                            bestGpu = zp;
                            break;
                        }
                    }
                }
                if (bestCpu == null) bestCpu = firstRootValid;
            }
        }

        cachedCpuPath = bestCpu;
        cachedGpuPath = bestGpu;
        scanned = (bestCpu != null);
    }

    public static void warmUp() {
        ensureScanned();
    }

    public static int cpuTemp() {
        ensureScanned();
        String path = cachedCpuPath;
        if (path != null) {
            int t = parseTempC(readFirstLine(path));
            if (t > 0) return t;
        }
        if (RootHandler.isRooted() && path != null && !path.contains("..") && path.matches("^/sys/[a-zA-Z0-9._/-]+$")) {
            int rt = parseTempC(RootHandler.executeCommand("cat '" + path + "' 2>/dev/null"));
            if (rt > 0) return rt;
        }
        if (path != null) {
            scanned = false;
        }
        if (ShizukuBridge.isReady()) {
            int st = AntiFpsDropEngine.readCpuTempViaShizuku();
            if (st > 0) return st;
        }
        return 0;
    }

    public static int gpuTemp() {
        ensureScanned();
        String path = cachedGpuPath;
        if (path != null) {
            int t = parseTempC(readFirstLine(path));
            if (t > 0) return t;
        }
        if (RootHandler.isRooted() && path != null && !path.contains("..") && path.matches("^/sys/[a-zA-Z0-9._/-]+$")) {
            int rt = parseTempC(RootHandler.executeCommand("cat '" + path + "' 2>/dev/null"));
            if (rt > 0) return rt;
        }
        if (ShizukuBridge.isReady()) {
            int st = AntiFpsDropEngine.readGpuTempViaShizuku();
            if (st > 0) return st;
        }
        return 0;
    }

    public static int batteryTemp(Context ctx) {
        if (ctx == null) return 0;
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int tenth = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (tenth > 0) {
                    int c = Math.round(tenth / 10f);
                    if (c >= 10 && c <= 85) return c;
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }
}
