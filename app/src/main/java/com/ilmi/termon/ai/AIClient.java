package com.ilmi.termon.ai;

import com.ilmi.termon.agent.CortexMemory;
import com.ilmi.termon.agent.SmartMemory;
import com.ilmi.termon.agent.UserPreferenceTracker;
import com.ilmi.termon.config.AIConfig;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.net.HttpURLConnection;
import java.net.URL;

public class AIClient {
    private static final int MAX_RESPONSE_CHARS = 512 * 1024;
    private static final int MAX_ERROR_CHARS = 8192;

    private static String buildJsonResponse(String message) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("response", message != null ? message : "");
            return obj.toString();
        } catch (Exception ignored) {
            return "{\"response\":\"Error\"}";
        }
    }

    public static String ask(String prompt) {
        if(!AIConfig.AI_ENABLED) {
            return "{\"response\":\"AI Agent sedang nonaktif.\"}";
        }

        if(prompt == null || prompt.trim().isEmpty()) {
            return buildJsonResponse("");
        }

        if(UserPreferenceTracker.shouldAvoid(prompt)) {
            return "{\"response\":\"Maaf, topik itu tidak bisa saya bahas.\"}";
        }

        CortexMemory.cleanupExpired();
        SmartMemory.cleanupExpired();

        String lower = prompt.toLowerCase(Locale.ROOT);

        if(lower.contains("nama") && lower.contains("bukan")) {
            String[] parts = prompt.split("bukan");
            if(parts.length > 1) {
                SmartMemory.saveUserName(parts[1].trim());
            }
        }

        if(lower.contains("tidak suka") || lower.contains("ga suka")) {
            String topic = extractTopic(prompt);
            if(!topic.isEmpty()) {
                UserPreferenceTracker.addDislike(topic);
                UserPreferenceTracker.addAvoidTopic(topic);
                CortexMemory.add("User tidak suka: " + topic, true);
            }
        } else if(lower.contains("suka") || lower.contains("aku suka")) {
            String topic = extractTopic(prompt);
            if(!topic.isEmpty()) {
                UserPreferenceTracker.addLike(topic);
                CortexMemory.add("User suka: " + topic, false);
            }
        }

        SmartMemory.addShortTerm(prompt);
        CortexMemory.add(prompt, false);

        String smartContext = com.ilmi.termon.agent.CodebaseIntelligence.redactSecrets(SmartMemory.buildContext());
        String cortexContext = AIConfig.CORTEX_ENABLED ? com.ilmi.termon.agent.CodebaseIntelligence.redactSecrets(CortexMemory.buildFullContext()) : "";
        String prefContext = com.ilmi.termon.agent.CodebaseIntelligence.redactSecrets(UserPreferenceTracker.buildPreferenceContext());

        String systemPrompt = AIConfig.SYSTEM_PROMPT + "\n\n" + smartContext + "\n" + cortexContext + "\n" + prefContext;
        String fullPrompt = systemPrompt + "\n\nUser: " + prompt;

        try {
            if(AIConfig.useUserApi()) {
                return askUserApi(fullPrompt);
            } else {
                return askDefaultApi(fullPrompt);
            }
        }
        catch(Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return buildJsonResponse("Error: " + com.ilmi.termon.agent.CodebaseIntelligence.redactSecrets(msg));
        }
    }

    private static String extractTopic(String text) {
        text = text.toLowerCase(Locale.ROOT);
        String[] keywords = {"bypass", "gaming", "cool", "performance", "ai", "chat", "game", "charging"};
        for(String kw : keywords) {
            if(text.contains(kw)) return kw;
        }
        return "";
    }

    private static String askUserApi(String prompt) throws Exception {
        if (!"cohere".equalsIgnoreCase(AIConfig.USER_PROVIDER)) {
            return buildJsonResponse("Unsupported provider for AIClient");
        }
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://api.cohere.ai/v1/chat");
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + AIConfig.USER_API_KEY);

            JSONObject body = new JSONObject();
            body.put("model", AIConfig.USER_MODEL);
            body.put("message", prompt);
            body.put("temperature", 0.7);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }

            return readResponse(conn);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String askDefaultApi(String prompt) throws Exception {
        HttpURLConnection conn = null;
        try {
            String workerUrl = com.ilmi.termon.NativeBridge.getNativeConfig(0);
            if (workerUrl == null || workerUrl.isEmpty()) {
                return "{\"response\":\"Worker URL tidak tersedia. Pastikan native library terinisialisasi.\"}";
            }
            java.net.URI u = new java.net.URI(workerUrl.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())
                || u.getHost() == null || u.getHost().trim().isEmpty()
                || u.getUserInfo() != null) {
                return buildJsonResponse("Worker URL tidak valid.");
            }
            URL url = u.toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");

            JSONObject body = new JSONObject();
            body.put("prompt", prompt);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }

            return readResponse(conn);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readResponse(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        boolean ok = code >= 200 && code < 300;
        java.io.InputStream stream = ok ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) {
            return ok ? "" : buildJsonResponse("HTTP " + code);
        }
        int maxChars = ok ? MAX_RESPONSE_CHARS : MAX_ERROR_CHARS;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[2048];
            int n;
            while ((n = br.read(buf)) != -1 && sb.length() < maxChars) {
                int take = Math.min(n, maxChars - sb.length());
                sb.append(buf, 0, take);
            }
            String body = sb.toString();
            if (!ok) {
                String trimmed = com.ilmi.termon.agent.CodebaseIntelligence.redactSecrets(body.trim());
                return buildJsonResponse("HTTP " + code + (trimmed.isEmpty() ? "" : (": " + trimmed)));
            }
            return body;
        }
    }
}
