package com.ilmi.termon.model;

import org.json.JSONArray;
import org.json.JSONObject;

public class Conversation {

    public enum Role { USER, AGENT, SYSTEM }
    public enum State { ACTIVE, WAITING, PROCESSING, COMPLETED, INTERRUPTED }

    public String id;
    public String sessionId;
    public State state;
    public JSONArray messages;
    public String context;
    public String currentTopic;
    public long created;
    public long lastActivity;
    public int turnCount;
    public int maxTurns;
    public String goalId;

    public Conversation(String id, String sessionId) {
        this.id = id;
        this.sessionId = sessionId;
        this.state = State.ACTIVE;
        this.messages = new JSONArray();
        this.context = "";
        this.currentTopic = "";
        this.created = System.currentTimeMillis();
        this.lastActivity = System.currentTimeMillis();
        this.turnCount = 0;
        this.maxTurns = 50;
        this.goalId = null;
    }

    public Conversation addMessage(Role role, String content) {
        try {
            JSONObject msg = new JSONObject();
            msg.put("role", role.name());
            msg.put("content", content);
            msg.put("timestamp", System.currentTimeMillis());
            messages.put(msg);
            turnCount++;
            lastActivity = System.currentTimeMillis();
        } catch (Exception ignored) {}
        return this;
    }

    public String getLastUserMessage() {
        try {
            for (int i = messages.length() - 1; i >= 0; i--) {
                JSONObject msg = messages.getJSONObject(i);
                if (msg.getString("role").equals(Role.USER.name())) {
                    return msg.getString("content");
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    public String getLastAgentMessage() {
        try {
            for (int i = messages.length() - 1; i >= 0; i--) {
                JSONObject msg = messages.getJSONObject(i);
                if (msg.getString("role").equals(Role.AGENT.name())) {
                    return msg.getString("content");
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    public String getContextWindow(int maxMessages) {
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, messages.length() - maxMessages);
        try {
            for (int i = start; i < messages.length(); i++) {
                JSONObject msg = messages.getJSONObject(i);
                sb.append(msg.getString("role")).append(": ").append(msg.getString("content")).append("\n");
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }

    public boolean isExpired() {
        return System.currentTimeMillis() - lastActivity > 30 * 60 * 1000;
    }

    public boolean isAtMaxTurns() {
        return turnCount >= maxTurns;
    }

    public void complete() {
        this.state = State.COMPLETED;
        this.lastActivity = System.currentTimeMillis();
    }

    public void interrupt() {
        this.state = State.INTERRUPTED;
        this.lastActivity = System.currentTimeMillis();
    }

    public void resume() {
        this.state = State.ACTIVE;
        this.lastActivity = System.currentTimeMillis();
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Conversation[turns=").append(turnCount);
        sb.append(", topic=").append(currentTopic);
        sb.append(", state=").append(state);
        sb.append("]");
        return sb.toString();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("sessionId", sessionId);
            obj.put("state", state.name());
            obj.put("messages", messages);
            obj.put("context", context);
            obj.put("currentTopic", currentTopic);
            obj.put("created", created);
            obj.put("lastActivity", lastActivity);
            obj.put("turnCount", turnCount);
            obj.put("maxTurns", maxTurns);
            obj.put("goalId", goalId != null ? goalId : JSONObject.NULL);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Conversation fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Conversation conv = new Conversation(
                obj.getString("id"),
                obj.getString("sessionId")
            );
            conv.state = State.valueOf(obj.optString("state", "ACTIVE"));
            conv.messages = obj.optJSONArray("messages");
            if (conv.messages == null) conv.messages = new JSONArray();
            conv.context = obj.optString("context", "");
            conv.currentTopic = obj.optString("currentTopic", "");
            conv.created = obj.optLong("created", System.currentTimeMillis());
            conv.lastActivity = obj.optLong("lastActivity", System.currentTimeMillis());
            conv.turnCount = obj.optInt("turnCount", 0);
            conv.maxTurns = obj.optInt("maxTurns", 50);
            conv.goalId = obj.optString("goalId", null);
            return conv;
        } catch (Exception e) {
            return null;
        }
    }
}
