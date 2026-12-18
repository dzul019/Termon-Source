package com.ilmi.termon.utils;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CrashReporter {
    public static void init(Context context) {
        final Context appCtx = context != null ? context.getApplicationContext() : null;

        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                sendCrashReport(appCtx, thread, throwable);
            } catch (Throwable ignored) {
            } finally {
                if (prev != null) {
                    prev.uncaughtException(thread, throwable);
                }
            }
        });
    }

    private static void sendCrashReport(Context context, Thread thread, Throwable throwable) {
        try {
            if (com.ilmi.termon.BuildConfig.DEBUG) {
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
            } else {
                Log.e("CrashReporter", "Uncaught: " + throwable.getClass().getSimpleName());
            }
        } catch (Exception e) {
            if (com.ilmi.termon.BuildConfig.DEBUG) {
                Log.e("CrashReporter", "Failed to build crash report", e);
            }
        }
    }
}
