package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class AgentState {

    public enum Mode { IDLE, LEARNING, EXECUTING, PLANNING, OBSERVING, WAITING, ERROR }
    public enum PowerState { NORMAL, POWER_SAVE, CRITICAL_BATTERY, CHARGING }

    public Mode mode;
    public PowerState powerState;
    public String currentGoalId;
    public String currentTaskId;
    public String currentConversationId;
    public long stateStartTime;
    public int consecutiveErrors;
    public int tasksCompletedToday;
    public int tasksFailedToday;
    public double batteryLevel;
    public boolean isScreenOn;
    public boolean isCharging;
    public String focusedApp;
    public JSONArray activeGoals;
    public JSONArray recentActions;
    public long lastHeartbeat;
    public String lastError;
    public int memoryUsage;
    public int cpuUsage;

    public AgentState() {
        this.mode = Mode.IDLE;
        this.powerState = PowerState.NORMAL;
        this.currentGoalId = null;
        this.currentTaskId = null;
        this.currentConversationId = null;
        this.stateStartTime = System.currentTimeMillis();
        this.consecutiveErrors = 0;
        this.tasksCompletedToday = 0;
        this.tasksFailedToday = 0;
        this.batteryLevel = 100;
        this.isScreenOn = true;
        this.isCharging = false;
        this.focusedApp = "";
        this.activeGoals = new JSONArray();
        this.recentActions = new JSONArray();
        this.lastHeartbeat = System.currentTimeMillis();
        this.lastError = "";
        this.memoryUsage = 0;
        this.cpuUsage = 0;
    }

    public void transition(Mode newMode) {
        this.mode = newMode;
        this.stateStartTime = System.currentTimeMillis();
    }

    public void recordAction(String action) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("action", action);
            obj.put("timestamp", System.currentTimeMillis());
            recentActions.put(obj);
            if (recentActions.length() > 50) {
                JSONArray trimmed = new JSONArray();
                for (int i = recentActions.length() - 20; i < recentActions.length(); i++) {
                    trimmed.put(recentActions.getJSONObject(i));
                }
                recentActions = trimmed;
            }
        } catch (Exception ignored) {}
    }

    public void recordError(String error) {
        this.consecutiveErrors++;
        this.lastError = error;
    }

    public void recordSuccess() {
        this.consecutiveErrors = 0;
        this.tasksCompletedToday++;
    }

    public void recordFailure() {
        this.consecutiveErrors++;
        this.tasksFailedToday++;
    }

    public boolean shouldThrottle() {
        return consecutiveErrors >= 5 ||
               powerState == PowerState.CRITICAL_BATTERY ||
               batteryLevel < 10;
    }

    public boolean canExecute() {
        return mode != Mode.ERROR &&
               mode != Mode.WAITING &&
               !shouldThrottle();
    }

    public long getTimeInCurrentState() {
        return System.currentTimeMillis() - stateStartTime;
    }

    public void updatePowerState(double battery, boolean charging) {
        this.batteryLevel = battery;
        this.isCharging = charging;
        if (battery < 10) {
            this.powerState = PowerState.CRITICAL_BATTERY;
        } else if (battery < 20) {
            this.powerState = PowerState.POWER_SAVE;
        } else if (charging) {
            this.powerState = PowerState.CHARGING;
        } else {
            this.powerState = PowerState.NORMAL;
        }
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("mode", mode.name());
            obj.put("powerState", powerState.name());
            obj.put("currentGoalId", currentGoalId != null ? currentGoalId : JSONObject.NULL);
            obj.put("currentTaskId", currentTaskId != null ? currentTaskId : JSONObject.NULL);
            obj.put("currentConversationId", currentConversationId != null ? currentConversationId : JSONObject.NULL);
            obj.put("stateStartTime", stateStartTime);
            obj.put("consecutiveErrors", consecutiveErrors);
            obj.put("tasksCompletedToday", tasksCompletedToday);
            obj.put("tasksFailedToday", tasksFailedToday);
            obj.put("batteryLevel", batteryLevel);
            obj.put("isScreenOn", isScreenOn);
            obj.put("isCharging", isCharging);
            obj.put("focusedApp", focusedApp);
            obj.put("activeGoals", activeGoals);
            obj.put("recentActions", recentActions);
            obj.put("lastHeartbeat", lastHeartbeat);
            obj.put("lastError", lastError);
            obj.put("memoryUsage", memoryUsage);
            obj.put("cpuUsage", cpuUsage);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static AgentState fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            AgentState state = new AgentState();
            state.mode = Mode.valueOf(obj.optString("mode", "IDLE"));
            state.powerState = PowerState.valueOf(obj.optString("powerState", "NORMAL"));
            state.currentGoalId = obj.optString("currentGoalId", null);
            state.currentTaskId = obj.optString("currentTaskId", null);
            state.currentConversationId = obj.optString("currentConversationId", null);
            state.stateStartTime = obj.optLong("stateStartTime", System.currentTimeMillis());
            state.consecutiveErrors = obj.optInt("consecutiveErrors", 0);
            state.tasksCompletedToday = obj.optInt("tasksCompletedToday", 0);
            state.tasksFailedToday = obj.optInt("tasksFailedToday", 0);
            state.batteryLevel = obj.optDouble("batteryLevel", 100);
            state.isScreenOn = obj.optBoolean("isScreenOn", true);
            state.isCharging = obj.optBoolean("isCharging", false);
            state.focusedApp = obj.optString("focusedApp", "");
            state.activeGoals = obj.optJSONArray("activeGoals");
            if (state.activeGoals == null) state.activeGoals = new JSONArray();
            state.recentActions = obj.optJSONArray("recentActions");
            if (state.recentActions == null) state.recentActions = new JSONArray();
            state.lastHeartbeat = obj.optLong("lastHeartbeat", System.currentTimeMillis());
            state.lastError = obj.optString("lastError", "");
            state.memoryUsage = obj.optInt("memoryUsage", 0);
            state.cpuUsage = obj.optInt("cpuUsage", 0);
            return state;
        } catch (Exception e) {
            return new AgentState();
        }
    }

    @Override
    public String toString() {
        return "AgentState[" + mode + "|" + powerState + "|errors:" + consecutiveErrors + "]";
    }
}
