package com.ilmi.termon.core;

import com.ilmi.termon.RootShell;
import com.ilmi.termon.Logger;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class GPUManager {
    private static volatile boolean devfreqScanned = false;
    private static volatile List<String> cachedDevfreqPaths = null;
    private static volatile String lastAppliedMode = "";
    private static volatile long lastAppliedMs = 0L;
    private static final long MODE_REAPPLY_MS = 60000L;

    private static final String[] DEVFREQ_KEYWORDS = {
        "gpu", "mali", "kgsl", "pvr", "rgx", "g3d", "sgpu", "xclipse"
    };

    private static synchronized List<String> getDevfreqPaths() {
        if (devfreqScanned) return cachedDevfreqPaths;
        devfreqScanned = true;
        List<String> found = new ArrayList<>();
        try {
            File dir = new File("/sys/class/devfreq");
            File[] children = dir.listFiles();
            if (children != null) {
                for (File f : children) {
                    String name = f.getName().toLowerCase(Locale.US);
                    for (String kw : DEVFREQ_KEYWORDS) {
                        if (name.contains(kw)) {
                            found.add(f.getAbsolutePath());
                            break;
                        }
                    }
                }
            }
            File maliDir = new File("/sys/class/misc/mali0/device/devfreq");
            File[] maliChildren = maliDir.listFiles();
            if (maliChildren != null) {
                for (File f : maliChildren) {
                    found.add(f.getAbsolutePath());
                }
            }
        } catch (Throwable ignored) {}
        cachedDevfreqPaths = found;
        return found;
    }

    private static String devfreqTargetList() {
        List<String> paths = getDevfreqPaths();
        if (paths != null && !paths.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String p : paths) {
                if (sb.length() > 0) sb.append(" ");
                sb.append("'").append(p.replace("'", "")).append("'");
            }
            return sb.toString();
        }
        return "/sys/class/devfreq/*gpu* /sys/class/devfreq/*mali* /sys/class/devfreq/*kgsl* /sys/class/devfreq/*pvr* /sys/class/devfreq/*rgx* /sys/class/devfreq/*g3d* /sys/class/devfreq/*sgpu* /sys/class/devfreq/*xclipse* /sys/class/misc/mali0/device/devfreq/*";
    }

    private static String universalDevfreqCmd(boolean coolMode) {
        String targets = devfreqTargetList();
        if (coolMode) {
            return "for d in " + targets + "; do "
                + "[ -w \"$d/governor\" ] || continue; "
                + "cur=$(cat \"$d/governor\" 2>/dev/null); "
                + "avail=$(cat \"$d/available_governors\" 2>/dev/null); "
                + "case \" $avail \" in *\" powersave \"*) [ \"$cur\" != \"powersave\" ] && echo powersave > \"$d/governor\" 2>/dev/null ;; "
                + "*\" simple_ondemand \"*) [ \"$cur\" != \"simple_ondemand\" ] && echo simple_ondemand > \"$d/governor\" 2>/dev/null ;; esac; "
                + "done; ";
        }
        return "for d in " + targets + "; do "
            + "[ -w \"$d/governor\" ] || continue; "
            + "cur=$(cat \"$d/governor\" 2>/dev/null); "
            + "avail=$(cat \"$d/available_governors\" 2>/dev/null); "
            + "for g in msm-adreno-tz mali_ondemand coarse_demand simple_ondemand interactive; do "
            + "case \" $avail \" in *\" $g \"*) [ \"$cur\" != \"$g\" ] && echo \"$g\" > \"$d/governor\" 2>/dev/null; break ;; esac; "
            + "done; done; ";
    }

    private static synchronized boolean shouldSkipMode(String mode) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (mode.equals(lastAppliedMode) && (now - lastAppliedMs) < MODE_REAPPLY_MS) {
            return true;
        }
        lastAppliedMode = mode;
        lastAppliedMs = now;
        return false;
    }

    public static void gaming() {
        if (!RootHandler.isRooted()) return;
        if (shouldSkipMode("gaming")) return;
        RootShell.cmd(
            universalDevfreqCmd(false)
            + "[ -w /sys/class/kgsl/kgsl-3d0/force_clk_on ] && echo 0 > /sys/class/kgsl/kgsl-3d0/force_clk_on 2>/dev/null; "
            + "[ -w /proc/gpufreq/gpufreq_power_limited ] && echo 0 > /proc/gpufreq/gpufreq_power_limited 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_game_mode ] && echo 1 > /sys/module/ged/parameters/gx_game_mode 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_boost_on ] && echo 1 > /sys/module/ged/parameters/gx_boost_on 2>/dev/null; true"
        );
        Logger.add("GPU Gaming Mode Active (Universal Android SoC)");
    }

    public static void balanced() {
        if (!RootHandler.isRooted()) return;
        if (shouldSkipMode("balanced")) return;
        RootShell.cmd(
            universalDevfreqCmd(false)
            + "[ -w /sys/class/kgsl/kgsl-3d0/force_clk_on ] && echo 0 > /sys/class/kgsl/kgsl-3d0/force_clk_on 2>/dev/null; "
            + "[ -w /proc/gpufreq/gpufreq_power_limited ] && echo 0 > /proc/gpufreq/gpufreq_power_limited 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_game_mode ] && echo 0 > /sys/module/ged/parameters/gx_game_mode 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_boost_on ] && echo 0 > /sys/module/ged/parameters/gx_boost_on 2>/dev/null; true"
        );
        Logger.add("GPU Balanced Mode Active (Universal Android SoC)");
    }

    public static void cool() {
        if (!RootHandler.isRooted()) return;
        if (shouldSkipMode("cool")) return;
        RootShell.cmd(
            universalDevfreqCmd(true)
            + "[ -w /sys/class/kgsl/kgsl-3d0/force_clk_on ] && echo 0 > /sys/class/kgsl/kgsl-3d0/force_clk_on 2>/dev/null; "
            + "[ -w /proc/gpufreq/gpufreq_power_limited ] && echo 1 > /proc/gpufreq/gpufreq_power_limited 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_game_mode ] && echo 0 > /sys/module/ged/parameters/gx_game_mode 2>/dev/null; "
            + "[ -w /sys/module/ged/parameters/gx_boost_on ] && echo 0 > /sys/module/ged/parameters/gx_boost_on 2>/dev/null; true"
        );
        Logger.add("GPU Cool Mode Active (Universal Android SoC)");
    }

    public static void boostFloor(boolean enable) {
        if (!RootHandler.isRooted()) return;
        String targets = devfreqTargetList();
        String cmd = enable
            ? "for d in " + targets + "; do "
              + "[ -w \"$d/min_freq\" ] && [ -r \"$d/max_freq\" ] || continue; "
              + "maxf=$(cat \"$d/max_freq\" 2>/dev/null); "
              + "if [ -n \"$maxf\" ] && [ \"$maxf\" -gt 0 ] 2>/dev/null; then "
              + "floor=$(((maxf / 100) * 45)); echo \"$floor\" > \"$d/min_freq\" 2>/dev/null; fi; done; true"
            : "for d in " + targets + "; do "
              + "[ -w \"$d/min_freq\" ] || continue; "
              + "lowf=$(tr ' ' '\\n' < \"$d/available_frequencies\" 2>/dev/null | grep -E '^[0-9]+$' | sort -n | head -n 1); "
              + "if [ -n \"$lowf\" ]; then echo \"$lowf\" > \"$d/min_freq\" 2>/dev/null; else echo 0 > \"$d/min_freq\" 2>/dev/null; fi; done; true";
        RootShell.cmd(cmd);
    }
}
