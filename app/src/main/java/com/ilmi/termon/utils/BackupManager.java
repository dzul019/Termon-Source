package com.ilmi.termon.utils;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import com.ilmi.termon.Logger;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;

public class BackupManager {
    private static final String BACKUP_DIR = "Termon_Backups";

    public static File exportLogs(Context context) {
        try {
            File dir = new File(context.getExternalFilesDir(null), BACKUP_DIR);
            if (!dir.exists()) dir.mkdirs();

            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
            File logFile = new File(dir, "logs_" + timestamp + ".txt");

            FileWriter writer = new FileWriter(logFile);
            try {
                writer.write("=== Termon Log Export ===\n");
                writer.write("Date: " + timestamp + "\n\n");

                for (String log : Logger.getLogs()) {
                    writer.write(log + "\n");
                }
            } finally {
                writer.close();
            }
            Logger.add("Logs exported: " + logFile.getName());
            return logFile;
        } catch (Exception e) {
            Logger.add("Export failed: " + e.getMessage());
            return null;
        }
    }

    public static File exportSettings(Context context) {
        try {
            File dir = new File(context.getExternalFilesDir(null), BACKUP_DIR);
            if (!dir.exists()) dir.mkdirs();

            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
            File settingsFile = new File(dir, "settings_" + timestamp + ".json");

            JSONObject backup = new JSONObject();
            SharedPreferences prefs = context.getSharedPreferences("thermald_prefs", Context.MODE_PRIVATE);

            JSONObject prefsJson = new JSONObject();
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                prefsJson.put(entry.getKey(), entry.getValue());
            }
            backup.put("preferences", prefsJson);
            backup.put("timestamp", timestamp);
            backup.put("version", "1.0");

            FileWriter writer = new FileWriter(settingsFile);
            try {
                writer.write(backup.toString(2));
            } finally {
                writer.close();
            }

            Logger.add("Settings exported: " + settingsFile.getName());
            return settingsFile;
        } catch (Exception e) {
            Logger.add("Export failed: " + e.getMessage());
            return null;
        }
    }

    public static void shareFile(Context context, File file) {
        if (file == null) return;

        Uri uri = FileProvider.getUriForFile(
            context,
            context.getPackageName() + ".provider",
            file
        );

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("*/*");
        shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(shareIntent, "Share backup"));
    }

    public static boolean importSettings(Context context, Uri uri) {
        try (java.io.InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) return false;

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            final int maxImportBytes = 2 * 1024 * 1024;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > maxImportBytes) {
                    Logger.add("Import rejected: file exceeds 2MB limit");
                    return false;
                }
                baos.write(buf, 0, n);
            }
            String json = baos.toString("UTF-8");
            JSONObject backup = new JSONObject(json);
            JSONObject prefsJson = backup.getJSONObject("preferences");

            SharedPreferences prefs = context.getSharedPreferences("thermald_prefs", Context.MODE_PRIVATE);
            SharedPreferences.Editor editor = prefs.edit();

            java.util.Iterator<String> keys = prefsJson.keys();
            while(keys.hasNext()) {
                String key = keys.next();
                Object value = prefsJson.get(key);
                if (value instanceof Boolean) {
                    editor.putBoolean(key, (Boolean) value);
                } else if (value instanceof Integer) {
                    editor.putInt(key, (Integer) value);
                } else if (value instanceof String) {
                    editor.putString(key, (String) value);
                }
            }
            editor.apply();

            Logger.add("Settings imported successfully");
            return true;
        } catch (Exception e) {
            Logger.add("Import failed: " + e.getMessage());
            return false;
        }
    }

    public static void cleanupOldBackups(Context context) {
        File dir = new File(context.getExternalFilesDir(null), BACKUP_DIR);
        if (!dir.exists()) return;

        File[] files = dir.listFiles();
        if (files == null) return;

        long cutoff = System.currentTimeMillis() - (7 * 24 * 60 * 60 * 1000);
        for (File file : files) {
            if (file.lastModified() < cutoff) {
                file.delete();
            }
        }
    }
}
