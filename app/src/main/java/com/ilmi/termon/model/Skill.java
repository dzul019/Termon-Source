package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class Skill {
    public enum SafetyLevel { SAFE, CAUTION, DANGEROUS, CRITICAL }
    public enum Category { SYSTEM, APP, FILE, COMMUNICATION, VISION, NETWORK, DATA, AUTOMATION, UTILITY, MEDIA, CUSTOM }

    public String id;
    public Category category = Category.SYSTEM;
    public int dangerLevel = 1;
    public int level = 1;
    public String name;
    public String description;
    public JSONObject parameters;
    public String handler;
    public boolean requiresRoot;
    public SafetyLevel safetyLevel;
    public boolean enabled;
    public int executionCount;
    public long lastExecuted;

    public Skill(String id, String name, String description, String handler) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.handler = handler;
        this.parameters = new JSONObject();
        this.requiresRoot = false;
        this.safetyLevel = SafetyLevel.SAFE;
        this.enabled = true;
        this.executionCount = 0;
        this.lastExecuted = 0;
    }

    public Skill(String id, String name, String description, Category category, int dangerLevel) {
        this(id, name, description, id);
        this.category = category != null ? category : Category.SYSTEM;
        this.dangerLevel = dangerLevel;
        this.level = dangerLevel;
        if (dangerLevel >= 4) {
            this.safetyLevel = SafetyLevel.CRITICAL;
            this.requiresRoot = true;
        } else if (dangerLevel == 3) {
            this.safetyLevel = SafetyLevel.DANGEROUS;
        } else if (dangerLevel == 2) {
            this.safetyLevel = SafetyLevel.CAUTION;
        } else {
            this.safetyLevel = SafetyLevel.SAFE;
        }
    }

    public Skill addParameter(String name, String type, String defaultValue) {
        try {
            JSONObject param = new JSONObject();
            param.put("type", type);
            param.put("default", defaultValue);
            parameters.put(name, param);
        } catch (Exception ignored) {}
        return this;
    }

    public Skill setRequiresRoot(boolean requiresRoot) {
        this.requiresRoot = requiresRoot;
        return this;
    }

    public Skill setSafetyLevel(SafetyLevel level) {
        this.safetyLevel = level;
        return this;
    }

    public void recordExecution() {
        this.executionCount++;
        this.lastExecuted = System.currentTimeMillis();
    }

    public boolean validateInput(JSONObject input) {
        if (input == null) return false;
        try {
            JSONArray names = parameters.names();
            if (names == null) return true;
            for (int i = 0; i < names.length(); i++) {
                String key = names.getString(i);
                if (!input.has(key)) {
                    JSONObject param = parameters.getJSONObject(key);
                    if (!param.has("default")) return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("name", name);
            obj.put("description", description);
            obj.put("parameters", parameters);
            obj.put("handler", handler);
            obj.put("category", (category != null ? category : Category.SYSTEM).name());
            obj.put("dangerLevel", dangerLevel);
            obj.put("level", level);
            obj.put("requiresRoot", requiresRoot);
            obj.put("safetyLevel", (safetyLevel != null ? safetyLevel : SafetyLevel.SAFE).name());
            obj.put("enabled", enabled);
            obj.put("executionCount", executionCount);
            obj.put("lastExecuted", lastExecuted);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Skill fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Skill skill = new Skill(
                obj.getString("id"),
                obj.getString("name"),
                obj.getString("description"),
                obj.getString("handler")
            );
            skill.parameters = obj.optJSONObject("parameters");
            if (skill.parameters == null) skill.parameters = new JSONObject();
            try {
                skill.category = Category.valueOf(obj.optString("category", "SYSTEM"));
            } catch (Exception ignored) {
                skill.category = Category.SYSTEM;
            }
            skill.dangerLevel = obj.optInt("dangerLevel", 1);
            skill.level = obj.optInt("level", skill.dangerLevel);
            skill.requiresRoot = obj.optBoolean("requiresRoot", false);
            try {
                skill.safetyLevel = SafetyLevel.valueOf(obj.optString("safetyLevel", "SAFE"));
            } catch (Exception ignored) {
                skill.safetyLevel = SafetyLevel.SAFE;
            }
            skill.enabled = obj.optBoolean("enabled", true);
            skill.executionCount = obj.optInt("executionCount", 0);
            skill.lastExecuted = obj.optLong("lastExecuted", 0);
            return skill;
        } catch (Exception e) {
            return null;
        }
    }
}
