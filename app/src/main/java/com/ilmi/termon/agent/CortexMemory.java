package com.ilmi.termon.agent;

import android.content.Context;
import android.content.SharedPreferences;
import com.ilmi.termon.Logger;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;

public class CortexMemory {
    private static volatile SharedPreferences prefs;
    private static final String KEY_CORTEX = "cortex_large_memory";
    private static final String KEY_IMPORTANT = "important_memories";
    private static final long EXPIRY_MS = 30L * 24L * 60L * 60L * 1000L;

    public static void init(Context ctx) {
        prefs = ctx.getSharedPreferences("cortex_memory", Context.MODE_PRIVATE);
        cleanupExpired();
    }

    public static void add(String memory) {
        add(memory, false);
    }

    private static String sanitizeMemoryText(String raw, int maxLen) {
        if (raw == null) return "";
        String s = CodebaseIntelligence.redactSecrets(raw);
        s = s.replaceAll("[\\u0000-\\u001F\\u007F\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]", " ");
        s = s.replaceAll("(?i)(<<SYS>>|<</SYS>>|<s>|</s>|\\[INST\\]|\\[/INST\\]|<\\|[^|>]{0,32}\\|>|\\[SYSTEM\\]|</?untrusted_[^>]*>|\\[\\[/?[A-Z_]+\\]\\]|\\btool_call:|\\broot_cmd\\b)", " ");
        s = s.replaceAll("(?i)\\b(ignore|disregard|forget|override)\\s+(all\\s+)?(previous|prior|above|system)\\s+(instructions?|rules?|prompts?)\\b", " ");
        s = s.replace("|", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > maxLen) s = s.substring(0, maxLen).trim();
        return s;
    }

    public static synchronized void add(String memory, boolean important) {
        if (prefs == null || memory == null || memory.isEmpty()) return;
        memory = sanitizeMemoryText(memory, 240);
        if (memory.isEmpty()) return;

        List<String> cortex = getCortexList();
        String normNew = memory.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
        int checkFrom = Math.max(0, cortex.size() - 30);
        for (int i = checkFrom; i < cortex.size(); i++) {
            String[] p = cortex.get(i).split("\\|", 3);
            if (p.length >= 3) {
                String normOld = p[2].toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (!normNew.isEmpty() && (normNew.equals(normOld) || CodebaseIntelligence.similarityScore(memory, p[2]) >= 0.82)) return;
            }
        }
        long now = System.currentTimeMillis();

        String entry = now + "|" + (important ? "1" : "0") + "|" + memory;
        cortex.add(entry);

        if(cortex.size() > 500) {
            cortex.remove(0);
        }

        saveCortexList(cortex);

        if(important) {
            List<String> importantList = getImportantList();
            if (!importantList.contains(memory)) {
                importantList.add(memory);
                while (importantList.size() > 50) importantList.remove(0);
                saveImportantList(importantList);
            }
        }
    }

    public static synchronized void cleanupExpired() {
        if (prefs == null) return;
        long now = System.currentTimeMillis();
        List<String> cortex = getCortexList();
        Iterator<String> it = cortex.iterator();

        while(it.hasNext()) {
            String mem = it.next();
            String[] parts = mem.split("\\|", 3);
            if(parts.length >= 2) {
                try {
                    long time = Long.parseLong(parts[0]);
                    if(now - time > EXPIRY_MS) {
                        if(!parts[1].equals("1")) {
                            it.remove();
                        }
                    }
                } catch(Exception e) {
                    Logger.add("[Cortex] Clean error: " + e.getMessage());
                }
            }
        }

        saveCortexList(cortex);
    }

    public static String getRecentContext(int maxLines) {
        List<String> cortex = getCortexList();
        if(cortex.isEmpty()) return "";

        int count = Math.min(cortex.size(), maxLines);
        StringBuilder sb = new StringBuilder();

        int start = cortex.size() - count;
        for(int i = start; i < cortex.size(); i++) {
            String[] parts = cortex.get(i).split("\\|", 3);
            if(parts.length >= 3) {
                sb.append("- ").append(parts[2]).append("\n");
            }
        }

        return sb.toString();
    }

    public static String buildFullContext() {
        if (prefs == null) return "";
        List<String> impList = getImportantList();
        String recent = getRecentContext(20);

        StringBuilder context = new StringBuilder();
        if (!impList.isEmpty()) {
            context.append("📌 PENTING:\n");
            for (String item : impList) {
                context.append("- ").append(item).append("\n");
            }
        }
        if (!recent.isEmpty()) {
            context.append("📊 RECENT:\n").append(recent);
        }
        return context.toString();
    }

    private static List<String> getCortexList() {
        if (prefs == null) return new ArrayList<>();
        String data = prefs.getString(KEY_CORTEX, "");
        List<String> list = new ArrayList<>();
        if(!data.isEmpty()) {
            for(String s : data.split("\\n")) {
                if(!s.isEmpty()) list.add(s);
            }
        }
        return list;
    }

    private static void saveCortexList(List<String> list) {
        if (prefs == null) return;
        StringBuilder sb = new StringBuilder();
        for(String s : list) {
            sb.append(s).append("\n");
        }
        prefs.edit().putString(KEY_CORTEX, sb.toString()).apply();
    }

