package com.ilmi.termon.utils;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;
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
                || lower.contains("password") || lower.contains("vault")
                || "user_base_url".equals(lower) || lower.startsWith("base_")
                || lower.contains("base_url") || "user_system_prompt".equals(lower)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesExistingType(Map<String, ?> existing, String key, String typeCode) {
        if (existing == null || !existing.containsKey(key)) return true;
        Object cur = existing.get(key);
        if (cur == null) return true;
        if ("s".equals(typeCode)) return cur instanceof String;
        if ("i".equals(typeCode)) return cur instanceof Integer;
        if ("l".equals(typeCode)) return cur instanceof Long;
        if ("f".equals(typeCode)) return cur instanceof Float;
        if ("b".equals(typeCode)) return cur instanceof Boolean;
        if ("set".equals(typeCode) || "ss".equals(typeCode)) return cur instanceof Set<?>;
        return false;
    }

    private static boolean matchesKnownSchema(String prefName, String key, String typeCode) {
        if (prefName == null || key == null || typeCode == null) return false;
        if ("termon_profile_state".equals(prefName)) {
            if ("active_mode".equals(key)
                || "theme_mode".equals(key)
                || "thermal_alert_c".equals(key)
                || "last_boot_count".equals(key)) {
                return "i".equals(typeCode);
            }
            if ("thermal_limit".equals(key)) {
                return "i".equals(typeCode);
            }
            if ("smart_mode".equals(key)
                || "bypass_enabled".equals(key)
                || "gaming_boost".equals(key)
                || "gpu_boost".equals(key)
                || "tcp_bbr_enabled".equals(key)
                || "all_cores".equals(key)
                || "monitor_overlay".equals(key)) {
                return "b".equals(typeCode);
            }
            return false;
        }
        if ("behavior_prefs".equals(prefName)) {
            if ("smart_behavior".equals(key) || "bg_optimizer".equals(key)) {
                return "b".equals(typeCode);
            }
            return false;
        }
        if ("termon_daily_perf_prefs".equals(prefName)) {
            if ("charge_alarm_on".equals(key)
                || "thermal_guard_on".equals(key)
                || "anti_fc_enabled".equals(key)
                || "kill_on_screen_off".equals(key)) {
                return "b".equals(typeCode);
            }
            if ("charge_alarm_pct".equals(key)
                || "thermal_limit_c".equals(key)
                || "smart_ram_thresh_pct".equals(key)
                || (key.startsWith("app_hz_") && key.length() > 7 && key.substring(7).matches("^[a-zA-Z0-9._]+$"))) {
                return "i".equals(typeCode);
            }
            if ("frozen_apps_set".equals(key)) {
                return "set".equals(typeCode) || "ss".equals(typeCode);
            }
            return false;
        }
        if ("app_profiles".equals(prefName)) {
            if ("profiles".equals(key)) {
                return "s".equals(typeCode);
            }
            return false;
        }
        if ("termon_ai_prefs".equals(prefName)) {
            if ("ai_enabled".equals(key) || "cortex_enabled".equals(key)) {
                return "b".equals(typeCode);
            }
            if ("user_provider".equals(key)
                || "user_model".equals(key)
                || (key.startsWith("model_") && key.length() > 6 && key.substring(6).matches("^[a-z0-9_]+$"))) {
                return "s".equals(typeCode);
            }
            return false;
        }
        return false;
    }

    public static File exportLogs(Context context) {
        if (context == null) return null;
        try {
            File base = context.getFilesDir();
            if (base == null) return null;
            File dir = new File(base, BACKUP_DIR);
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
        if (context == null) return null;
        try {
            File base = context.getFilesDir();
            if (base == null) return null;
            File dir = new File(base, BACKUP_DIR);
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
        if (context == null || file == null) return;
        try {
            Uri uri = FileProvider.getUriForFile(
                context,
                context.getPackageName() + ".provider",
                file
            );

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("*/*");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(shareIntent, Lang.t(context, "Share backup", "Bagikan cadangan")));
        } catch (Throwable e) {
            Logger.add("Share failed: " + e.getMessage());
            try {
                Toast.makeText(context, Lang.t(context, "Failed to share backup file", "Gagal membagikan file cadangan"), Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
        }
    }

    private static int clampKnownInt(String key, int val) {
        if ("thermal_limit_c".equals(key) || "thermal_alert_c".equals(key) || "thermal_limit".equals(key)) {
            return Math.max(30, Math.min(65, val));
        }
        if ("charge_alarm_pct".equals(key)) {
            return Math.max(50, Math.min(100, val));
        }
        if ("smart_ram_thresh_pct".equals(key)) {
            return Math.max(40, Math.min(98, val));
        }
        return val;
    }

    private static boolean isAllowedPrefFile(String prefName) {
        for (String allowed : BACKUP_PREF_FILES) {
            if (allowed.equals(prefName)) return true;
        }
        return false;
    }

    public static boolean importSettings(Context context, Uri uri) {
        if (context == null || uri == null) return false;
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
                Map<String, ?> existing = sp.getAll();
                SharedPreferences.Editor editor = sp.edit();
                Iterator<String> keys = prefObj.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (isSecretKey(prefName, key)) continue;
                    Object raw = prefObj.opt(key);
                    if (raw instanceof JSONObject) {
                        JSONObject typed = (JSONObject) raw;
                        String t = typed.optString("t", "");
                        if (!matchesKnownSchema(prefName, key, t) || !matchesExistingType(existing, key, t)) {
                            continue;
                        }
                        Object valObj = typed.opt("v");
                        if ("b".equals(t)) {
                            if (valObj instanceof Boolean) {
                                editor.putBoolean(key, (Boolean) valObj);
                                restoredCount++;
                            }
                        } else if ("i".equals(t)) {
                            if (valObj instanceof Number) {
                                editor.putInt(key, clampKnownInt(key, ((Number) valObj).intValue()));
                                restoredCount++;
                            }
                        } else if ("l".equals(t)) {
                            if (valObj instanceof Number) {
                                editor.putLong(key, ((Number) valObj).longValue());
                                restoredCount++;
                            }
                        } else if ("f".equals(t)) {
                            if (valObj instanceof Number) {
                                float fv = ((Number) valObj).floatValue();
                                if (!Float.isNaN(fv) && !Float.isInfinite(fv)) {
                                    editor.putFloat(key, fv);
                                    restoredCount++;
                                }
                            }
                        } else if ("s".equals(t)) {
                            if (valObj instanceof String) {
                                editor.putString(key, (String) valObj);
                                restoredCount++;
                            }
                        } else if ("set".equals(t) || "ss".equals(t)) {
                            JSONArray arr = typed.optJSONArray("v");
                            if (arr != null) {
                                Set<String> set = new HashSet<>();
                                boolean isFrozenSet = "frozen_apps_set".equals(key);
                                int limit = isFrozenSet ? 200 : arr.length();
                                for (int i = 0; i < arr.length() && set.size() < limit; i++) {
                                    String item = arr.optString(i, "").trim();
                                    if (item.isEmpty()) continue;
                                    if (isFrozenSet && !item.matches("^[a-zA-Z0-9._]{3,128}$")) {
                                        continue;
                                    }
                                    set.add(item);
                                }
                                editor.putStringSet(key, set);
                                restoredCount++;
                            }
                        }
                    } else if (raw instanceof Boolean) {
                        if (!matchesKnownSchema(prefName, key, "b") || !matchesExistingType(existing, key, "b")) {
                            continue;
                        }
                        editor.putBoolean(key, (Boolean) raw);
                        restoredCount++;
                    } else if (raw instanceof Integer) {
                        if (!matchesKnownSchema(prefName, key, "i") || !matchesExistingType(existing, key, "i")) {
                            continue;
                        }
                        editor.putInt(key, clampKnownInt(key, (Integer) raw));
                        restoredCount++;
                    } else if (raw instanceof Long) {
                        if (!matchesKnownSchema(prefName, key, "l") || !matchesExistingType(existing, key, "l")) {
                            continue;
                        }
                        editor.putLong(key, (Long) raw);
                        restoredCount++;
                    } else if (raw instanceof String) {
                        if (!matchesKnownSchema(prefName, key, "s") || !matchesExistingType(existing, key, "s")) {
                            continue;
                        }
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
        } catch (Throwable e) {
            Logger.add("Import failed: " + e.getMessage());
            return false;
        }
    }

    public static void cleanupOldBackups(Context context) {
        if (context == null) return;
        File base = context.getFilesDir();
        if (base == null) return;
        File dir = new File(base, BACKUP_DIR);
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
