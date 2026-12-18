package com.ilmi.termon.core;

import com.ilmi.termon.Logger;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Locale;

public class CapabilityScanner {
    private static final String[] bypassHints = {
        "bypass_charging",
        "input_suspend",
        "charging_enabled",
        "battery_charging_enabled",
        "charge_disable",
        "charger_suspend",
        "charging_enable"
    };

    private static final java.util.concurrent.atomic.AtomicBoolean scanning =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    public static void scan() {
        if (!scanning.compareAndSet(false, true)) return;
        try {
            NodeCapability.loadBypassNode();
            if (NodeCapability.bypassSupported && isValidPowerSupplyNode(NodeCapability.bypassNode)) {
                Logger.add("Bypass node loaded from prefs: " + NodeCapability.bypassNode);
                return;
            }

            ArrayList<String> result = new ArrayList<>();
            walk(new File("/sys/class/power_supply"), result, 0);
            boolean rootScanned = false;
            if (result.isEmpty() && RootHandler.isRooted()) {
                scanPowerSupplyRoot(result);
                rootScanned = true;
            }
            String bestNode = pickBestNode(result);
            if (bestNode == null && !rootScanned && RootHandler.isRooted()) {
                ArrayList<String> rootResult = new ArrayList<>();
                scanPowerSupplyRoot(rootResult);
                bestNode = pickBestNode(rootResult);
            }

            if (bestNode != null) {
                NodeCapability.bypassNode = bestNode;
                NodeCapability.bypassSupported = true;
                NodeCapability.saveBypassNode();
                ChargingManager.prewarmVerifiedBypassNode(bestNode);
                Logger.add("Bypass node detected (read-only): " + NodeCapability.bypassNode);
            } else {
                Logger.add("No bypass charging node detected");
            }
        } finally {
            scanning.set(false);
        }
    }

    private static String pickBestNode(ArrayList<String> candidates) {
        String bestNode = null;
        int bestPriority = Integer.MAX_VALUE;
        for (String node : candidates) {
            if (!isValidPowerSupplyNode(node)) continue;
            int prio = matchHintPriority(node);
            if (prio >= 0 && prio < bestPriority && probeReadOnly(node)) {
                bestPriority = prio;
                bestNode = node;
                if (bestPriority == 0) break;
            }
        }
        return bestNode;
    }

    private static void scanPowerSupplyRoot(ArrayList<String> out) {
        String cmd = "out=$(find -L /sys/class/power_supply -maxdepth 2 -type f 2>/dev/null); "
            + "if [ -n \"$out\" ]; then printf '%s\\n' \"$out\"; "
            + "else for d in /sys/class/power_supply/*; do [ -d \"$d\" ] && for f in \"$d\"/*; do [ -f \"$f\" ] && echo \"$f\"; done; done 2>/dev/null; fi";
        String raw = RootHandler.executeCommand(cmd);
        if (raw == null || raw.trim().isEmpty()) return;
        for (String line : raw.split("\\r?\\n")) {
            if (out.size() >= 512) break;
            String trimmed = line.trim();
            if (isValidPowerSupplyNode(trimmed) && matchHintPriority(trimmed) >= 0 && !out.contains(trimmed)) {
                out.add(trimmed);
            }
        }
    }

    private static boolean isValidPowerSupplyNode(String node) {
        return node != null && !node.contains("..") && node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$");
    }

    private static int matchHintPriority(String node) {
        int slash = node.lastIndexOf('/');
        String base = (slash >= 0 ? node.substring(slash + 1) : node).toLowerCase(Locale.US);
        for (int i = 0; i < bypassHints.length; i++) {
            if (base.equals(bypassHints[i])) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSymlink(File f) {
        try {
            File parent = f.getParentFile();
            File canon = (parent == null) ? f : new File(parent.getCanonicalFile(), f.getName());
            return !canon.getCanonicalFile().equals(canon.getAbsoluteFile());
        } catch (Exception e) {
            return true;
        }
    }

    private static void walk(File dir, ArrayList<String> out, int depth) {
        if (depth > 2 || out.size() >= 512) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= 512) return;
            if (f.isDirectory()) {
                if (depth >= 1 && isSymlink(f)) continue;
                walk(f, out, depth + 1);
            } else {
                out.add(f.getAbsolutePath());
            }
        }
    }

    private static boolean probeReadOnly(String node) {
        try {
            File f = new File(node);
            if (f.exists() && f.isFile()) {
                String val = readNode(node);
                if (!val.isEmpty() && f.canWrite()) {
                    return val.equals("0") || val.equals("1")
                        || val.equalsIgnoreCase("enabled") || val.equalsIgnoreCase("disabled");
                }
            }
            if (RootHandler.isRooted()) {
                String out = RootHandler.executeCommand("[ -f '" + node + "' ] && [ -w '" + node + "' ] && cat '" + node + "' 2>/dev/null");
                if (out != null) {
                    String trimmed = out.trim();
                    return trimmed.equals("0") || trimmed.equals("1")
                        || trimmed.equalsIgnoreCase("enabled") || trimmed.equalsIgnoreCase("disabled");
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static String readNode(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String val = br.readLine();
            return val != null ? val.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }
}
