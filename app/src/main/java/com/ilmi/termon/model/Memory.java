package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class Memory {
    public enum Type { EPISODIC, SEMANTIC, PROCEDURAL, PREFERENCE, WORKING }

    public String id;
    public Type type;
    public String content;
    public long timestamp;
    public long ttl;
    public String[] tags;
    public double importance;
    public int accessCount;
    public long lastAccessed;
    public long lastAccess;

    public Memory(String id, Type type, String content) {
        this.id = id;
        this.type = type;
        this.content = content;
        this.timestamp = System.currentTimeMillis();
        this.ttl = getDefaultTTL(type);
        this.tags = new String[0];
        this.importance = 0.5;
        this.accessCount = 0;
        this.lastAccessed = this.timestamp;
        this.lastAccess = this.timestamp;
    }

    public Memory(String id, Type type, String content, long ttl) {
        this(id, type, content);
        this.ttl = ttl;
    }

    public Memory setTags(String... tags) {
        this.tags = tags;
        return this;
    }

    public Memory setImportance(double importance) {
        this.importance = Math.max(0.0, Math.min(1.0, importance));
        return this;
    }

    public boolean isExpired() {
        if (type == Type.PROCEDURAL || type == Type.PREFERENCE) return false;
        return System.currentTimeMillis() - timestamp > ttl;
    }

    public long getRemainingTime() {
        if (isExpired()) return 0;
        return ttl - (System.currentTimeMillis() - timestamp);
    }

    public void access() {
        this.accessCount++;
        this.lastAccessed = System.currentTimeMillis();
        if (type == Type.EPISODIC && accessCount > 5) {
            this.importance = Math.min(1.0, this.importance + 0.1);
        }
    }

    public double getRecencyScore() {
        long age = System.currentTimeMillis() - timestamp;
        long day = 86400000;
        return Math.exp(-age / (7.0 * day));
    }

    public double getFrequencyScore() {
        return Math.min(1.0, accessCount / 10.0);
    }

    public double getCompositeScore() {
        return (importance * 0.4) + (getRecencyScore() * 0.35) + (getFrequencyScore() * 0.25);
    }

    public static long getDefaultTTL(Type type) {
        long day = 86400000;
        switch (type) {
            case EPISODIC: return 7 * day;
            case SEMANTIC: return 30 * day;
            case PROCEDURAL: return 365 * day;
            case PREFERENCE: return 365 * day;
            case WORKING: return day;
            default: return 7 * day;
        }
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("type", type.name());
            obj.put("content", content);
            obj.put("timestamp", timestamp);
            obj.put("ttl", ttl);
            obj.put("importance", importance);
            obj.put("accessCount", accessCount);
            obj.put("lastAccessed", lastAccessed);
            JSONArray tagArray = new JSONArray();
            for (String tag : tags) tagArray.put(tag);
            obj.put("tags", tagArray);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Memory fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Memory memory = new Memory(
                obj.getString("id"),
                Type.valueOf(obj.getString("type")),
                obj.getString("content"),
                obj.optLong("ttl", 604800000)
            );
            memory.timestamp = obj.getLong("timestamp");
            memory.importance = obj.optDouble("importance", 0.5);
            memory.accessCount = obj.optInt("accessCount", 0);
            memory.lastAccessed = obj.optLong("lastAccessed", memory.timestamp);
            JSONArray tagArray = obj.optJSONArray("tags");
            if (tagArray != null) {
                memory.tags = new String[tagArray.length()];
                for (int i = 0; i < tagArray.length(); i++) {
                    memory.tags[i] = tagArray.getString(i);
                }
            }
            return memory;
        } catch (Exception e) {
            return null;
        }
    }
}
