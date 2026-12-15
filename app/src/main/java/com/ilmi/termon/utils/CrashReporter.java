package com.ilmi.termon.utils;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import com.ilmi.termon.NativeBridge;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CrashReporter {
    private static String webhookUrl = "";

    public static void init(Context context) {
        try {
            String nativeConfig = NativeBridge.getNativeConfig(2);
            if (nativeConfig != null && nativeConfig.startsWith("https://")) {
                webhookUrl = nativeConfig;
            }
        } catch (UnsatisfiedLinkError e) {
        }

        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            sendCrashReport(context, thread, throwable);

            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            System.exit(2);
        });
    }

    private static void sendCrashReport(Context context, Thread thread, Throwable throwable) {
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            throwable.printStackTrace(pw);
            String stackTrace = sw.toString();

            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());

            Log.e("CrashReporter", "=== CRASH ===");
            Log.e("CrashReporter", "Time: " + timestamp);
            Log.e("CrashReporter", "Device: " + Build.MODEL + " (" + Build.MANUFACTURER + ")");
            Log.e("CrashReporter", "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
            Log.e("CrashReporter", "Thread: " + thread.getName());
            Log.e("CrashReporter", "Error: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
            Log.e("CrashReporter", "Stack:\n" + stackTrace);
        } catch (Exception e) {
            Log.e("CrashReporter", "Failed to build crash report", e);
        }
    }
}
