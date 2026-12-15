package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public class Plan {
    public enum Status { DRAFT, ACTIVE, PAUSED, COMPLETED, FAILED, CANCELLED }

    public String id;
    public String goal;
    public List<PlanStep> steps;
    public Status status;
    public long createdAt;
    public long completedAt;
    public int currentStepIndex;

    public Plan(String id, String goal) {
        this.id = id;
        this.goal = goal;
        this.steps = new ArrayList<>();
        this.status = Status.DRAFT;
        this.createdAt = System.currentTimeMillis();
        this.completedAt = 0;
        this.currentStepIndex = 0;
    }

    public Plan addStep(String description, String action, String expected) {
        steps.add(new PlanStep(steps.size(), description, action, expected));
        return this;
    }

    public Plan addStep(String description, String action, String expected, String dependsOn) {
        steps.add(new PlanStep(steps.size(), description, action, expected, dependsOn));
        return this;
    }

    public void activate() {
        if (status == Status.DRAFT) {
            status = Status.ACTIVE;
            currentStepIndex = 0;
        }
    }

    public void pause() {
        status = Status.PAUSED;
    }

    public void resume() {
        if (status == Status.PAUSED) {
            status = Status.ACTIVE;
        }
    }

    public void complete() {
        status = Status.COMPLETED;
        completedAt = System.currentTimeMillis();
    }

    public void fail(String reason) {
        status = Status.FAILED;
        completedAt = System.currentTimeMillis();
    }

    public void cancel() {
        status = Status.CANCELLED;
        completedAt = System.currentTimeMillis();
    }

    public PlanStep getCurrentStep() {
        if (currentStepIndex >= 0 && currentStepIndex < steps.size()) {
            return steps.get(currentStepIndex);
        }
        return null;
    }

    public PlanStep getNextStep() {
        currentStepIndex++;
        return getCurrentStep();
    }

    public boolean isComplete() {
        return currentStepIndex >= steps.size();
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public double getProgress() {
        if (steps.isEmpty()) return 0.0;
        return (double) currentStepIndex / steps.size();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("goal", goal);
            obj.put("status", status.name());
            obj.put("createdAt", createdAt);
            obj.put("completedAt", completedAt);
            obj.put("currentStepIndex", currentStepIndex);
            JSONArray stepsArray = new JSONArray();
            for (PlanStep step : steps) {
                stepsArray.put(new JSONObject(step.toJson()));
            }
            obj.put("steps", stepsArray);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Plan fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Plan plan = new Plan(
                obj.getString("id"),
                obj.getString("goal")
            );
            plan.status = Status.valueOf(obj.optString("status", "DRAFT"));
            plan.createdAt = obj.optLong("createdAt", System.currentTimeMillis());
            plan.completedAt = obj.optLong("completedAt", 0);
            plan.currentStepIndex = obj.optInt("currentStepIndex", 0);
            JSONArray stepsArray = obj.optJSONArray("steps");
            if (stepsArray != null) {
                for (int i = 0; i < stepsArray.length(); i++) {
                    JSONObject stepObj = stepsArray.optJSONObject(i);
                    if (stepObj == null) {
                        String rawStep = stepsArray.optString(i, "");
                        if (!rawStep.isEmpty()) stepObj = new JSONObject(rawStep);
                    }
                    if (stepObj != null) {
                        PlanStep ps = PlanStep.fromJson(stepObj);
                        if (ps != null) plan.steps.add(ps);
                    }
                }
            }
            return plan;
        } catch (Exception e) {
            return null;
        }
    }

    public static class PlanStep {
        public int index;
        public String description;
        public String action;
        public String expected;
        public String dependsOn;
        public boolean completed;
        public String result;

        public PlanStep(int index, String description, String action, String expected) {
            this(index, description, action, expected, null);
        }

        public PlanStep(int index, String description, String action, String expected, String dependsOn) {
            this.index = index;
            this.description = description;
            this.action = action;
            this.expected = expected;
            this.dependsOn = dependsOn;
            this.completed = false;
            this.result = null;
        }

        public void markComplete(String result) {
            this.completed = true;
            this.result = result;
        }

        public String toJson() {
            try {
                JSONObject obj = new JSONObject();
                obj.put("index", index);
                obj.put("description", description);
                obj.put("action", action);
                obj.put("expected", expected);
                obj.put("dependsOn", dependsOn != null ? dependsOn : JSONObject.NULL);
                obj.put("completed", completed);
                obj.put("result", result != null ? result : JSONObject.NULL);
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        public static PlanStep fromJson(JSONObject obj) {
            try {
                PlanStep step = new PlanStep(
                    obj.getInt("index"),
                    obj.getString("description"),
                    obj.getString("action"),
                    obj.getString("expected"),
                    obj.optString("dependsOn", null)
                );
                step.completed = obj.optBoolean("completed", false);
                step.result = obj.optString("result", null);
                return step;
            } catch (Exception e) {
                return null;
            }
        }
    }
}
