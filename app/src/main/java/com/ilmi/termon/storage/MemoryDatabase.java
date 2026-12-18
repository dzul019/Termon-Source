package com.ilmi.termon.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Memory;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MemoryDatabase extends SQLiteOpenHelper {

    private static volatile MemoryDatabase instance;
    private static final String DB_NAME = "memory.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_MEMORIES = "memories";
    private static final String COL_ID = "id";
    private static final String COL_TYPE = "type";
    private static final String COL_CONTENT = "content";
    private static final String COL_TAGS = "tags";
    private static final String COL_TIMESTAMP = "timestamp";
    private static final String COL_TTL = "ttl";
    private static final String COL_ACCESS_COUNT = "access_count";
    private static final String COL_LAST_ACCESS = "last_access";
    private static final String COL_IMPORTANCE = "importance";

    public static MemoryDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (MemoryDatabase.class) {
                if (instance == null) {
                    instance = new MemoryDatabase(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private MemoryDatabase(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try { db.enableWriteAheadLogging(); } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_MEMORIES + " (" +
            COL_ID + " TEXT PRIMARY KEY, " +
            COL_TYPE + " TEXT NOT NULL, " +
            COL_CONTENT + " TEXT NOT NULL, " +
            COL_TAGS + " TEXT, " +
            COL_TIMESTAMP + " INTEGER NOT NULL, " +
            COL_TTL + " INTEGER DEFAULT 0, " +
            COL_ACCESS_COUNT + " INTEGER DEFAULT 0, " +
            COL_LAST_ACCESS + " INTEGER DEFAULT 0, " +
            COL_IMPORTANCE + " REAL DEFAULT 0.5" +
        ")";
        db.execSQL(createTable);

        db.execSQL("CREATE INDEX idx_type ON " + TABLE_MEMORIES + "(" + COL_TYPE + ")");
        db.execSQL("CREATE INDEX idx_timestamp ON " + TABLE_MEMORIES + "(" + COL_TIMESTAMP + ")");
        db.execSQL("CREATE INDEX idx_tags ON " + TABLE_MEMORIES + "(" + COL_TAGS + ")");
        db.execSQL("CREATE INDEX idx_importance ON " + TABLE_MEMORIES + "(" + COL_IMPORTANCE + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_MEMORIES);
        onCreate(db);
    }

    public synchronized long saveMemory(Memory memory) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ID, memory.id);
        values.put(COL_TYPE, memory.type.name());
        values.put(COL_CONTENT, memory.content);
        JSONArray tagsArr = new JSONArray();
        if (memory.tags != null) {
            for (String tag : memory.tags) {
                if (tag != null) tagsArr.put(tag);
            }
        }
        values.put(COL_TAGS, tagsArr.toString());
        values.put(COL_TIMESTAMP, memory.timestamp);
        values.put(COL_TTL, memory.ttl);
        values.put(COL_ACCESS_COUNT, memory.accessCount);
        values.put(COL_LAST_ACCESS, memory.lastAccessed > 0 ? memory.lastAccessed : memory.lastAccess);
        values.put(COL_IMPORTANCE, memory.importance);

        long result = db.insertWithOnConflict(TABLE_MEMORIES, null, values, SQLiteDatabase.CONFLICT_REPLACE);
        Logger.add("[MemoryDatabase] Saved memory: " + memory.id);
        return result;
    }

    public Memory getMemory(String id) {
        SQLiteDatabase db = getReadableDatabase();
        Memory memory = null;
        try (Cursor cursor = db.query(TABLE_MEMORIES, null, COL_ID + "=?", new String[]{id}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                memory = cursorToMemory(cursor);
            }
        }
        if (memory != null) {
            incrementAccess(id);
        }
        return memory;
    }

    public List<Memory> getMemoriesByType(Memory.Type type) {
        return getMemoriesByType(type, -1);
    }

    public List<Memory> getMemoriesByType(Memory.Type type, int limit) {
        List<Memory> memories = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        String query = "SELECT * FROM " + TABLE_MEMORIES + " WHERE " + COL_TYPE + "=? ORDER BY " + COL_IMPORTANCE + " DESC";
        if (limit > 0) query += " LIMIT " + limit;

        try (Cursor cursor = db.rawQuery(query, new String[]{type.name()})) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    memories.add(cursorToMemory(cursor));
                }
            }
        }
        return memories;
    }

    public List<Memory> searchMemories(String query) {
        List<Memory> memories = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_MEMORIES, null,
            COL_CONTENT + " LIKE ? OR " + COL_TAGS + " LIKE ?",
            new String[]{"%" + query + "%", "%" + query + "%"},
            null, null, COL_IMPORTANCE + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    memories.add(cursorToMemory(cursor));
                }
            }
        }
        return memories;
    }

    public List<Memory> getRecentMemories(int limit) {
        List<Memory> memories = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_MEMORIES, null, null, null, null, null, COL_TIMESTAMP + " DESC", String.valueOf(limit))) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    memories.add(cursorToMemory(cursor));
                }
            }
        }
        return memories;
    }

    public List<Memory> getExpiredMemories() {
        List<Memory> expired = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        long now = System.currentTimeMillis();

        try (Cursor cursor = db.query(TABLE_MEMORIES, null,
            COL_TTL + " > 0 AND (" + COL_TIMESTAMP + " + " + COL_TTL + ") < ? AND " + COL_TYPE + " NOT IN (?, ?)",
            new String[]{String.valueOf(now), Memory.Type.PROCEDURAL.name(), Memory.Type.PREFERENCE.name()},
            null, null, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    expired.add(cursorToMemory(cursor));
                }
            }
        }
        return expired;
    }

    public synchronized int cleanupExpired() {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int deleted = db.delete(TABLE_MEMORIES,
            COL_TTL + " > 0 AND (" + COL_TIMESTAMP + " + " + COL_TTL + ") < ? AND " + COL_TYPE + " NOT IN (?, ?)",
            new String[]{String.valueOf(now), Memory.Type.PROCEDURAL.name(), Memory.Type.PREFERENCE.name()});
        if (deleted > 0) {
            Logger.add("[MemoryDatabase] Cleaned up " + deleted + " expired memories");
        }
        return deleted;
    }

    public synchronized int deleteMemory(String id) {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_MEMORIES, COL_ID + "=?", new String[]{id});
        Logger.add("[MemoryDatabase] Deleted memory: " + id);
        return deleted;
    }

    public synchronized int clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_MEMORIES, null, null);
        Logger.add("[MemoryDatabase] Cleared all memories");
        return deleted;
    }

    public int getMemoryCount() {
        SQLiteDatabase db = getReadableDatabase();
        int count = 0;
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_MEMORIES, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                count = cursor.getInt(0);
            }
        }
        return count;
    }

    public String getStats() {
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder sb = new StringBuilder();

        try (Cursor cursor = db.rawQuery(
            "SELECT " + COL_TYPE + ", COUNT(*) as count, AVG(" + COL_IMPORTANCE + ") as avg_imp " +
            "FROM " + TABLE_MEMORIES + " GROUP BY " + COL_TYPE, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String type = cursor.getString(0);
                    int count = cursor.getInt(1);
                    double avgImp = cursor.getDouble(2);
                    sb.append(type).append(": ").append(count).append(" memories (avg importance: ").append(String.format("%.2f", avgImp)).append(")\n");
                }
            }
        }

        sb.append("\nTotal: ").append(getMemoryCount()).append(" memories\n");
        sb.append("Expired: ").append(getExpiredMemories().size()).append("\n");
        return sb.toString();
    }

    public String exportToJson() {
        try {
            List<Memory> all = getRecentMemories(1000);
            JSONArray array = new JSONArray();
            for (Memory m : all) {
                array.put(new JSONObject(m.toJson()));
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public synchronized int importFromJson(String json) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            JSONArray array = new JSONArray(json);
            int imported = 0;
            for (int i = 0; i < array.length(); i++) {
                JSONObject itemObj = array.optJSONObject(i);
                String rawMem = itemObj != null ? itemObj.toString() : array.optString(i, "");
                Memory m = Memory.fromJson(rawMem);
                if (m != null) {
                    saveMemory(m);
                    imported++;
                }
            }
            db.setTransactionSuccessful();
            Logger.add("[MemoryDatabase] Imported " + imported + " memories");
            return imported;
        } catch (Exception e) {
            Logger.add("[MemoryDatabase] Import error: " + e.getMessage());
            return 0;
        } finally {
            db.endTransaction();
        }
    }

    public String exportAllMemories() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            JSONArray array = new JSONArray();
            try (Cursor cursor = db.query(TABLE_MEMORIES, null, null, null, null, null, COL_TIMESTAMP + " DESC")) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        Memory m = cursorToMemory(cursor);
                        array.put(new JSONObject(m.toJson()));
                    }
                }
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public int importMemories(String json) {
        return importFromJson(json);
    }

    private synchronized void incrementAccess(String id) {
        SQLiteDatabase db = getWritableDatabase();
        db.execSQL("UPDATE " + TABLE_MEMORIES + " SET " + COL_ACCESS_COUNT + " = " + COL_ACCESS_COUNT + " + 1, " + COL_LAST_ACCESS + " = ? WHERE " + COL_ID + " = ?",
            new Object[]{System.currentTimeMillis(), id});
    }

    private Memory cursorToMemory(Cursor cursor) {
        Memory.Type memType = Memory.Type.EPISODIC;
        try {
            String typeStr = cursor.getString(cursor.getColumnIndexOrThrow(COL_TYPE));
            if (typeStr != null) {
                memType = Memory.Type.valueOf(typeStr);
            }
        } catch (Exception e) {
            memType = Memory.Type.EPISODIC;
        }
        Memory memory = new Memory(
            cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
            memType,
            cursor.getString(cursor.getColumnIndexOrThrow(COL_CONTENT))
        );
        memory.tags = parseTags(cursor.getString(cursor.getColumnIndexOrThrow(COL_TAGS)));
        memory.timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP));
        memory.ttl = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TTL));
        memory.accessCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ACCESS_COUNT));
        long la = cursor.getLong(cursor.getColumnIndexOrThrow(COL_LAST_ACCESS));
        memory.lastAccessed = la;
        memory.lastAccess = la;
        memory.importance = cursor.getDouble(cursor.getColumnIndexOrThrow(COL_IMPORTANCE));
        return memory;
    }

    private String[] parseTags(String tagsStr) {
        try {
            if (tagsStr == null || tagsStr.isEmpty()) return new String[0];
            JSONArray arr = new JSONArray(tagsStr);
            String[] out = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) out[i] = arr.optString(i, "");
            return out;
        } catch (Exception e) {
            return new String[0];
        }
    }
}
