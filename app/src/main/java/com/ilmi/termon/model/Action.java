package com.ilmi.termon.model;

import org.json.JSONObject;

public class Action {
    public enum Type { TAP, SWIPE, KEY, TEXT, SHELL, FILE_READ, FILE_WRITE, APP_OPEN, URL_OPEN, WAIT, BACK, HOME }
    public enum SafetyLevel { SAFE, CAUTION, DANGEROUS, CRITICAL }

    public String id;
    public Type type;
    public JSONObject parameters;
    public String result;
    public long timestamp;
    public SafetyLevel safetyLevel;
    public boolean executed;
    public boolean canUndo;
    public String undoAction;

    public Action(String id, Type type) {
        this.id = id;
        this.type = type;
        this.parameters = new JSONObject();
        this.result = null;
        this.timestamp = System.currentTimeMillis();
        this.safetyLevel = getDefaultSafety(type);
        this.executed = false;
        this.canUndo = false;
        this.undoAction = null;
    }

    public Action putParam(String key, Object value) {
        try {
            parameters.put(key, value);
        } catch (Exception ignored) {}
        return this;
    }

    public int getX() { return parameters.optInt("x", -1); }
    public int getY() { return parameters.optInt("y", -1); }
    public int getX1() { return parameters.optInt("x1", -1); }
    public int getY1() { return parameters.optInt("y1", -1); }
    public int getX2() { return parameters.optInt("x2", -1); }
    public int getY2() { return parameters.optInt("y2", -1); }
    public int getDuration() { return parameters.optInt("duration", 300); }
    public int getKeycode() { return parameters.optInt("keycode", -1); }
    public String getText() { return parameters.optString("text", ""); }
    public String getPath() { return parameters.optString("path", ""); }
    public String getContent() { return parameters.optString("content", ""); }
    public String getPackage() { return parameters.optString("package", ""); }
    public String getUrl() { return parameters.optString("url", ""); }

    public void markExecuted(String result) {
        this.executed = true;
        this.result = result;
    }

    public void setUndo(String undoAction) {
        this.canUndo = true;
        this.undoAction = undoAction;
    }

    public static SafetyLevel getDefaultSafety(Type type) {
        switch (type) {
            case TAP:
            case SWIPE:
            case KEY:
            case TEXT:
            case WAIT:
            case BACK:
            case HOME:
                return SafetyLevel.SAFE;
            case APP_OPEN:
            case URL_OPEN:
                return SafetyLevel.CAUTION;
            case SHELL:
                return SafetyLevel.DANGEROUS;
            case FILE_WRITE:
                return SafetyLevel.DANGEROUS;
            case FILE_READ:
                return SafetyLevel.SAFE;
            default:
                return SafetyLevel.CAUTION;
        }
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("type", type.name());
            obj.put("parameters", parameters);
            obj.put("result", result != null ? result : JSONObject.NULL);
            obj.put("timestamp", timestamp);
            obj.put("safetyLevel", safetyLevel.name());
            obj.put("executed", executed);
            obj.put("canUndo", canUndo);
            obj.put("undoAction", undoAction != null ? undoAction : JSONObject.NULL);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Action fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Action action = new Action(
                obj.getString("id"),
                Type.valueOf(obj.getString("type"))
            );
            action.parameters = obj.optJSONObject("parameters");
            if (action.parameters == null) action.parameters = new JSONObject();
            action.result = obj.isNull("result") ? null : obj.optString("result", null);
            action.timestamp = obj.optLong("timestamp", System.currentTimeMillis());
            action.safetyLevel = SafetyLevel.valueOf(obj.optString("safetyLevel", "SAFE"));
            action.executed = obj.optBoolean("executed", false);
            action.canUndo = obj.optBoolean("canUndo", false);
            action.undoAction = obj.isNull("undoAction") ? null : obj.optString("undoAction", null);
            return action;
        } catch (Exception e) {
            return null;
        }
    }
}
