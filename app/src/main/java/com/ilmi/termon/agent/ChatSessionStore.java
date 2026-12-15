package com.ilmi.termon.agent;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public class ChatSessionStore {
    private static final String PREFS = "termon_chat_sessions_v1";
    private static final String KEY_SESSIONS = "sessions_json";
    private static final String ARCHIVE_FILE = "chat_sessions.json.gz";
    private static final Object FILE_LOCK = new Object();
    private static final int MAX_CONTENT_CHARS = 16384;
    private static final int MAX_TRACE_CHARS = 2048;

    public static class MessageItem {
        public final String role;
        public final String content;
        public final String trace;
        public final String fileOut;
        public MessageItem(String role, String content, String trace, String fileOut) {
            this.role = role != null ? role : "assistant";
            this.content = content != null ? content : "";
            this.trace = trace != null ? trace : "";
            this.fileOut = fileOut != null ? fileOut : "";
        }
    }

    public static class Session {
        public String id;
        public String title;
        public long updatedAt;
        public final List<MessageItem> messages = new ArrayList<>();
    }

    private final SharedPreferences prefs;
    private final File archiveFile;

    public ChatSessionStore(Context ctx) {
        Context app = ctx.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.archiveFile = new File(app.getFilesDir(), ARCHIVE_FILE);
        migrateLegacyIfNeeded();
    }

    private void migrateLegacyIfNeeded() {
        if (!archiveFile.exists()) {
            String legacy = prefs.getString(KEY_SESSIONS, "");
            if (legacy != null && legacy.startsWith("[") && legacy.length() > 2) {
                writeGzip(legacy);
                prefs.edit().remove(KEY_SESSIONS).apply();
            }
        }
    }

    private String readGzip() {
        synchronized (FILE_LOCK) {
            if (!archiveFile.exists()) return "[]";
            try (GZIPInputStream gis = new GZIPInputStream(new FileInputStream(archiveFile));
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = gis.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "[]";
            }
        }
    }

    private void writeGzip(String json) {
        synchronized (FILE_LOCK) {
            File tmp = new File(archiveFile.getParentFile(), ARCHIVE_FILE + ".tmp");
            try {
                try (GZIPOutputStream gos = new GZIPOutputStream(new FileOutputStream(tmp))) {
                    gos.write(json.getBytes(StandardCharsets.UTF_8));
                }
                if (!tmp.renameTo(archiveFile)) {
                    try (FileInputStream fis = new FileInputStream(tmp);
                         FileOutputStream fos = new FileOutputStream(archiveFile)) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = fis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    tmp.delete();
                }
            } catch (Exception ignored) {
                if (tmp.exists()) tmp.delete();
            }
        }
    }

    public synchronized List<Session> listSessions() {
        List<Session> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(readGzip());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Session s = new Session();
                s.id = o.optString("id", "s_" + i);
                s.title = o.optString("title", "Obrolan Baru");
                s.updatedAt = o.optLong("updatedAt", System.currentTimeMillis());
                JSONArray msgs = o.optJSONArray("messages");
                if (msgs != null) {
                    for (int m = 0; m < msgs.length(); m++) {
                        JSONObject mo = msgs.optJSONObject(m);
                        if (mo != null) {
                            s.messages.add(new MessageItem(
                                mo.optString("role", "user"),
                                mo.optString("content", ""),
                                mo.optString("trace", ""),
                                mo.optString("fileOut", "")
                            ));
                        }
                    }
                }
                list.add(s);
            }
        } catch (Exception ignored) {}
        Collections.sort(list, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return list;
    }

    public synchronized Session createSession(String title) {
        Session s = new Session();
        s.id = "s_" + System.currentTimeMillis();
        s.title = (title != null && !title.trim().isEmpty()) ? title.trim() : "Obrolan Baru";
        s.updatedAt = System.currentTimeMillis();
        List<Session> all = listSessions();
        all.add(0, s);
        saveAll(all);
        return s;
    }

    public synchronized Session getSession(String id) {
        for (Session s : listSessions()) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    public synchronized void appendMessage(String sessionId, String role, String content, String trace, String fileOut) {
        List<Session> all = listSessions();
        Session target = null;
        for (Session s : all) {
            if (s.id.equals(sessionId)) {
                target = s;
                break;
            }
        }
        if (target == null) {
            target = new Session();
            target.id = sessionId != null ? sessionId : ("s_" + System.currentTimeMillis());
            target.title = "Obrolan Baru";
            all.add(0, target);
        }
        String safeContent = content != null ? content : "";
        target.messages.add(new MessageItem(role, safeContent, trace, fileOut));
        if ("user".equals(role) && ("Obrolan Baru".equals(target.title) || target.title.isEmpty())) {
            String clean = safeContent.replaceAll("\\s+", " ").trim();
            target.title = clean.length() > 36 ? clean.substring(0, 36) + "…" : clean;
        }
        target.updatedAt = System.currentTimeMillis();
        saveAll(all);
    }

    public synchronized void renameSession(String sessionId, String newTitle) {
        if (newTitle == null || newTitle.trim().isEmpty()) return;
        List<Session> all = listSessions();
        for (Session s : all) {
            if (s.id.equals(sessionId)) {
                s.title = newTitle.trim();
                break;
            }
        }
        saveAll(all);
    }

    public synchronized void deleteMessageAt(String sessionId, int index) {
        if (sessionId == null || index < 0) return;
        List<Session> all = listSessions();
        for (Session s : all) {
            if (sessionId.equals(s.id)) {
                if (index < s.messages.size()) {
                    s.messages.remove(index);
                    s.updatedAt = System.currentTimeMillis();
                    saveAll(all);
                }
                return;
            }
        }
    }

    public synchronized void trimFrom(String sessionId, int index) {
        if (sessionId == null || index < 0) return;
        List<Session> all = listSessions();
        for (Session s : all) {
            if (sessionId.equals(s.id)) {
                if (index < s.messages.size()) {
                    while (s.messages.size() > index) {
                        s.messages.remove(s.messages.size() - 1);
                    }
                    s.updatedAt = System.currentTimeMillis();
                    saveAll(all);
                }
                return;
            }
        }
    }

    public synchronized void removeLastAssistantIfPresent(String sessionId) {
        if (sessionId == null) return;
        List<Session> all = listSessions();
        for (Session s : all) {
            if (sessionId.equals(s.id)) {
                if (!s.messages.isEmpty()) {
                    MessageItem last = s.messages.get(s.messages.size() - 1);
                    if (last != null && !"user".equals(last.role)) {
                        s.messages.remove(s.messages.size() - 1);
                        s.updatedAt = System.currentTimeMillis();
                        saveAll(all);
                    }
                }
                return;
            }
        }
    }

    public synchronized void deleteSession(String sessionId) {
        List<Session> all = listSessions();
        all.removeIf(s -> s.id.equals(sessionId));
        saveAll(all);
    }

    public synchronized void clearAll() {
        if (archiveFile.exists()) archiveFile.delete();
        prefs.edit().remove(KEY_SESSIONS).apply();
    }

    public synchronized String exportSessionText(String sessionId) {
        Session s = getSession(sessionId);
        if (s == null || s.messages.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(s.title).append("\n\n");
        for (MessageItem m : s.messages) {
            sb.append("user".equals(m.role) ? "Anda: " : "Termon AI: ").append(m.content).append("\n\n");
        }
        return sb.toString().trim();
    }

    private void saveAll(List<Session> list) {
        try {
            List<Session> sorted = new ArrayList<>(list);
            Collections.sort(sorted, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
            JSONArray arr = new JSONArray();
            int limit = Math.min(sorted.size(), 40);
            for (int i = 0; i < limit; i++) {
                Session s = sorted.get(i);
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("title", s.title);
                o.put("updatedAt", s.updatedAt);
                JSONArray msgs = new JSONArray();
                int mStart = Math.max(0, s.messages.size() - 80);
                for (int m = mStart; m < s.messages.size(); m++) {
                    MessageItem mi = s.messages.get(m);
                    JSONObject mo = new JSONObject();
                    mo.put("role", mi.role);
                    String c = mi.content != null ? mi.content : "";
                    if (c.length() > MAX_CONTENT_CHARS) c = c.substring(0, MAX_CONTENT_CHARS);
                    mo.put("content", c);
                    if (!mi.trace.isEmpty()) {
                        String t = mi.trace.length() > MAX_TRACE_CHARS ? mi.trace.substring(0, MAX_TRACE_CHARS) : mi.trace;
                        mo.put("trace", t);
                    }
                    if (!mi.fileOut.isEmpty()) mo.put("fileOut", mi.fileOut);
                    msgs.put(mo);
                }
                o.put("messages", msgs);
                arr.put(o);
            }
            writeGzip(arr.toString());
        } catch (Exception ignored) {}
    }
}
