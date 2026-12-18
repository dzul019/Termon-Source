package com.ilmi.termon.storage;

import android.content.Context;
import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Skill;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SkillRegistry {

    private static volatile SkillRegistry instance;
    private Map<String, Skill> skills = new ConcurrentHashMap<>();
    private File registryFile;

    public static synchronized SkillRegistry getInstance() {
        if (instance == null) {
            instance = new SkillRegistry();
        }
        return instance;
    }

    public void init(Context context) {
        registryFile = new File(context.getFilesDir(), "skill_registry.json");
        loadFromDisk();
        if (skills.isEmpty()) {
            registerDefaultSkills();
        }
    }

    private void registerDefaultSkills() {
        Skill[] defaults = {
            new Skill("toggle_wifi", "Toggle WiFi", "Turn WiFi on or off", Skill.Category.SYSTEM, 1),
            new Skill("toggle_bluetooth", "Toggle Bluetooth", "Turn Bluetooth on or off", Skill.Category.SYSTEM, 1),
            new Skill("toggle_airplane", "Toggle Airplane Mode", "Turn airplane mode on or off", Skill.Category.SYSTEM, 1),
            new Skill("set_brightness", "Set Brightness", "Adjust screen brightness", Skill.Category.SYSTEM, 1),
            new Skill("set_volume", "Set Volume", "Adjust media/ring volume", Skill.Category.SYSTEM, 1),
            new Skill("open_app", "Open App", "Launch an application by package name", Skill.Category.APP, 1),
            new Skill("close_app", "Close App", "Close the current application", Skill.Category.APP, 1),
            new Skill("take_screenshot", "Take Screenshot", "Capture current screen", Skill.Category.SYSTEM, 2),
            new Skill("read_file", "Read File", "Read contents of a file", Skill.Category.FILE, 2),
            new Skill("write_file", "Write File", "Write content to a file", Skill.Category.FILE, 3),
            new Skill("delete_file", "Delete File", "Delete a file", Skill.Category.FILE, 3),
            new Skill("list_directory", "List Directory", "List files in a directory", Skill.Category.FILE, 2),
            new Skill("send_sms", "Send SMS", "Send SMS message", Skill.Category.COMMUNICATION, 3),
            new Skill("make_call", "Make Call", "Place a phone call", Skill.Category.COMMUNICATION, 3),
            new Skill("search_contacts", "Search Contacts", "Search phone contacts", Skill.Category.COMMUNICATION, 1),
            new Skill("get_battery", "Get Battery Info", "Get battery status and info", Skill.Category.SYSTEM, 1),
            new Skill("get_network", "Get Network Info", "Get network status and info", Skill.Category.SYSTEM, 1),
            new Skill("get_location", "Get Location", "Get current device location", Skill.Category.SYSTEM, 2),
            new Skill("analyze_screen", "Analyze Screen", "Analyze current screen with AI", Skill.Category.VISION, 2),
            new Skill("execute_shell", "Execute Shell", "Run a shell command", Skill.Category.SYSTEM, 4)
        };
        for (Skill skill : defaults) {
            if (skill != null && skill.id != null) {
                skills.put(skill.id, skill);
            }
        }
        saveToDisk();
    }

    public void register(Skill skill) {
        if (skill == null || skill.id == null) return;
        skills.put(skill.id, skill);
        Logger.add("[SkillRegistry] Registered skill: " + skill.id);
        saveToDisk();
    }

    public void unregister(String skillId) {
        if (skillId == null) return;
        skills.remove(skillId);
        Logger.add("[SkillRegistry] Unregistered skill: " + skillId);
        saveToDisk();
    }

    public Skill getSkill(String skillId) {
        if (skillId == null) return null;
        return skills.get(skillId);
    }

    public List<Skill> getAllSkills() {
        return new ArrayList<>(skills.values());
    }

    public List<Skill> getSkillsByCategory(Skill.Category category) {
        List<Skill> result = new ArrayList<>();
        for (Skill skill : skills.values()) {
            if (skill.category == category) {
                result.add(skill);
            }
        }
        return result;
    }

    public List<Skill> searchSkills(String query) {
        List<Skill> result = new ArrayList<>();
        if (query == null) return result;
        String q = query.toLowerCase();
        for (Skill skill : skills.values()) {
            if (skill == null) continue;
            boolean matchId = skill.id != null && skill.id.toLowerCase().contains(q);
            boolean matchName = skill.name != null && skill.name.toLowerCase().contains(q);
            boolean matchDesc = skill.description != null && skill.description.toLowerCase().contains(q);
            if (matchId || matchName || matchDesc) {
                result.add(skill);
            }
        }
        return result;
    }

    public boolean hasSkill(String skillId) {
        if (skillId == null) return false;
        return skills.containsKey(skillId);
    }

    public int getSkillCount() {
        return skills.size();
    }

    public String getRegistryInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SKILL REGISTRY ===\n\n");

        Map<Skill.Category, List<Skill>> byCategory = new HashMap<>();
        for (Skill skill : skills.values()) {
            byCategory.computeIfAbsent(skill.category, k -> new ArrayList<>()).add(skill);
        }

        for (Map.Entry<Skill.Category, List<Skill>> entry : byCategory.entrySet()) {
            sb.append(entry.getKey() != null ? entry.getKey().name() : "UNKNOWN").append(" (").append(entry.getValue().size()).append("):\n");
            for (Skill skill : entry.getValue()) {
                sb.append("  - ").append(skill.name).append(" [").append(skill.id).append("]\n");
            }
            sb.append("\n");
        }

        sb.append("Total: ").append(skills.size()).append(" skills\n");
        return sb.toString();
    }

    public String toJson() {
        try {
            JSONArray array = new JSONArray();
            for (Skill skill : skills.values()) {
                array.put(new JSONObject(skill.toJson()));
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public synchronized void saveToDisk() {
        if (registryFile == null) return;
        File tmpFile = new File(registryFile.getParentFile(), registryFile.getName() + ".tmp");
        try {
            String data = toJson();
            try (FileWriter writer = new FileWriter(tmpFile)) {
                writer.write(data);
                writer.flush();
            }
            if (!tmpFile.renameTo(registryFile)) {
                if (registryFile.exists() && registryFile.delete() && tmpFile.renameTo(registryFile)) {
                    return;
                }
                try (FileWriter fallback = new FileWriter(registryFile)) {
                    fallback.write(data);
                    fallback.flush();
                }
                tmpFile.delete();
            }
        } catch (Exception e) {
            try {
                if (tmpFile.exists()) tmpFile.delete();
            } catch (Throwable ignored) {}
            Logger.add("[SkillRegistry] Save error: " + e.getMessage());
        }
    }

    public synchronized void loadFromDisk() {
        if (registryFile == null || !registryFile.exists()) return;
        if (registryFile.length() > 2L * 1024L * 1024L) {
            Logger.add("[SkillRegistry] Load skipped: registry file exceeds 2MB limit");
            return;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(registryFile))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }

            JSONArray array = new JSONArray(sb.toString());
            for (int i = 0; i < array.length(); i++) {
                JSONObject itemObj = array.optJSONObject(i);
                String rawSkill = itemObj != null ? itemObj.toString() : array.optString(i, "");
                Skill skill = Skill.fromJson(rawSkill);
                if (skill != null && skill.id != null) {
                    skills.put(skill.id, skill);
                }
            }
            Logger.add("[SkillRegistry] Loaded " + skills.size() + " skills from disk");
        } catch (Throwable e) {
            Logger.add("[SkillRegistry] Load error: " + e.getMessage());
        }
    }
}
