package com.ilmi.termon.model;

import org.json.JSONObject;

public class Event {
    public enum Type {
        TASK_STARTED, TASK_COMPLETED, TASK_FAILED, TASK_CANCELLED, TASK_PAUSED,
        MEMORY_ADDED, MEMORY_EXPIRED, MEMORY_CONSOLIDATED,
        SKILL_EXECUTED, SKILL_FAILED, SKILL_REGISTERED,
        CONTEXT_CHANGED,
        THERMAL_ALERT, BATTERY_ALERT, NETWORK_CHANGED,
        AGENT_STARTED, AGENT_STOPPED, AGENT_ERROR,
        USER_INPUT, USER_CANCEL, USER_CONFIRM,
        RATE_LIMIT_TRIGGER, SAFETY_BLOCK,
        HEARTBEAT_CYCLE, PLAN_CREATED, PLAN_COMPLETED, PLAN_FAILED,
        GOAL_COMPLETED, VISION_ANALYSIS, LEARNING_COMPLETED, SYNC_COMPLETED
    }

    public enum Priority { LOW, NORMAL, HIGH, CRITICAL }

    public String id;
    public Type type;
    public JSONObject payload;
    public long timestamp;
    public Priority priority;
    public boolean sticky;

    public Event(String id, Type type) {
        this.id = id;
        this.type = type;
        this.payload = new JSONObject();
        this.timestamp = System.currentTimeMillis();
        this.priority = Priority.NORMAL;
        this.sticky = false;
    }

    public Event put(String key, Object value) {
        try {
            payload.put(key, value);
        } catch (Exception ignored) {}
        return this;
    }

    public Event setPriority(Priority priority) {
        this.priority = priority;
        return this;
    }

    public Event setSticky(boolean sticky) {
        this.sticky = sticky;
        return this;
    }

    public String get(String key) {
        return payload.optString(key, null);
    }

    public int getInt(String key, int defaultValue) {
        return payload.optInt(key, defaultValue);
    }

    public long getLong(String key, long defaultValue) {
        return payload.optLong(key, defaultValue);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return payload.optBoolean(key, defaultValue);
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("type", type.name());
            obj.put("payload", payload);
            obj.put("timestamp", timestamp);
            obj.put("priority", priority.name());
            obj.put("sticky", sticky);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Event fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Event event = new Event(
                obj.getString("id"),
                Type.valueOf(obj.getString("type"))
            );
            event.payload = obj.optJSONObject("payload");
            if (event.payload == null) event.payload = new JSONObject();
            event.timestamp = obj.optLong("timestamp", System.currentTimeMillis());
            event.priority = Priority.valueOf(obj.optString("priority", "NORMAL"));
            event.sticky = obj.optBoolean("sticky", false);
            return event;
        } catch (Exception e) {
            return null;
        }
    }
}
