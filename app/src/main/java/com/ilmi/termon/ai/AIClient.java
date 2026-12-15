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
    public static String ask(String prompt) {
        if(!AIConfig.AI_ENABLED) {
            return "{\"response\":\"AI Agent sedang nonaktif.\"}";
        }

        if(UserPreferenceTracker.shouldAvoid(prompt)) {
            return "{\"response\":\"Maaf, topik itu tidak bisa saya bahas.\"}";
        }

        CortexMemory.cleanupExpired();
        SmartMemory.cleanupExpired();

        if(prompt.toLowerCase(Locale.ROOT).contains("nama") && prompt.toLowerCase(Locale.ROOT).contains("bukan")) {
            String[] parts = prompt.split("bukan");
            if(parts.length > 1) {
                SmartMemory.saveUserName(parts[1].trim());
            }
        }

        if(prompt.toLowerCase(Locale.ROOT).contains("suka") || prompt.toLowerCase(Locale.ROOT).contains("aku suka")) {
            String topic = extractTopic(prompt);
            if(!topic.isEmpty()) {
                UserPreferenceTracker.addLike(topic);
                CortexMemory.add("User suka: " + topic, false);
            }
        }

        if(prompt.toLowerCase(Locale.ROOT).contains("tidak suka") || prompt.toLowerCase(Locale.ROOT).contains("ga suka")) {
            String topic = extractTopic(prompt);
            if(!topic.isEmpty()) {
                UserPreferenceTracker.addDislike(topic);
                UserPreferenceTracker.addAvoidTopic(topic);
                CortexMemory.add("User tidak suka: " + topic, true);
            }
        }

        SmartMemory.addShortTerm(prompt);
        CortexMemory.add(prompt, false);

        String smartContext = SmartMemory.buildContext();
        String cortexContext = AIConfig.CORTEX_ENABLED ? CortexMemory.buildFullContext() : "";
        String prefContext = UserPreferenceTracker.buildPreferenceContext();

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
            return "{\"response\":\"Error: " + e.getMessage() + "\"}";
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
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://api.cohere.ai/v1/chat");
            conn = (HttpURLConnection) url.openConnection();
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
            URL url = new URL(workerUrl);
            conn = (HttpURLConnection) url.openConnection();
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
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        }
    }
}
