package com.ilmi.termon.utils;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import androidx.core.content.FileProvider;
import com.ilmi.termon.Logger;
import com.ilmi.termon.config.AIConfig;
import com.ilmi.termon.config.ProfileState;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class BackupManager {
    private static final String BACKUP_DIR = "Termon_Backups";
    private static final String[] BACKUP_PREF_FILES = {
        "termon_profile_state",
        "behavior_prefs",
        "termon_daily_perf_prefs",
        "app_profiles",
        "termon_ai_prefs"
    };

    private static boolean isSecretKey(String prefName, String key) {
        if (key == null) return true;
        String lower = key.toLowerCase(Locale.US);
        if ("termon_ai_prefs".equals(prefName)) {
            if (lower.startsWith("key_") || lower.contains("api_key")
                || lower.contains("token") || lower.contains("secret")
                || lower.contains("password") || lower.contains("vault")) {
                return true;
            }
        }
        return false;
    }

    public static File exportLogs(Context context) {
        try {
            File dir = new File(context.getExternalFilesDir(null), BACKUP_DIR);
            if (!dir.exists()) dir.mkdirs();

            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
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

            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File settingsFile = new File(dir, "settings_" + timestamp + ".json");

            JSONObject backup = new JSONObject();
            JSONObject bundles = new JSONObject();

            for (String prefName : BACKUP_PREF_FILES) {
                SharedPreferences sp = context.getApplicationContext().getSharedPreferences(prefName, Context.MODE_PRIVATE);
                JSONObject prefObj = new JSONObject();
                for (Map.Entry<String, ?> entry : sp.getAll().entrySet()) {
                    String k = entry.getKey();
                    Object v = entry.getValue();
                    if (v == null || isSecretKey(prefName, k)) continue;
                    JSONObject typed = new JSONObject();
                    if (v instanceof Boolean) {
                        typed.put("t", "b");
                        typed.put("v", v);
                    } else if (v instanceof Integer) {
                        typed.put("t", "i");
                        typed.put("v", v);
                    } else if (v instanceof Long) {
                        typed.put("t", "l");
                        typed.put("v", v);
                    } else if (v instanceof Float) {
                        typed.put("t", "f");
                        typed.put("v", ((Float) v).doubleValue());
                    } else if (v instanceof String) {
                        typed.put("t", "s");
                        typed.put("v", v);
                    } else if (v instanceof Set<?>) {
                        JSONArray arr = new JSONArray();
                        for (Object item : (Set<?>) v) {
                            if (item != null) arr.put(String.valueOf(item));
                        }
                        typed.put("t", "set");
                        typed.put("v", arr);
                    } else {
                        continue;
                    }
                    prefObj.put(k, typed);
                }
                bundles.put(prefName, prefObj);
            }

            backup.put("version", "2.0");
            backup.put("timestamp", timestamp);
            backup.put("prefs", bundles);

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
        context.startActivity(Intent.createChooser(shareIntent, "Bagikan cadangan"));
    }

    private static boolean isAllowedPrefFile(String prefName) {
        for (String allowed : BACKUP_PREF_FILES) {
            if (allowed.equals(prefName)) return true;
        }
        return false;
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
            if (!backup.has("prefs")) {
                Logger.add("Import rejected: unsupported backup format");
                return false;
            }

            JSONObject bundles = backup.getJSONObject("prefs");
            int restoredCount = 0;
            Iterator<String> prefNames = bundles.keys();
            while (prefNames.hasNext()) {
                String prefName = prefNames.next();
                if (!isAllowedPrefFile(prefName)) continue;
                JSONObject prefObj = bundles.optJSONObject(prefName);
                if (prefObj == null) continue;

                SharedPreferences sp = context.getApplicationContext().getSharedPreferences(prefName, Context.MODE_PRIVATE);
                SharedPreferences.Editor editor = sp.edit();
                Iterator<String> keys = prefObj.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (isSecretKey(prefName, key)) continue;
                    Object raw = prefObj.opt(key);
                    if (raw instanceof JSONObject) {
                        JSONObject typed = (JSONObject) raw;
                        String t = typed.optString("t", "");
                        if ("b".equals(t)) {
                            editor.putBoolean(key, typed.optBoolean("v", false));
                            restoredCount++;
                        } else if ("i".equals(t)) {
                            editor.putInt(key, typed.optInt("v", 0));
                            restoredCount++;
                        } else if ("l".equals(t)) {
                            editor.putLong(key, typed.optLong("v", 0L));
                            restoredCount++;
                        } else if ("f".equals(t)) {
                            editor.putFloat(key, (float) typed.optDouble("v", 0.0));
                            restoredCount++;
                        } else if ("s".equals(t)) {
                            editor.putString(key, typed.optString("v", ""));
                            restoredCount++;
                        } else if ("set".equals(t)) {
                            JSONArray arr = typed.optJSONArray("v");
                            if (arr != null) {
                                Set<String> set = new HashSet<>();
                                for (int i = 0; i < arr.length(); i++) {
                                    set.add(arr.optString(i, ""));
                                }
                                editor.putStringSet(key, set);
                                restoredCount++;
                            }
                        }
                    } else if (raw instanceof Boolean) {
                        editor.putBoolean(key, (Boolean) raw);
                        restoredCount++;
                    } else if (raw instanceof Integer) {
                        editor.putInt(key, (Integer) raw);
                        restoredCount++;
                    } else if (raw instanceof Long) {
                        editor.putLong(key, (Long) raw);
                        restoredCount++;
                    } else if (raw instanceof String) {
                        editor.putString(key, (String) raw);
                        restoredCount++;
                    }
                }
                editor.apply();
            }

            AIConfig.load(context);
            ProfileState.syncAllSurfaces(context);
            Logger.add("Settings imported (" + restoredCount + " keys)");
            return restoredCount > 0;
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

        long cutoff = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000);
        for (File file : files) {
            if (file.lastModified() < cutoff) {
                file.delete();
            }
        }
    }
}
