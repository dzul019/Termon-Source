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
        this.result = error;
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
        return status == Status.FAILED && retries < 3;
    }

    public void incrementRetry() {
        this.retries++;
        this.status = Status.PENDING;
        this.updatedAt = System.currentTimeMillis();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("goal", goal);
            obj.put("priority", priority.name());
            obj.put("status", status.name());
            obj.put("createdAt", createdAt);
            obj.put("updatedAt", updatedAt);
            obj.put("retries", retries);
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
            Task task = new Task(
                obj.getString("id"),
                obj.getString("goal"),
                Priority.valueOf(obj.getString("priority"))
            );
            task.status = Status.valueOf(obj.getString("status"));
            task.createdAt = obj.getLong("createdAt");
            task.updatedAt = obj.getLong("updatedAt");
            task.retries = obj.optInt("retries", 0);
            task.timeout = obj.optLong("timeout", 30000);
            task.parentId = obj.optString("parentId", null);
            task.result = obj.optString("result", null);
            return task;
        } catch (Exception e) {
            return null;
        }
    }
}