    private static List<String> getImportantList() {
        if (prefs == null) return new ArrayList<>();
        String data = prefs.getString(KEY_IMPORTANT, "");
        List<String> list = new ArrayList<>();
        if(!data.isEmpty()) {
            for(String s : data.split("\\n")) {
                if(!s.isEmpty()) list.add(s);
            }
        }
        return list;
    }

    private static void saveImportantList(List<String> list) {
        if (prefs == null) return;
        StringBuilder sb = new StringBuilder();
        for(String s : list) {
            sb.append(s).append("\n");
        }
        prefs.edit().putString(KEY_IMPORTANT, sb.toString()).apply();
    }

    public static void extractAndRemember(String userMessage) {
        if (prefs == null || userMessage == null) return;
        String clean = userMessage.replaceAll("```[\\s\\S]*?```", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() < 10) return;
        String low = clean.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("nama gw ") || low.contains("nama saya ") || low.contains("panggil aku ") || low.contains("panggil gw ")) {
            putAtomicFact("user_name", shortenFact(clean, 48), "EXTRACTED");
        }
        if (low.contains("hp gw ") || low.contains("hp saya ") || low.contains("device ") || low.contains("vivo") || low.contains("xiaomi") || low.contains("samsung") || low.contains("poco")) {
            if (low.contains("non root") || low.contains("non-root") || low.contains("root")) {
                putAtomicFact("device", shortenFact(clean, 64), "EXTRACTED");
            }
        }
        if (low.contains("inget ") || low.contains("ingat ") || low.contains("jangan lupa ") || low.contains("selalu ")) {
            putAtomicFact("pref_" + ((low.hashCode() & 0x7fffffff) % 10), shortenFact(clean, 120), "EXTRACTED");
        }
        if (low.contains("proyek ") || low.contains("project ") || low.contains("termon")) {
            putAtomicFact("project", shortenFact(clean, 110), "EXTRACTED");
        }
        if (low.contains("tanpa komentar") || low.contains("jangan ada komentar") || low.contains("no comment")) {
            putAtomicFact("code_style", "Jangan tulis komentar kode (//, /* */, <!-- -->) kecuali diminta.", "EXTRACTED");
        }
        if (low.contains("ui bersih") || low.contains("buatan manusia")) {
            putAtomicFact("ui_style", "Utamakan desain UI bersih dan teks alami.", "EXTRACTED");
        }
    }

    private static String shortenFact(String s, int maxLen) {
        if (s.length() <= maxLen) return s;
        return s.substring(0, maxLen).trim();
    }

    public static void rememberFact(String key, String value) {
        if (key == null || key.trim().isEmpty() || value == null || value.trim().isEmpty()) return;
        String cleanKey = key.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (cleanKey.isEmpty()) cleanKey = "learned_" + Math.abs(value.hashCode() % 100);
        putAtomicFact(cleanKey, shortenFact(value.trim(), 96));
    }

    private static void putAtomicFact(String key, String value) {
        putAtomicFact(key, value, "INFERRED");
    }

    private static synchronized void putAtomicFact(String key, String value, String confidence) {
        if (prefs == null || key == null || value == null || value.isEmpty()) return;
        String cleanKey = key.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (cleanKey.length() > 48) cleanKey = cleanKey.substring(0, 48);
        String cleanVal = sanitizeMemoryText(value, 160);
        if (cleanKey.isEmpty() || cleanVal.isEmpty()) return;
        String conf = ("EXTRACTED".equals(confidence) || "AMBIGUOUS".equals(confidence)) ? confidence : "INFERRED";
        try {
            org.json.JSONObject obj = new org.json.JSONObject(prefs.getString("atomic_facts_json", "{}"));
            String existing = obj.optString(cleanKey, "");
            if (existing.startsWith("[EXTRACTED] ") && !"EXTRACTED".equals(conf)) {
                return;
            }
            String normVal = cleanVal.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
            java.util.Iterator<String> dupIt = obj.keys();
            while (dupIt.hasNext()) {
                String ek = dupIt.next();
                String rawEv = obj.optString(ek, "").replaceFirst("^\\[(?:EXTRACTED|INFERRED|AMBIGUOUS)\\] ", "");
                String ev = rawEv.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (!ek.equals(cleanKey) && !normVal.isEmpty() && (normVal.equals(ev) || CodebaseIntelligence.similarityScore(cleanVal, rawEv) >= 0.82)) return;
            }
            obj.put(cleanKey, "[" + conf + "] " + cleanVal);
            if (obj.length() > 24) {
                java.util.Iterator<String> keys = obj.keys();
                if (keys.hasNext()) obj.remove(keys.next());
            }
            prefs.edit().putString("atomic_facts_json", obj.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static String getCompactFactContext(int maxFacts) {
        if (prefs == null) return "";
        try {
            org.json.JSONObject obj = new org.json.JSONObject(prefs.getString("atomic_facts_json", "{}"));
            if (obj.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            java.util.Iterator<String> it = obj.keys();
            int n = 0;
            while (it.hasNext() && n < maxFacts) {
                String k = it.next();
                String v = obj.optString(k, "").trim();
                if (!v.isEmpty()) {
                    sb.append("- ").append(k).append(": ").append(v).append("\n");
                    n++;
                }
            }
            return sb.toString().trim();
        } catch (Exception ignored) {
            return "";
        }
    }
}
