package com.ilmi.termon.vision;

import com.ilmi.termon.Logger;
import com.ilmi.termon.core.RootHandler;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

public class ScreenCapture {

    private static final String SCREENSHOT_PATH = "/data/local/tmp/screen.png";

    public static boolean takeScreenshot() {
        try {
            String result = RootHandler.executeCommand("screencap -p " + SCREENSHOT_PATH);
            if (result != null && result.contains("Error")) {
                Logger.add("[Vision] Screenshot failed: " + result);
                return false;
            }
            return true;
        } catch (Exception e) {
            Logger.add("[Vision] Screenshot error: " + e.getMessage());
            return false;
        }
    }

    public static String getScreenshotPath() {
        return SCREENSHOT_PATH;
    }

    public static byte[] readScreenshotBytes() {
        android.graphics.Bitmap bmp = null;
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(SCREENSHOT_PATH, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return new byte[0];
            int sample = 1;
            while ((bounds.outWidth / sample) > 720) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            bmp = android.graphics.BitmapFactory.decodeFile(SCREENSHOT_PATH, opts);
            if (bmp == null) return new byte[0];
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 65, baos);
            return baos.toByteArray();
        } catch (Exception e) {
            Logger.add("[Vision] readScreenshotBytes error: " + e.getMessage());
            return new byte[0];
        } finally {
            if (bmp != null) try { bmp.recycle(); } catch (Throwable ignored) {}
        }
    }

    public static int[] getScreenSize() {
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
