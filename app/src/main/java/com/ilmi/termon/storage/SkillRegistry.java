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

public class SkillRegistry {

    private static SkillRegistry instance;
    private Map<String, Skill> skills = new HashMap<>();
    private File registryFile;

    public static SkillRegistry getInstance() {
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
        register(new Skill("toggle_wifi", "Toggle WiFi", "Turn WiFi on or off", Skill.Category.SYSTEM, 1));
        register(new Skill("toggle_bluetooth", "Toggle Bluetooth", "Turn Bluetooth on or off", Skill.Category.SYSTEM, 1));
        register(new Skill("toggle_airplane", "Toggle Airplane Mode", "Turn airplane mode on or off", Skill.Category.SYSTEM, 1));
        register(new Skill("set_brightness", "Set Brightness", "Adjust screen brightness", Skill.Category.SYSTEM, 1));
        register(new Skill("set_volume", "Set Volume", "Adjust media/ring volume", Skill.Category.SYSTEM, 1));
        register(new Skill("open_app", "Open App", "Launch an application by package name", Skill.Category.APP, 1));
        register(new Skill("close_app", "Close App", "Close the current application", Skill.Category.APP, 1));
        register(new Skill("take_screenshot", "Take Screenshot", "Capture current screen", Skill.Category.SYSTEM, 2));
        register(new Skill("read_file", "Read File", "Read contents of a file", Skill.Category.FILE, 2));
        register(new Skill("write_file", "Write File", "Write content to a file", Skill.Category.FILE, 3));
        register(new Skill("delete_file", "Delete File", "Delete a file", Skill.Category.FILE, 3));
        register(new Skill("list_directory", "List Directory", "List files in a directory", Skill.Category.FILE, 2));
        register(new Skill("send_sms", "Send SMS", "Send SMS message", Skill.Category.COMMUNICATION, 3));
        register(new Skill("make_call", "Make Call", "Place a phone call", Skill.Category.COMMUNICATION, 3));
        register(new Skill("search_contacts", "Search Contacts", "Search phone contacts", Skill.Category.COMMUNICATION, 1));
        register(new Skill("get_battery", "Get Battery Info", "Get battery status and info", Skill.Category.SYSTEM, 1));
        register(new Skill("get_network", "Get Network Info", "Get network status and info", Skill.Category.SYSTEM, 1));
        register(new Skill("get_location", "Get Location", "Get current device location", Skill.Category.SYSTEM, 2));
        register(new Skill("analyze_screen", "Analyze Screen", "Analyze current screen with AI", Skill.Category.VISION, 2));
        register(new Skill("execute_shell", "Execute Shell", "Run a shell command", Skill.Category.SYSTEM, 4));
    }

    public void register(Skill skill) {
        skills.put(skill.id, skill);
        Logger.add("[SkillRegistry] Registered skill: " + skill.id);
        saveToDisk();
    }

    public void unregister(String skillId) {
        skills.remove(skillId);
        Logger.add("[SkillRegistry] Unregistered skill: " + skillId);
        saveToDisk();
    }

    public Skill getSkill(String skillId) {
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
        String q = query.toLowerCase();
        for (Skill skill : skills.values()) {
            if (skill.id.toLowerCase().contains(q) ||
                skill.name.toLowerCase().contains(q) ||
                skill.description.toLowerCase().contains(q)) {
                result.add(skill);
            }
        }
        return result;
    }

    public boolean hasSkill(String skillId) {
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
            sb.append(entry.getKey().name()).append(" (").append(entry.getValue().size()).append("):\n");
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

    public void saveToDisk() {
        if (registryFile == null) return;
        try {
            FileWriter writer = new FileWriter(registryFile);
            writer.write(toJson());
            writer.close();
        } catch (Exception e) {
            Logger.add("[SkillRegistry] Save error: " + e.getMessage());
        }
    }

    public void loadFromDisk() {
        if (registryFile == null || !registryFile.exists()) return;
        try {
            BufferedReader reader = new BufferedReader(new FileReader(registryFile));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            JSONArray array = new JSONArray(sb.toString());
            for (int i = 0; i < array.length(); i++) {
                JSONObject itemObj = array.optJSONObject(i);
                String rawSkill = itemObj != null ? itemObj.toString() : array.optString(i, "");
                Skill skill = Skill.fromJson(rawSkill);
                if (skill != null) {
                    skills.put(skill.id, skill);
                }
            }
            Logger.add("[SkillRegistry] Loaded " + skills.size() + " skills from disk");
        } catch (Exception e) {
            Logger.add("[SkillRegistry] Load error: " + e.getMessage());
        }
    }
}
