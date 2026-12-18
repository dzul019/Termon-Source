package com.ilmi.termon.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.ilmi.termon.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class EventLogger extends SQLiteOpenHelper {

    private static volatile EventLogger instance;
    private static final String DB_NAME = "events.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_EVENTS = "events";
    private static final String COL_ID = "id";
    private static final String COL_TYPE = "type";
    private static final String COL_SOURCE = "source";
    private static final String COL_MESSAGE = "message";
    private static final String COL_DATA = "data";
    private static final String COL_TIMESTAMP = "timestamp";
    private static final String COL_IMPORTANCE = "importance";
    private static final String COL_PERSISTENT = "persistent";

    public static synchronized EventLogger getInstance(Context context) {
        if (instance == null) {
            instance = new EventLogger(context.getApplicationContext());
        }
        return instance;
    }

    private EventLogger(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.enableWriteAheadLogging();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_EVENTS + " (" +
            COL_ID + " TEXT PRIMARY KEY, " +
            COL_TYPE + " TEXT NOT NULL, " +
            COL_SOURCE + " TEXT, " +
            COL_MESSAGE + " TEXT NOT NULL, " +
            COL_DATA + " TEXT, " +
            COL_TIMESTAMP + " INTEGER NOT NULL, " +
            COL_IMPORTANCE + " INTEGER DEFAULT 0, " +
            COL_PERSISTENT + " INTEGER DEFAULT 0" +
        ")";
        db.execSQL(createTable);

        db.execSQL("CREATE INDEX idx_type ON " + TABLE_EVENTS + "(" + COL_TYPE + ")");
        db.execSQL("CREATE INDEX idx_timestamp ON " + TABLE_EVENTS + "(" + COL_TIMESTAMP + ")");
        db.execSQL("CREATE INDEX idx_importance ON " + TABLE_EVENTS + "(" + COL_IMPORTANCE + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_EVENTS);
        onCreate(db);
    }

    public synchronized long logEvent(String type, String source, String message) {
        return logEvent(type, source, message, null, 0, false);
    }

    public synchronized long logEvent(String type, String source, String message, String data, int importance, boolean persistent) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        String id = type + "_" + System.currentTimeMillis() + "_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        values.put(COL_ID, id);
        values.put(COL_TYPE, type);
        values.put(COL_SOURCE, source);
        values.put(COL_MESSAGE, message);
        values.put(COL_DATA, data);
        values.put(COL_TIMESTAMP, System.currentTimeMillis());
        values.put(COL_IMPORTANCE, importance);
        values.put(COL_PERSISTENT, persistent ? 1 : 0);

        long result = db.insert(TABLE_EVENTS, null, values);
        if (importance >= 3) {
            Logger.add("[EventLogger] " + type + " [" + source + "]: " + message);
        }
        return result;
    }

    public synchronized List<EventRecord> getRecentEvents(int limit) {
        List<EventRecord> events = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_EVENTS, null, null, null, null, null, COL_TIMESTAMP + " DESC", String.valueOf(limit))) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    events.add(cursorToRecord(cursor));
                }
            }
        }
        return events;
    }

    public synchronized List<EventRecord> getEventsByType(String type) {
        List<EventRecord> events = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_EVENTS, null, COL_TYPE + "=?", new String[]{type}, null, null, COL_TIMESTAMP + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    events.add(cursorToRecord(cursor));
                }
            }
        }
        return events;
    }

    public synchronized List<EventRecord> getPersistentEvents() {
        List<EventRecord> events = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_EVENTS, null, COL_PERSISTENT + "=1", null, null, null, COL_TIMESTAMP + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    events.add(cursorToRecord(cursor));
                }
            }
        }
        return events;
    }

    public synchronized List<EventRecord> getHighImportanceEvents(int minImportance) {
        List<EventRecord> events = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_EVENTS, null, COL_IMPORTANCE + ">=?", new String[]{String.valueOf(minImportance)}, null, null, COL_TIMESTAMP + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    events.add(cursorToRecord(cursor));
                }
            }
        }
        return events;
    }

    public synchronized List<EventRecord> searchEvents(String query) {
        List<EventRecord> events = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_EVENTS, null,
            COL_MESSAGE + " LIKE ? OR " + COL_SOURCE + " LIKE ?",
            new String[]{"%" + query + "%", "%" + query + "%"},
            null, null, COL_TIMESTAMP + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    events.add(cursorToRecord(cursor));
                }
            }
        }
        return events;
    }

    public synchronized int deleteOldEvents(long maxAgeMs) {
        SQLiteDatabase db = getWritableDatabase();
        long cutoff = System.currentTimeMillis() - maxAgeMs;
        int deleted = db.delete(TABLE_EVENTS, COL_TIMESTAMP + "<? AND " + COL_PERSISTENT + "=0", new String[]{String.valueOf(cutoff)});
        Logger.add("[EventLogger] Deleted " + deleted + " old events");
        return deleted;
    }

    public synchronized int clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_EVENTS, null, null);
        Logger.add("[EventLogger] Cleared all events");
        return deleted;
    }

    public synchronized int getEventCount() {
        SQLiteDatabase db = getReadableDatabase();
        int count = 0;
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_EVENTS, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                count = cursor.getInt(0);
            }
        }
        return count;
    }

    public synchronized String getStats() {
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder sb = new StringBuilder();

        try (Cursor cursor = db.rawQuery(
            "SELECT " + COL_TYPE + ", COUNT(*) as count " +
            "FROM " + TABLE_EVENTS + " GROUP BY " + COL_TYPE + " ORDER BY count DESC", null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String type = cursor.getString(0);
                    int count = cursor.getInt(1);
                    sb.append(type).append(": ").append(count).append("\n");
                }
            }
        }

        sb.append("\nTotal: ").append(getEventCount()).append(" events\n");
        sb.append("Persistent: ").append(getPersistentEvents().size()).append("\n");
        return sb.toString();
    }

    public String exportToJson() {
        try {
            List<EventRecord> all = getRecentEvents(1000);
            JSONArray array = new JSONArray();
            for (EventRecord e : all) {
                array.put(new JSONObject(e.toJson()));
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    private EventRecord cursorToRecord(Cursor cursor) {
        EventRecord record = new EventRecord();
        record.id = cursor.getString(cursor.getColumnIndexOrThrow(COL_ID));
        record.type = cursor.getString(cursor.getColumnIndexOrThrow(COL_TYPE));
        record.source = cursor.getString(cursor.getColumnIndexOrThrow(COL_SOURCE));
        record.message = cursor.getString(cursor.getColumnIndexOrThrow(COL_MESSAGE));
        record.data = cursor.getString(cursor.getColumnIndexOrThrow(COL_DATA));
        record.timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP));
        record.importance = cursor.getInt(cursor.getColumnIndexOrThrow(COL_IMPORTANCE));
        record.persistent = cursor.getInt(cursor.getColumnIndexOrThrow(COL_PERSISTENT)) == 1;
        return record;
    }

    public static class EventRecord {
        public String id;
        public String type;
        public String source;
        public String message;
        public String data;
        public long timestamp;
        public int importance;
        public boolean persistent;

        public String toJson() {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", id);
                obj.put("type", type);
                obj.put("source", source);
                obj.put("message", message);
                obj.put("data", data);
                obj.put("timestamp", timestamp);
                obj.put("importance", importance);
                obj.put("persistent", persistent);
                return obj.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @Override
        public String toString() {
            return "[" + type + "] " + message + " (" + source + ")";
        }
    }
}
