package com.ilmi.termon.core;

import com.ilmi.termon.RootShell;
import com.ilmi.termon.Logger;

public class GovernorEngine {
    public static void balanced() {
        if (!RootHandler.isRooted()) return;
        RootShell.cmd(
            "for p in /sys/devices/system/cpu/cpufreq/policy*; do "
            + "grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null && echo schedutil > \"$p/scaling_governor\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/up_rate_limit_us\" ] && echo 10000 > \"$p/schedutil/up_rate_limit_us\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/down_rate_limit_us\" ] && echo 30000 > \"$p/schedutil/down_rate_limit_us\" 2>/dev/null; done; "
            + "[ -w /dev/cpuctl/top-app/cpu.uclamp.max ] && echo max > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null; "
            + "[ -w /dev/cpuctl/top-app/cpu.uclamp.min ] && echo 0 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null; true"
        );
        Logger.add("Balanced Active");
    }

    public static void performance() {
        gaming();
    }

    public static void gaming() {
        if (!RootHandler.isRooted()) return;
        RootShell.cmd(
            "for p in /sys/devices/system/cpu/cpufreq/policy*; do "
            + "if grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null; then "
            + "echo schedutil > \"$p/scaling_governor\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/up_rate_limit_us\" ] && echo 500 > \"$p/schedutil/up_rate_limit_us\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/down_rate_limit_us\" ] && echo 20000 > \"$p/schedutil/down_rate_limit_us\" 2>/dev/null; fi; done; "
            + "[ -w /dev/cpuctl/top-app/cpu.uclamp.max ] && echo max > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null; true"
        );
        Logger.add("Gaming Active (responsive schedutil)");
    }

    public static void cool() {
        if (!RootHandler.isRooted()) return;
        RootShell.cmd(
            "for p in /sys/devices/system/cpu/cpufreq/policy*; do "
            + "grep -qw schedutil \"$p/scaling_available_governors\" 2>/dev/null && echo schedutil > \"$p/scaling_governor\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/up_rate_limit_us\" ] && echo 20000 > \"$p/schedutil/up_rate_limit_us\" 2>/dev/null; "
            + "[ -w \"$p/schedutil/down_rate_limit_us\" ] && echo 5000 > \"$p/schedutil/down_rate_limit_us\" 2>/dev/null; done; "
            + "[ -w /dev/cpuctl/top-app/cpu.uclamp.max ] && echo 65 > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null; "
            + "[ -w /dev/cpuctl/top-app/cpu.uclamp.min ] && echo 0 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null; true"
        );
        Logger.add("Cool Active (smooth schedutil + uclamp.max 65)");
    }
}
