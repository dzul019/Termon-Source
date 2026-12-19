package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class Goal {

    public enum Status { ACTIVE, COMPLETED, FAILED, PAUSED, ARCHIVED }
    public enum Priority { LOW, MEDIUM, HIGH, CRITICAL }
    public enum Category { TASK, LEARNING, OPTIMIZATION, MAINTENANCE, EXPLORATION, USER_REQUEST }

    public String id;
    public String title;
    public String description;
    public Status status;
    public Priority priority;
    public Category category;
    public long created;
    public long deadline;
    public double progress;
    public String parentGoalId;
    public JSONArray subTaskIds;
    public JSONArray tags;
    public String result;
    public int retryCount;
    public int maxRetries;

    public Goal(String id, String title, String description) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.status = Status.ACTIVE;
        this.priority = Priority.MEDIUM;
        this.category = Category.TASK;
        this.created = System.currentTimeMillis();
        this.deadline = 0;
        this.progress = 0.0;
        this.parentGoalId = null;
        this.subTaskIds = new JSONArray();
        this.tags = new JSONArray();
        this.result = null;
        this.retryCount = 0;
        this.maxRetries = 3;
    }

    public Goal addSubTask(String subTaskId) {
        subTaskIds.put(subTaskId);
        return this;
    }

    public Goal addTag(String tag) {
        tags.put(tag);
        return this;
    }

    public void updateProgress(double newProgress) {
        this.progress = Math.max(0, Math.min(100, newProgress));
        if (this.progress >= 100) {
            this.status = Status.COMPLETED;
        }
    }

    public boolean isExpired() {
        if (deadline <= 0) return false;
        return System.currentTimeMillis() > deadline;
    }

    public boolean canRetry() {
        return retryCount < maxRetries;
    }

    public void markFailed(String reason) {
        this.status = Status.FAILED;
        this.result = reason;
    }

    public void markCompleted(String result) {
        this.status = Status.COMPLETED;
        this.result = result;
        this.progress = 100;
    }

    public void pause() {
        this.status = Status.PAUSED;
    }

    public void resume() {
        this.status = Status.ACTIVE;
    }

    public void archive() {
        this.status = Status.ARCHIVED;
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("title", title);
            obj.put("description", description);
            obj.put("status", status.name());
            obj.put("priority", priority.name());
            obj.put("category", category.name());
            obj.put("created", created);
            obj.put("deadline", deadline);
            obj.put("progress", progress);
            obj.put("parentGoalId", parentGoalId != null ? parentGoalId : JSONObject.NULL);
            obj.put("subTaskIds", subTaskIds);
            obj.put("tags", tags);
            obj.put("result", result != null ? result : JSONObject.NULL);
            obj.put("retryCount", retryCount);
            obj.put("maxRetries", maxRetries);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Goal fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Goal goal = new Goal(
                obj.getString("id"),
                obj.getString("title"),
                obj.getString("description")
            );
            goal.status = Status.valueOf(obj.optString("status", "ACTIVE"));
            goal.priority = Priority.valueOf(obj.optString("priority", "MEDIUM"));
            goal.category = Category.valueOf(obj.optString("category", "TASK"));
            goal.created = obj.optLong("created", System.currentTimeMillis());
            goal.deadline = obj.optLong("deadline", 0);
            goal.progress = obj.optDouble("progress", 0);
            goal.parentGoalId = obj.isNull("parentGoalId") ? null : obj.optString("parentGoalId", null);
            goal.subTaskIds = obj.optJSONArray("subTaskIds");
            if (goal.subTaskIds == null) goal.subTaskIds = new JSONArray();
            goal.tags = obj.optJSONArray("tags");
            if (goal.tags == null) goal.tags = new JSONArray();
            goal.result = obj.isNull("result") ? null : obj.optString("result", null);
            goal.retryCount = obj.optInt("retryCount", 0);
            goal.maxRetries = obj.optInt("maxRetries", 3);
            return goal;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return "Goal[" + title + "][" + status + "][" + String.format("%.1f", progress) + "%]";
    }
}
