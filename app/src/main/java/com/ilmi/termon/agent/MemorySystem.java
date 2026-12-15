package com.ilmi.termon.agent;
import com.ilmi.termon.model.Event;

import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Memory;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MemorySystem {

    private static MemorySystem instance;
    private final Map<String, Memory> memories = new ConcurrentHashMap<>();
    private File memoryDir;
    private static final String MEMORY_FILE = "memories.json";
    private static final int MAX_EPISODIC = 100;
    private static final int MAX_SEMANTIC = 200;
    private static final int MAX_WORKING = 50;

    public static MemorySystem getInstance() {
        if (instance == null) {
            instance = new MemorySystem();
        }
        return instance;
    }

    public void init(android.content.Context context) {
        memoryDir = new File(context.getFilesDir(), "agent_memory");
        if (!memoryDir.exists()) {
            memoryDir.mkdirs();
        }
        load();
    }

    public Memory add(Memory.Type type, String content) {
        return add(type, content, Memory.getDefaultTTL(type));
    }

    public Memory add(Memory.Type type, String content, long ttl) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Memory memory = new Memory(id, type, content, ttl);
        memories.put(id, memory);
        trimIfNeeded(type);
        save();
        EventBus.getInstance().publish(
            new Event("mem_" + id, Event.Type.MEMORY_ADDED)
                .put("type", type.name())
                .put("id", id)
        );
        return memory;
    }

    public Memory add(String content) {
        return add(Memory.Type.EPISODIC, content);
    }

    public void savePreference(String key, String value) {
        String content = key + "=" + value;
        Memory existing = findByTag("pref:" + key);
        if (existing != null) {
            existing.content = content;
            existing.timestamp = System.currentTimeMillis();
        } else {
            add(Memory.Type.PREFERENCE, content).setTags("pref:" + key);
        }
        save();
    }

    public String getPreference(String key) {
        Memory m = findByTag("pref:" + key);
        if (m != null && m.content.contains("=")) {
            return m.content.split("=", 2)[1];
        }
        return null;
    }

    public Memory findById(String id) {
        Memory m = memories.get(id);
        if (m != null && !m.isExpired()) {
            m.access();
            return m;
        }
        if (m != null && m.isExpired()) {
            memories.remove(id);
        }
        return null;
    }

    public Memory findByTag(String tag) {
        for (Memory m : memories.values()) {
            if (!m.isExpired()) {
                for (String t : m.tags) {
                    if (t.equals(tag)) {
                        m.access();
                        return m;
                    }
                }
            }
        }
        return null;
    }

    public List<Memory> search(String query) {
        List<Memory> results = new ArrayList<>();
        String q = query.toLowerCase();
        for (Memory m : memories.values()) {
            if (!m.isExpired() && m.content.toLowerCase().contains(q)) {
                results.add(m);
            }
        }
        Collections.sort(results, (a, b) -> Double.compare(b.getCompositeScore(), a.getCompositeScore()));
        return results;
    }

    public List<Memory> searchByType(Memory.Type type) {
        List<Memory> results = new ArrayList<>();
        for (Memory m : memories.values()) {
            if (!m.isExpired() && m.type == type) {
                results.add(m);
            }
        }
        Collections.sort(results, (a, b) -> Double.compare(b.getCompositeScore(), a.getCompositeScore()));
        return results;
    }

    public String buildContext(int maxMemories) {
        List<Memory> relevant = new ArrayList<>();
        relevant.addAll(searchByType(Memory.Type.WORKING));
        relevant.addAll(searchByType(Memory.Type.SEMANTIC));
        relevant.addAll(searchByType(Memory.Type.PROCEDURAL));

        Collections.sort(relevant, (a, b) -> Double.compare(b.getCompositeScore(), a.getCompositeScore()));

        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Memory m : relevant) {
            if (count >= maxMemories) break;
            sb.append("[").append(m.type.name()).append("] ").append(m.content).append("\n");
            count++;
        }
        return sb.toString();
    }

    public void consolidate() {
        List<Memory> episodic = searchByType(Memory.Type.EPISODIC);
        for (Memory m : episodic) {
            if (m.accessCount > 5 && m.importance > 0.7) {
                m.type = Memory.Type.SEMANTIC;
                m.ttl = Memory.getDefaultTTL(Memory.Type.SEMANTIC);
                Logger.add("[Memory] Consolidated: " + m.id);
            }
        }
        save();
    }

    public int cleanupExpired() {
        int removed = 0;
        List<String> toRemove = new ArrayList<>();
        for (Map.Entry<String, Memory> entry : memories.entrySet()) {
            if (entry.getValue().isExpired()) {
                toRemove.add(entry.getKey());
            }
        }
        for (String id : toRemove) {
            memories.remove(id);
            removed++;
            EventBus.getInstance().publish(
                new Event("mem_exp_" + id, Event.Type.MEMORY_EXPIRED).put("id", id)
            );
        }
        if (removed > 0) save();
        return removed;
    }

    private void trimIfNeeded(Memory.Type type) {
        int count = 0;
        for (Memory m : memories.values()) {
            if (m.type == type && !m.isExpired()) count++;
        }

        int max;
        switch (type) {
            case EPISODIC: max = MAX_EPISODIC; break;
            case SEMANTIC: max = MAX_SEMANTIC; break;
            case WORKING: max = MAX_WORKING; break;
            default: return;
        }

        if (count > max) {
            List<Memory> list = searchByType(type);
            for (int i = max; i < list.size(); i++) {
                memories.remove(list.get(i).id);
            }
        }
    }

    private void save() {
        if (memoryDir == null) return;
        try {
            File file = new File(memoryDir, MEMORY_FILE);
            JSONArray array = new JSONArray();
            for (Memory m : memories.values()) {
                array.put(new JSONObject(m.toJson()));
            }
            FileWriter writer = new FileWriter(file);
            writer.write(array.toString(2));
            writer.close();
        } catch (Exception e) {
            Logger.add("[Memory] Save error: " + e.getMessage());
        }
    }

    private void load() {
        if (memoryDir == null) return;
        try {
            File file = new File(memoryDir, MEMORY_FILE);
            if (!file.exists()) return;
            BufferedReader reader = new BufferedReader(new FileReader(file));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            JSONArray array = new JSONArray(sb.toString());
            for (int i = 0; i < array.length(); i++) {
                Memory m = Memory.fromJson(array.getJSONObject(i).toString());
                if (m != null && !m.isExpired()) {
                    memories.put(m.id, m);
                }
            }
            Logger.add("[Memory] Loaded " + memories.size() + " memories");
        } catch (Exception e) {
            Logger.add("[Memory] Load error: " + e.getMessage());
        }
    }

    public int size() {
        return memories.size();
    }

    public void clear() {
        memories.clear();
        save();
    }

    public void reset() {
        memories.clear();
        if (memoryDir != null) {
            File file = new File(memoryDir, MEMORY_FILE);
            if (file.exists()) file.delete();
        }
    }
}
