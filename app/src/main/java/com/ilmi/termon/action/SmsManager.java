package com.ilmi.termon.action;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import com.ilmi.termon.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class SmsManager {

    private static SmsManager instance;
    private Context appContext;

    public static SmsManager getInstance() {
        if (instance == null) {
            instance = new SmsManager();
        }
        return instance;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean sendSms(String phoneNumber, String message) {
        try {
            android.telephony.SmsManager smsManager = android.telephony.SmsManager.getDefault();
            ArrayList<String> parts = smsManager.divideMessage(message);
            smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null);
            Logger.add("[SmsManager] SMS sent to " + phoneNumber);
            return true;
        } catch (Exception e) {
            Logger.add("[SmsManager] Send error: " + e.getMessage());
            return false;
        }
    }

    public List<SmsInfo> getRecentSms(int limit) {
        List<SmsInfo> messages = new ArrayList<>();
        Uri uri = Uri.parse("content://sms/inbox");
        String sortOrder = "date DESC";

        Cursor cursor = appContext.getContentResolver().query(uri, null, null, null, sortOrder);
        if (cursor == null) return messages;

        int count = 0;
        while (cursor.moveToNext() && count < limit) {
            messages.add(new SmsInfo(
                cursor.getString(cursor.getColumnIndexOrThrow("address")),
                cursor.getString(cursor.getColumnIndexOrThrow("body")),
                cursor.getLong(cursor.getColumnIndexOrThrow("date")),
                cursor.getInt(cursor.getColumnIndexOrThrow("read")) == 1
            ));
            count++;
        }
        cursor.close();
        return messages;
    }

    public List<SmsInfo> getSmsFromNumber(String phoneNumber, int limit) {
        List<SmsInfo> messages = new ArrayList<>();
        Uri uri = Uri.parse("content://sms/");
        String selection = "address = ?";
        String[] selectionArgs = new String[]{phoneNumber};
        String sortOrder = "date DESC";

        Cursor cursor = appContext.getContentResolver().query(uri, null, selection, selectionArgs, sortOrder);
        if (cursor == null) return messages;

        int count = 0;
        while (cursor.moveToNext() && count < limit) {
            messages.add(new SmsInfo(
                cursor.getString(cursor.getColumnIndexOrThrow("address")),
                cursor.getString(cursor.getColumnIndexOrThrow("body")),
                cursor.getLong(cursor.getColumnIndexOrThrow("date")),
                cursor.getInt(cursor.getColumnIndexOrThrow("read")) == 1
            ));
            count++;
        }
        cursor.close();
        return messages;
    }

    public int getUnreadCount() {
        Uri uri = Uri.parse("content://sms/inbox");
        String selection = "read = 0";
        Cursor cursor = appContext.getContentResolver().query(uri, null, selection, null, null);
        int count = cursor != null ? cursor.getCount() : 0;
        if (cursor != null) cursor.close();
        return count;
    }

    public boolean markAsRead(String threadId) {
        try {
            Uri uri = Uri.parse("content://sms/inbox");
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("read", 1);
            appContext.getContentResolver().update(uri, values, "thread_id = ?", new String[]{threadId});
            return true;
        } catch (Exception e) {
            Logger.add("[SmsManager] Mark read error: " + e.getMessage());
            return false;
        }
    }

    public boolean deleteSms(String threadId) {
        try {
            Uri uri = Uri.parse("content://sms/");
            appContext.getContentResolver().delete(uri, "thread_id = ?", new String[]{threadId});
            Logger.add("[SmsManager] Deleted thread: " + threadId);
            return true;
        } catch (Exception e) {
            Logger.add("[SmsManager] Delete error: " + e.getMessage());
            return false;
        }
    }

    public String toJson() {
        try {
            List<SmsInfo> messages = getRecentSms(20);
            JSONArray array = new JSONArray();
            for (SmsInfo msg : messages) {
                JSONObject obj = new JSONObject();
                obj.put("address", msg.address);
                obj.put("body", msg.body);
                obj.put("date", msg.date);
                obj.put("read", msg.read);
                array.put(obj);
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public static class SmsInfo {
        public String address;
        public String body;
        public long date;
        public boolean read;

        public SmsInfo(String address, String body, long date, boolean read) {
            this.address = address;
            this.body = body;
            this.date = date;
            this.read = read;
        }
    }
}
