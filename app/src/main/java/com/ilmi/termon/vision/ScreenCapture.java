package com.ilmi.termon.vision;

import android.content.Context;
import com.ilmi.termon.App;
import com.ilmi.termon.Logger;
import com.ilmi.termon.core.RootHandler;
import java.io.File;

public class ScreenCapture {

    private static final String SCREENSHOT_NAME = "termon_screen_cap.png";

    private static File resolveScreenshotFile() {
        Context ctx = App.getAppContext();
        if (ctx == null) return null;
        File dir = ctx.getCacheDir();
        if (dir == null) return null;
        return new File(dir, SCREENSHOT_NAME);
    }

    public static boolean takeScreenshot() {
        if (!RootHandler.isRooted()) {
            Logger.add("[Vision] Screenshot requires root");
            return false;
        }
        File target = resolveScreenshotFile();
        if (target == null) return false;
        try {
            String path = target.getAbsolutePath().replace("'", "'\\''");
            int uid = android.os.Process.myUid();
            String result = RootHandler.executeCommand("screencap -p '" + path + "' && chown " + uid + ":" + uid + " '" + path + "' && chmod 600 '" + path + "' && echo __OK__");
            if (result == null || !result.contains("__OK__") || !target.exists() || target.length() == 0L) {
                Logger.add("[Vision] Screenshot failed: " + result);
                try { target.delete(); } catch (Throwable ignored) {}
                return false;
            }
            return true;
        } catch (Exception e) {
            Logger.add("[Vision] Screenshot error: " + e.getMessage());
            try { target.delete(); } catch (Throwable ignored) {}
            return false;
        }
    }

    public static String getScreenshotPath() {
        File target = resolveScreenshotFile();
        return target != null ? target.getAbsolutePath() : "";
    }

    public static byte[] readScreenshotBytes() {
        File target = resolveScreenshotFile();
        if (target == null || !target.exists()) return new byte[0];
        String path = target.getAbsolutePath();
        android.graphics.Bitmap bmp = null;
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return new byte[0];
            int sample = 1;
            while ((bounds.outWidth / sample) > 720) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            bmp = android.graphics.BitmapFactory.decodeFile(path, opts);
            if (bmp == null) return new byte[0];
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 65, baos);
            return baos.toByteArray();
        } catch (Exception e) {
            Logger.add("[Vision] readScreenshotBytes error: " + e.getMessage());
            return new byte[0];
        } finally {
            if (bmp != null) try { bmp.recycle(); } catch (Throwable ignored) {}
            try { target.delete(); } catch (Throwable ignored) {}
        }
    }

    public static int[] getScreenSize() {
        if (!RootHandler.isRooted()) return new int[]{1080, 2400};
        try {
            String output = RootHandler.executeCommand("wm size");
            if (output != null) {
                int[] fallback = null;
                java.util.regex.Pattern p = java.util.regex.Pattern.compile("(\\d+)x(\\d+)");
                for (String ln : output.split("\\r?\\n")) {
                    java.util.regex.Matcher m = p.matcher(ln);
                    if (m.find()) {
                        int w = Integer.parseInt(m.group(1));
                        int h = Integer.parseInt(m.group(2));
                        if (ln.contains("Override size")) return new int[]{w, h};
                        if (ln.contains("Physical size")) fallback = new int[]{w, h};
                    }
                }
                if (fallback != null) return fallback;
            }
        } catch (Exception e) {
            Logger.add("[Vision] getScreenSize error: " + e.getMessage());
        }
        return new int[]{1080, 2400};
    }

    public static String getUIHierarchy() {
        if (!RootHandler.isRooted()) return "";
        try {
            String output = RootHandler.executeCommand("dumpsys window displays");
            if (output == null) return "";
            return parseWindowHierarchy(output);
        } catch (Exception e) {
            Logger.add("[Vision] UI hierarchy error: " + e.getMessage());
            return "";
        }
    }

    public static String getFocusedApp() {
        if (!RootHandler.isRooted()) return "unknown";
        try {
            String output = RootHandler.executeCommand("dumpsys window | grep mCurrentFocus");
            if (output != null && output.contains("u0")) {
                String parts = output.split("u0")[1];
                if (parts.contains("/")) {
                    return parts.split("/")[0].trim();
                }
            }
        } catch (Exception ignored) {}
        return "unknown";
    }

    public static String getVisibleText() {
        if (!RootHandler.isRooted()) return "";
        try {
            String output = RootHandler.executeCommand("dumpsys accessibility");
            if (output == null) return "";
            return extractText(output);
        } catch (Exception e) {
            Logger.add("[Vision] Text extraction error: " + e.getMessage());
            return "";
        }
    }

    private static String parseWindowHierarchy(String raw) {
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\n");
        int count = 0;
        int maxElements = 50;

        for (String line : lines) {
            if (count >= maxElements) break;
            String trimmed = line.trim();

            if (trimmed.contains("Window #") || trimmed.contains("mSurface=")) {
                String pkg = extractPackageName(trimmed);
                String bounds = extractBounds(trimmed);
                String title = extractTitle(trimmed);

                if (!pkg.isEmpty() && !bounds.isEmpty()) {
                    sb.append("{\"pkg\":\"").append(pkg)
                      .append("\",\"bounds\":\"").append(bounds)
                      .append("\",\"title\":\"").append(title)
                      .append("\"}\n");
                    count++;
                }
            }
        }
        return sb.toString();
    }

    private static String extractPackageName(String line) {
        if (line.contains(" ")) {
            String[] parts = line.split(" ");
            for (String p : parts) {
                if (p.contains(".") && !p.contains("=")) {
                    return p;
                }
            }
        }
        return "";
    }

    private static String extractBounds(String line) {
        int start = line.indexOf("[");
        int end = line.indexOf("]");
        if (start >= 0 && end > start) {
            return line.substring(start + 1, end);
        }
        return "";
    }

    private static String extractTitle(String line) {
        if (line.contains("title=")) {
            int s = line.indexOf("title=") + 6;
            int e = line.indexOf(" ", s);
            if (e < 0) e = line.length();
            return line.substring(s, e);
        }
        return "";
    }

    private static String extractText(String raw) {
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\n");
        int count = 0;
        int maxLines = 30;

        for (String line : lines) {
            if (count >= maxLines) break;
            String trimmed = line.trim();
            if (trimmed.contains("text=") || trimmed.contains("content-desc=")) {
                int eq = trimmed.indexOf('=');
                if (eq >= 0 && eq + 1 < trimmed.length()) {
                    String text = trimmed.substring(eq + 1).trim();
                    if (!text.isEmpty() && text.length() < 200) {
                        sb.append(text).append("\n");
                        count++;
                    }
                }
            }
        }
        return sb.toString();
    }
}
