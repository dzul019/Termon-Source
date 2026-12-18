package com.ilmi.termon.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Task;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class TaskDatabase extends SQLiteOpenHelper {

    private static volatile TaskDatabase instance;
    private static final String DB_NAME = "tasks.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_TASKS = "tasks";
    private static final String COL_ID = "id";
    private static final String COL_TITLE = "title";
    private static final String COL_DESCRIPTION = "description";
    private static final String COL_STATUS = "status";
    private static final String COL_PRIORITY = "priority";
    private static final String COL_TYPE = "type";
    private static final String COL_PLAN = "plan";
    private static final String COL_RESULT = "result";
    private static final String COL_ERROR = "error";
    private static final String COL_CREATED = "created";
    private static final String COL_STARTED = "started";
    private static final String COL_COMPLETED = "completed";
    private static final String COL_RETRY_COUNT = "retry_count";
    private static final String COL_MAX_RETRIES = "max_retries";
    private static final String COL_TAGS = "tags";

    public static synchronized TaskDatabase getInstance(Context context) {
        if (instance == null) {
            instance = new TaskDatabase(context.getApplicationContext());
        }
        return instance;
    }

    private TaskDatabase(Context context) {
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
        String createTable = "CREATE TABLE " + TABLE_TASKS + " (" +
            COL_ID + " TEXT PRIMARY KEY, " +
            COL_TITLE + " TEXT NOT NULL, " +
            COL_DESCRIPTION + " TEXT, " +
            COL_STATUS + " TEXT NOT NULL, " +
            COL_PRIORITY + " TEXT NOT NULL, " +
            COL_TYPE + " TEXT NOT NULL, " +
            COL_PLAN + " TEXT, " +
            COL_RESULT + " TEXT, " +
            COL_ERROR + " TEXT, " +
            COL_CREATED + " INTEGER NOT NULL, " +
            COL_STARTED + " INTEGER DEFAULT 0, " +
            COL_COMPLETED + " INTEGER DEFAULT 0, " +
            COL_RETRY_COUNT + " INTEGER DEFAULT 0, " +
            COL_MAX_RETRIES + " INTEGER DEFAULT 3, " +
            COL_TAGS + " TEXT" +
        ")";
        db.execSQL(createTable);

        db.execSQL("CREATE INDEX idx_status ON " + TABLE_TASKS + "(" + COL_STATUS + ")");
        db.execSQL("CREATE INDEX idx_priority ON " + TABLE_TASKS + "(" + COL_PRIORITY + ")");
        db.execSQL("CREATE INDEX idx_created ON " + TABLE_TASKS + "(" + COL_CREATED + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_TASKS);
        onCreate(db);
    }

    public synchronized long saveTask(Task task) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ID, task.id);
        values.put(COL_TITLE, task.title);
        values.put(COL_DESCRIPTION, task.description);
        values.put(COL_STATUS, task.status.name());
        values.put(COL_PRIORITY, task.priority.name());
        values.put(COL_TYPE, task.type != null ? task.type.name() : "GENERAL");
        values.put(COL_PLAN, task.plan != null ? task.plan.toString() : "");
        values.put(COL_RESULT, task.result != null ? task.result : "");
        values.put(COL_ERROR, task.error != null ? task.error : "");
        values.put(COL_CREATED, task.created);
        values.put(COL_STARTED, task.started);
        values.put(COL_COMPLETED, task.completed);
        values.put(COL_RETRY_COUNT, Math.max(task.retryCount, task.retries));
        values.put(COL_MAX_RETRIES, task.maxRetries);
        values.put(COL_TAGS, task.tags != null ? task.tags.toString() : "");

        long result = db.insertWithOnConflict(TABLE_TASKS, null, values, SQLiteDatabase.CONFLICT_REPLACE);
        Logger.add("[TaskDatabase] Saved task: " + task.id);
        return result;
    }

    public synchronized Task getTask(String id) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_TASKS, null, COL_ID + "=?", new String[]{id}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursorToTask(cursor);
            }
        }
        return null;
    }

    public List<Task> getPendingTasks() {
        return getTasksByStatus(Task.Status.PENDING);
    }

    public List<Task> getRunningTasks() {
        return getTasksByStatus(Task.Status.RUNNING);
    }

    public List<Task> getCompletedTasks() {
        return getTasksByStatus(Task.Status.COMPLETED);
    }

    public List<Task> getFailedTasks() {
        return getTasksByStatus(Task.Status.FAILED);
    }

    public synchronized List<Task> getTasksByStatus(Task.Status status) {
        List<Task> tasks = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        String orderBy = "CASE " + COL_PRIORITY
            + " WHEN 'CRITICAL' THEN 0"
            + " WHEN 'HIGH' THEN 1"
            + " WHEN 'MEDIUM' THEN 2"
            + " WHEN 'NORMAL' THEN 3"
            + " WHEN 'LOW' THEN 4"
            + " ELSE 5 END ASC, " + COL_CREATED + " ASC";
        try (Cursor cursor = db.query(TABLE_TASKS, null, COL_STATUS + "=?", new String[]{status.name()}, null, null, orderBy)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    tasks.add(cursorToTask(cursor));
                }
            }
        }
        return tasks;
    }

    public synchronized List<Task> getRecentTasks(int limit) {
        List<Task> tasks = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_TASKS, null, null, null, null, null, COL_CREATED + " DESC", String.valueOf(limit))) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    tasks.add(cursorToTask(cursor));
                }
            }
        }
        return tasks;
    }

    public synchronized List<Task> searchTasks(String query) {
        List<Task> tasks = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        try (Cursor cursor = db.query(TABLE_TASKS, null,
            COL_TITLE + " LIKE ? OR " + COL_DESCRIPTION + " LIKE ?",
            new String[]{"%" + query + "%", "%" + query + "%"},
            null, null, COL_CREATED + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    tasks.add(cursorToTask(cursor));
                }
            }
        }
        return tasks;
    }

    public synchronized int updateTaskStatus(String id, Task.Status status) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_STATUS, status.name());

        if (status == Task.Status.RUNNING) {
            values.put(COL_STARTED, System.currentTimeMillis());
        } else if (status == Task.Status.COMPLETED) {
            values.put(COL_COMPLETED, System.currentTimeMillis());
        } else if (status == Task.Status.FAILED) {
            values.put(COL_COMPLETED, System.currentTimeMillis());
        }

        int updated = db.update(TABLE_TASKS, values, COL_ID + "=?", new String[]{id});
        Logger.add("[TaskDatabase] Updated task " + id + " status to " + status.name());
        return updated;
    }

    public synchronized int updateTaskResult(String id, String result) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_RESULT, result);
        int updated = db.update(TABLE_TASKS, values, COL_ID + "=?", new String[]{id});
        return updated;
    }

    public synchronized int updateTaskError(String id, String error) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ERROR, error);
        db.execSQL("UPDATE " + TABLE_TASKS + " SET " + COL_RETRY_COUNT + " = " + COL_RETRY_COUNT + " + 1 WHERE " + COL_ID + " = ?", new Object[]{id});
        int updated = db.update(TABLE_TASKS, values, COL_ID + "=?", new String[]{id});
        return updated;
    }

    public synchronized int deleteTask(String id) {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_TASKS, COL_ID + "=?", new String[]{id});
        Logger.add("[TaskDatabase] Deleted task: " + id);
        return deleted;
    }

    public synchronized int deleteCompletedTasks() {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_TASKS, COL_STATUS + "=?", new String[]{Task.Status.COMPLETED.name()});
        Logger.add("[TaskDatabase] Deleted " + deleted + " completed tasks");
        return deleted;
    }

    public synchronized int clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        int deleted = db.delete(TABLE_TASKS, null, null);
        Logger.add("[TaskDatabase] Cleared all tasks");
        return deleted;
    }

    public synchronized int getTaskCount() {
        SQLiteDatabase db = getReadableDatabase();
        int count = 0;
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_TASKS, null)) {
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
            "SELECT " + COL_STATUS + ", COUNT(*) as count " +
            "FROM " + TABLE_TASKS + " GROUP BY " + COL_STATUS, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String status = cursor.getString(0);
                    int count = cursor.getInt(1);
                    sb.append(status).append(": ").append(count).append("\n");
                }
            }
        }

        sb.append("\nTotal: ").append(getTaskCount()).append(" tasks\n");
        return sb.toString();
    }

    public String exportToJson() {
        try {
            List<Task> all = getRecentTasks(1000);
            JSONArray array = new JSONArray();
            for (Task t : all) {
                array.put(new JSONObject(t.toJson()));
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
                String rawTask = itemObj != null ? itemObj.toString() : array.optString(i, "");
                Task t = Task.fromJson(rawTask);
                if (t != null) {
                    saveTask(t);
                    imported++;
                }
            }
            db.setTransactionSuccessful();
            Logger.add("[TaskDatabase] Imported " + imported + " tasks");
            return imported;
        } catch (Exception e) {
            Logger.add("[TaskDatabase] Import error: " + e.getMessage());
            return 0;
        } finally {
            db.endTransaction();
        }
    }

    public String exportAllTasks() {
        return exportToJson();
    }

    public int importTasks(String json) {
        return importFromJson(json);
    }

    private Task cursorToTask(Cursor cursor) {
        Task task = new Task(
            cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
            cursor.getString(cursor.getColumnIndexOrThrow(COL_TITLE)),
            cursor.getString(cursor.getColumnIndexOrThrow(COL_DESCRIPTION))
        );
        try {
            String statusStr = cursor.getString(cursor.getColumnIndexOrThrow(COL_STATUS));
            task.status = statusStr != null ? Task.Status.valueOf(statusStr) : Task.Status.PENDING;
        } catch (Exception e) {
            task.status = Task.Status.PENDING;
        }
        try {
            String prioStr = cursor.getString(cursor.getColumnIndexOrThrow(COL_PRIORITY));
            task.priority = prioStr != null ? Task.Priority.valueOf(prioStr) : Task.Priority.NORMAL;
        } catch (Exception e) {
            task.priority = Task.Priority.NORMAL;
        }

        String typeStr = cursor.getString(cursor.getColumnIndexOrThrow(COL_TYPE));
        try {
            task.type = Task.Type.valueOf(typeStr);
        } catch (Exception e) {
            task.type = Task.Type.GENERAL;
        }

        task.plan = cursor.getString(cursor.getColumnIndexOrThrow(COL_PLAN));
        task.result = cursor.getString(cursor.getColumnIndexOrThrow(COL_RESULT));
        task.error = cursor.getString(cursor.getColumnIndexOrThrow(COL_ERROR));
        task.created = cursor.getLong(cursor.getColumnIndexOrThrow(COL_CREATED));
        task.started = cursor.getLong(cursor.getColumnIndexOrThrow(COL_STARTED));
        task.completed = cursor.getLong(cursor.getColumnIndexOrThrow(COL_COMPLETED));
        task.retryCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_RETRY_COUNT));
        task.retries = task.retryCount;
        task.maxRetries = cursor.getInt(cursor.getColumnIndexOrThrow(COL_MAX_RETRIES));
        task.tags = parseTags(cursor.getString(cursor.getColumnIndexOrThrow(COL_TAGS)));
        return task;
    }

    private JSONArray parseTags(String tagsStr) {
        try {
            if (tagsStr == null || tagsStr.isEmpty()) return new JSONArray();
            return new JSONArray(tagsStr);
        } catch (Exception e) {
            return new JSONArray();
        }
    }
}
