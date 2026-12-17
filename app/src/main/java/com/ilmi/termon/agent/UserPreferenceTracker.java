package com.ilmi.termon.agent;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class UserPreferenceTracker {
    private static volatile SharedPreferences prefs;
    private static final String KEY_LIKES = "user_likes";
    private static final String KEY_DISLIKES = "user_dislikes";
    private static final String KEY_AVOID_TOPICS = "avoid_topics";

    public static void init(Context ctx) {
        if (ctx == null) return;
        prefs = ctx.getSharedPreferences("user_preferences", Context.MODE_PRIVATE);
    }

    public static void addLike(String topic) {
        if (prefs == null || topic == null || topic.trim().isEmpty()) return;
        List<String> likes = getList(KEY_LIKES);
        if(!likes.contains(topic)) {
            likes.add(topic);
            saveList(KEY_LIKES, likes);
        }

        List<String> dislikes = getList(KEY_DISLIKES);
        if(dislikes.contains(topic)) {
            dislikes.remove(topic);
            saveList(KEY_DISLIKES, dislikes);
        }
    }

    public static void addDislike(String topic) {
        if (prefs == null || topic == null || topic.trim().isEmpty()) return;
        List<String> dislikes = getList(KEY_DISLIKES);
        if(!dislikes.contains(topic)) {
            dislikes.add(topic);
            saveList(KEY_DISLIKES, dislikes);
        }

        List<String> likes = getList(KEY_LIKES);
        if(likes.contains(topic)) {
            likes.remove(topic);
            saveList(KEY_LIKES, likes);
        }
    }

    public static void addAvoidTopic(String topic) {
        if (prefs == null || topic == null || topic.trim().isEmpty()) return;
        List<String> avoid = getList(KEY_AVOID_TOPICS);
        if(!avoid.contains(topic)) {
            avoid.add(topic);
            saveList(KEY_AVOID_TOPICS, avoid);
        }
    }

    public static void removeAvoidTopic(String topic) {
        if (prefs == null || topic == null) return;
        List<String> avoid = getList(KEY_AVOID_TOPICS);
        avoid.remove(topic);
        saveList(KEY_AVOID_TOPICS, avoid);
    }

    public static List<String> getLikes() {
        return getList(KEY_LIKES);
    }

    public static List<String> getDislikes() {
        return getList(KEY_DISLIKES);
    }

    public static List<String> getAvoidTopics() {
        return getList(KEY_AVOID_TOPICS);
    }

    public static boolean shouldAvoid(String topic) {
        if (prefs == null || topic == null) return false;
        List<String> avoid = getList(KEY_AVOID_TOPICS);
        String lower = topic.toLowerCase(Locale.ROOT);
        for(String a : avoid) {
            if(lower.contains(a.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static String buildPreferenceContext() {
        if (prefs == null) return "";
        List<String> likes = getList(KEY_LIKES);
        List<String> dislikes = getList(KEY_DISLIKES);
        List<String> avoid = getList(KEY_AVOID_TOPICS);

        StringBuilder sb = new StringBuilder();
        if(!likes.isEmpty()) {
            sb.append("✓ SUKA: ").append(likes.toString()).append("\n");
        }
        if(!dislikes.isEmpty()) {
            sb.append("✗ TIDAK SUKA: ").append(dislikes.toString()).append("\n");
        }
        if(!avoid.isEmpty()) {
            sb.append("⛔ JANGAN BAHAS: ").append(avoid.toString()).append("\n");
        }
        return sb.toString();
    }

    public static void clearAll() {
        if (prefs == null) return;
        prefs.edit().clear().apply();
    }

    private static List<String> getList(String key) {
        if (prefs == null) return new ArrayList<>();
        String data = prefs.getString(key, "");
        List<String> list = new ArrayList<>();
        if(!data.isEmpty()) {
            for(String s : data.split("\\n")) {
                if(!s.isEmpty()) list.add(s);
            }
        }
        return list;
    }

    private static void saveList(String key, List<String> list) {
        if (prefs == null || list == null) return;
        StringBuilder sb = new StringBuilder();
        for(String s : list) {
            sb.append(s).append("\n");
        }
        prefs.edit().putString(key, sb.toString()).apply();
    }
}
