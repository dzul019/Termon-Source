package com.ilmi.termon.core;

import com.ilmi.termon.Logger;
import com.ilmi.termon.utils.RootSession;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;

public class CapabilityScanner {
    private static final String[] bypassHints = {
        "disable",
        "bypass",
        "input_suspend",
        "charge_disable",
        "charging_enable",
        "charging_enabled",
        "charger_suspend",
        "battery_charging_enabled"
    };

    public static void scan() {
        NodeCapability.loadBypassNode();
        if(NodeCapability.bypassSupported && !NodeCapability.bypassNode.isEmpty()) {
            Logger.add("Bypass node loaded from prefs: " + NodeCapability.bypassNode);
            return;
        }

        ArrayList<String> result = new ArrayList<>();
        walk(new File("/sys/class/power_supply"), result, 0);
        for(String node : result) {
            if(NodeCapability.bypassSupported) break;
            for(String hint : bypassHints) {
                if(node.contains(hint)) {
                    testBypass(node);
                    break;
                }
            }
        }

        if(NodeCapability.bypassSupported) {
            NodeCapability.saveBypassNode();
            Logger.add("Bypass node saved: " + NodeCapability.bypassNode);
        } else {
            Logger.add("No bypass charging node detected");
        }
    }

    private static boolean isSymlink(File f) {
        try {
            File parent = f.getParentFile();
            File canon = (parent == null) ? f : new File(parent.getCanonicalFile(), f.getName());
            return !canon.getCanonicalFile().equals(canon.getAbsoluteFile());
        } catch(Exception e) {
            return true;
        }
    }

    private static void walk(File dir, ArrayList<String> out, int depth) {
        if(depth > 2 || out.size() >= 512) return;
        File[] files = dir.listFiles();
        if(files == null) return;
        for(File f : files) {
            if(out.size() >= 512) return;
            if(f.isDirectory()) {
                if(depth >= 1 && isSymlink(f)) continue;
                walk(f, out, depth + 1);
            } else {
                out.add(f.getAbsolutePath());
            }
        }
    }

    private static void testBypass(String node) {
        if(node == null || !node.matches("^/sys/[a-zA-Z0-9._/-]+$")) return;
        try {
            String before = readNode(node);
            RootSession.exec("echo 1 > " + node);
            try { Thread.sleep(50); } catch(InterruptedException e) { Thread.currentThread().interrupt(); } catch(Exception ignored) {}
            String after = readNode(node);

            if(!after.isEmpty() && !after.equals(before)) {
                NodeCapability.bypassNode = node;
                NodeCapability.bypassSupported = true;
                Logger.add("Bypass node confirmed: " + node + " (was=" + before + " now=" + after + ")");
            } else if(after.equals("1") || after.equals("1\n")) {
                NodeCapability.bypassNode = node;
                NodeCapability.bypassSupported = true;
                Logger.add("Bypass node confirmed (write-only): " + node);
            } else {
                Logger.add("Bypass node rejected: " + node + " (before=" + before + " after=" + after + ")");
            }
            if(!before.isEmpty() && !before.equals(after) && before.matches("^[0-9a-zA-Z_-]+$")) {
                RootSession.exec("echo " + before + " > " + node);
            } else if(before.isEmpty()) {
                RootSession.exec("echo 0 > " + node);
            }
        } catch(Exception e) {
            Logger.add("Bypass test failed for " + node + ": " + e);
        }
    }

    private static String readNode(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String val = br.readLine();
            return val != null ? val.trim() : "";
        } catch(Exception e) {
            return "";
        }
    }
}
