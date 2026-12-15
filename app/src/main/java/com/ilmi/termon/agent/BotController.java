package com.ilmi.termon.agent;

import com.ilmi.termon.Logger;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.NodeCapability;
import com.ilmi.termon.utils.RootSession;

public class BotController {
    private static volatile boolean bypassBotEnabled = true;
    private static volatile boolean thermalBotEnabled = true;

    public static void startBypassBot(boolean enable) {
        bypassBotEnabled = enable;
        Logger.add("[Bot] Bypass Bot " + (enable ? "ON" : "OFF"));
    }

    public static void startThermalBot(boolean enable) {
        thermalBotEnabled = enable;
        Logger.add("[Bot] Thermal Bot " + (enable ? "ON" : "OFF"));
    }

    private static boolean isValidNode(String node) {
        if (node == null || node.isEmpty()) return false;
        return node.startsWith("/sys/") || node.startsWith("/proc/");
    }

    private static boolean isValidGovernor(String mode) {
        return "performance".equals(mode) || "powersave".equals(mode) ||
               "schedutil".equals(mode) || "interactive".equals(mode) ||
               "ondemand".equals(mode) || "conservative".equals(mode);
    }

    public static void executeBypass(boolean state) {
        if (!bypassBotEnabled) return;
        NodeCapability.loadBypassNode();
        String node = NodeCapability.bypassNode;
        if (node == null || node.isEmpty()) {
            node = "/sys/class/power_supply/battery/bypass_charging";
        }
        if (!isValidNode(node)) return;
        ChargingManager.bypass(state);
    }

    public static void executeGovernor(String mode) {
        if (!thermalBotEnabled || mode == null) return;
        if (!isValidGovernor(mode)) return;
        if ("performance".equals(mode)) {
            GovernorEngine.gaming();
        } else if ("powersave".equals(mode)) {
            GovernorEngine.cool();
        } else if ("schedutil".equals(mode)) {
            GovernorEngine.balanced();
        } else {
            RootSession.exec("for p in /sys/devices/system/cpu/cpufreq/policy*; do echo " + mode + " > $p/scaling_governor; done");
        }
    }

    public static void executeGpu(String mode) {
        if (!thermalBotEnabled || mode == null) return;
        if ("gaming".equals(mode)) {
            GPUManager.gaming();
        } else if ("cool".equals(mode)) {
            GPUManager.cool();
        } else {
            GPUManager.balanced();
        }
    }

    public static boolean isBypassBotEnabled() {
        return bypassBotEnabled;
    }

    public static boolean isThermalBotEnabled() {
        return thermalBotEnabled;
    }
}
