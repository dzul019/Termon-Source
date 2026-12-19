package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class Task {
    public enum Priority { CRITICAL, HIGH, MEDIUM, NORMAL, LOW }
    public enum Status { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED, PAUSED }
    public enum Type {
        GENERAL, SYSTEM, AUTOMATION, COMMUNICATION, ANALYSIS;
        public static Type fromSubTaskType(SubTask.Type t) { return GENERAL; }
    }

    public String id;
    public String goal;
    public String title;
    public String description;
    public Type type = Type.GENERAL;
    public String plan;
    public String error;
    public long created;
    public long started;
    public long completed;
    public int retryCount;
    public int maxRetries = 3;
    public JSONArray tags = new JSONArray();
    public Priority priority;
    public Status status;
    public long createdAt;
    public long updatedAt;
    public int retries;
    public long timeout;
    public String parentId;
    public String result;

    public Task(String id, String goal, Priority priority) {
        this.id = id;
        this.goal = goal;
        this.priority = priority;
        this.status = Status.PENDING;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
        this.retryCount = 0;
        this.retries = 0;
        this.timeout = 30000;
        this.parentId = null;
        this.title = goal;
        this.description = "";
        this.created = this.createdAt;
        this.result = null;
    }

    public Task(String id, String title, String description) {
        this(id, title, Priority.NORMAL);
        this.title = title;
        this.description = description != null ? description : "";
    }

    public void start() {
        this.status = Status.RUNNING;
        this.updatedAt = System.currentTimeMillis();
    }

    public void complete(String result) {
        this.status = Status.COMPLETED;
        this.result = result;
        this.updatedAt = System.currentTimeMillis();
    }

    public void fail(String error) {
        this.status = Status.FAILED;
        this.error = error;
        this.updatedAt = System.currentTimeMillis();
    }

    public void cancel() {
        this.status = Status.CANCELLED;
        this.updatedAt = System.currentTimeMillis();
    }

    public void pause() {
        this.status = Status.PAUSED;
        this.updatedAt = System.currentTimeMillis();
    }

    public void resume() {
        this.status = Status.RUNNING;
        this.updatedAt = System.currentTimeMillis();
    }

    public boolean isTerminal() {
        return status == Status.COMPLETED || status == Status.FAILED || status == Status.CANCELLED;
    }

    public boolean canRetry() {
        return status == Status.FAILED && retryCount < maxRetries;
    }

    public void incrementRetry() {
        this.retryCount++;
        this.retries = this.retryCount;
        this.status = Status.PENDING;
        this.updatedAt = System.currentTimeMillis();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("goal", goal);
            obj.put("title", title != null ? title : JSONObject.NULL);
            obj.put("description", description != null ? description : "");
            obj.put("type", type != null ? type.name() : Type.GENERAL.name());
            obj.put("plan", plan != null ? plan : JSONObject.NULL);
            obj.put("error", error != null ? error : JSONObject.NULL);
            obj.put("created", created);
            obj.put("started", started);
            obj.put("completed", completed);
            int syncedRetries = Math.max(retryCount, retries);
            obj.put("retryCount", syncedRetries);
            obj.put("maxRetries", maxRetries);
            obj.put("tags", tags != null ? tags : new JSONArray());
            obj.put("priority", priority != null ? priority.name() : Priority.NORMAL.name());
            obj.put("status", status != null ? status.name() : Status.PENDING.name());
            obj.put("createdAt", createdAt);
            obj.put("updatedAt", updatedAt);
            obj.put("retries", syncedRetries);
            obj.put("timeout", timeout);
            obj.put("parentId", parentId != null ? parentId : JSONObject.NULL);
            obj.put("result", result != null ? result : JSONObject.NULL);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Task fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Priority prio = Priority.NORMAL;
            try {
                prio = Priority.valueOf(obj.optString("priority", Priority.NORMAL.name()));
            } catch (Exception ignored) {}
            Task task = new Task(
                obj.getString("id"),
                obj.getString("goal"),
                prio
            );
            task.title = obj.isNull("title") ? task.goal : obj.optString("title", task.goal);
            task.description = obj.optString("description", "");
            try {
                task.type = Type.valueOf(obj.optString("type", Type.GENERAL.name()));
            } catch (Exception ignored) {
                task.type = Type.GENERAL;
            }
            task.plan = obj.isNull("plan") ? null : obj.optString("plan", null);
            task.error = obj.isNull("error") ? null : obj.optString("error", null);
            try {
                task.status = Status.valueOf(obj.optString("status", Status.PENDING.name()));
            } catch (Exception ignored) {
                task.status = Status.PENDING;
            }
            task.createdAt = obj.optLong("createdAt", task.createdAt);
            task.created = obj.optLong("created", task.createdAt);
            task.started = obj.optLong("started", 0L);
            task.completed = obj.optLong("completed", 0L);
            task.updatedAt = obj.optLong("updatedAt", task.createdAt);
            int rc = obj.optInt("retryCount", -1);
            int r = obj.optInt("retries", -1);
            int syncedRetries = rc >= 0 ? rc : (r >= 0 ? r : 0);
            task.retryCount = syncedRetries;
            task.maxRetries = obj.optInt("maxRetries", 3);
            JSONArray loadedTags = obj.optJSONArray("tags");
            task.tags = loadedTags != null ? loadedTags : new JSONArray();
            task.retries = syncedRetries;
            task.timeout = obj.optLong("timeout", 30000);
            task.parentId = obj.isNull("parentId") ? null : obj.optString("parentId", null);
            task.result = obj.isNull("result") ? null : obj.optString("result", null);
            return task;
        } catch (Exception e) {
            return null;
        }
    }
}
