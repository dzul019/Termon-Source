package com.ilmi.termon.vision;

public class ScreenState {

    private static long lastHierarchyHash = 0L;
    private static String lastFocusedApp = "";
    private static long lastCaptureTime = 0;
    private static int unchangedCount = 0;
    private static final int MAX_UNCHANGED = 3;

    private static long fnv64(String s) {
        long h = 0xcbf29ce484222325L;
        if (s == null) return h;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    public static synchronized boolean hasScreenChanged(String newHierarchy, String newFocusedApp) {
        String safeApp = newFocusedApp != null ? newFocusedApp : "";
        long h = fnv64(newHierarchy);
        boolean appChanged = !safeApp.equals(lastFocusedApp);
        boolean hierarchyChanged = h != lastHierarchyHash;

        if (appChanged || hierarchyChanged) {
            lastHierarchyHash = h;
            lastFocusedApp = safeApp;
            unchangedCount = 0;
            return true;
        }

        unchangedCount++;
        if (unchangedCount > MAX_UNCHANGED) {
            unchangedCount = 0;
            return true;
        }
        return false;
    }

    public static long getTimeSinceLastCapture() {
        return System.currentTimeMillis() - lastCaptureTime;
    }

    public static void markCaptured() {
        lastCaptureTime = System.currentTimeMillis();
    }

    public static int getUnchangedCount() {
        return unchangedCount;
    }

    public static synchronized void reset() {
        lastHierarchyHash = 0L;
        lastFocusedApp = "";
        lastCaptureTime = 0;
        unchangedCount = 0;
    }

    public static boolean shouldCapture() {
        long elapsed = getTimeSinceLastCapture();
        return elapsed > 3000;
    }
}
