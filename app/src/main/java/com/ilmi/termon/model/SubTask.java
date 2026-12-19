package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class SubTask {

    public enum Status { PENDING, RUNNING, COMPLETED, FAILED, BLOCKED, SKIPPED }
    public enum Type { TAP, SWIPE, KEY, TEXT, SHELL, FILE_OP, APP_OP, NAVIGATE, WAIT, ANALYZE, CUSTOM }

    public String id;
    public String goalId;
    public String title;
    public String description;
    public Status status;
    public Type type;
    public int order;
    public String dependsOn;
    public JSONObject parameters;
    public String result;
    public String error;
    public long created;
    public long started;
    public long completed;
    public int retryCount;
    public int maxRetries;
    public double timeout;

    public SubTask(String id, String goalId, String title, Type type) {
        this.id = id;
        this.goalId = goalId;
        this.title = title;
        this.type = type;
        this.status = Status.PENDING;
        this.order = 0;
        this.dependsOn = null;
        this.parameters = new JSONObject();
        this.result = null;
        this.error = null;
        this.created = System.currentTimeMillis();
        this.started = 0;
        this.completed = 0;
        this.retryCount = 0;
        this.maxRetries = 3;
        this.timeout = 30000;
    }

    public SubTask setOrder(int order) {
        this.order = order;
        return this;
    }

    public SubTask setDependency(String dependsOn) {
        this.dependsOn = dependsOn;
        return this;
    }

    public SubTask putParam(String key, Object value) {
        try {
            parameters.put(key, value);
        } catch (Exception ignored) {}
        return this;
    }

    public SubTask setTimeout(double timeoutMs) {
        this.timeout = timeoutMs;
        return this;
    }

    public boolean isBlocked() {
        return status == Status.BLOCKED;
    }

    public boolean isReady() {
        return status == Status.PENDING;
    }

    public boolean isTimedOut() {
        if (started <= 0 || status != Status.RUNNING) return false;
        return (System.currentTimeMillis() - started) > timeout;
    }

    public void start() {
        this.status = Status.RUNNING;
        this.started = System.currentTimeMillis();
    }

    public void complete(String result) {
        this.status = Status.COMPLETED;
        this.result = result;
        this.completed = System.currentTimeMillis();
    }

    public void fail(String error) {
        this.status = Status.FAILED;
        this.error = error;
        this.completed = System.currentTimeMillis();
        this.retryCount++;
    }

    public void block(String reason) {
        this.status = Status.BLOCKED;
        this.error = reason;
    }

    public void unblock() {
        if (status == Status.BLOCKED) {
            this.status = Status.PENDING;
            this.error = null;
        }
    }

    public void skip() {
        this.status = Status.SKIPPED;
        this.completed = System.currentTimeMillis();
    }

    public boolean canRetry() {
        return status == Status.FAILED && retryCount < maxRetries;
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("goalId", goalId);
            obj.put("title", title);
            obj.put("description", description);
            obj.put("status", status.name());
            obj.put("type", type.name());
            obj.put("order", order);
            obj.put("dependsOn", dependsOn != null ? dependsOn : JSONObject.NULL);
            obj.put("parameters", parameters);
            obj.put("result", result != null ? result : JSONObject.NULL);
            obj.put("error", error != null ? error : JSONObject.NULL);
            obj.put("created", created);
            obj.put("started", started);
            obj.put("completed", completed);
            obj.put("retryCount", retryCount);
            obj.put("maxRetries", maxRetries);
            obj.put("timeout", timeout);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static SubTask fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            SubTask task = new SubTask(
                obj.getString("id"),
                obj.getString("goalId"),
                obj.getString("title"),
                Type.valueOf(obj.optString("type", "CUSTOM"))
            );
            task.description = obj.optString("description", "");
            task.status = Status.valueOf(obj.optString("status", "PENDING"));
            task.order = obj.optInt("order", 0);
            task.dependsOn = obj.isNull("dependsOn") ? null : obj.optString("dependsOn", null);
            task.parameters = obj.optJSONObject("parameters");
            if (task.parameters == null) task.parameters = new JSONObject();
            task.result = obj.isNull("result") ? null : obj.optString("result", null);
            task.error = obj.isNull("error") ? null : obj.optString("error", null);
            task.created = obj.optLong("created", System.currentTimeMillis());
            task.started = obj.optLong("started", 0);
            task.completed = obj.optLong("completed", 0);
            task.retryCount = obj.optInt("retryCount", 0);
            task.maxRetries = obj.optInt("maxRetries", 3);
            task.timeout = obj.optDouble("timeout", 30000);
            return task;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return "SubTask[" + title + "][" + type + "][" + status + "]";
    }
}
