package com.ilmi.termon.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.ilmi.termon.utils.Lang;

public class TermonReminderReceiver extends BroadcastReceiver {
    public static final String EXTRA_TITLE = "termon_rem_title";
    public static final String EXTRA_BODY = "termon_rem_body";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String title = intent.getStringExtra(EXTRA_TITLE);
        String body = intent.getStringExtra(EXTRA_BODY);
        if (title == null || title.trim().isEmpty()) title = Lang.t(context, "Termon AI Reminder", "Pengingat Termon AI");
        if (body == null || body.trim().isEmpty()) body = title;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String chId = "termon_ai_reminder";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(chId, Lang.t(context, "Termon AI Reminder", "Pengingat Termon AI"), NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, chId)
                : new Notification.Builder(context);
            nb.setSmallIcon(com.ilmi.termon.R.drawable.ic_notif_termon)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true);
            nm.notify((int) (System.currentTimeMillis() & 0x7fffffff), nb.build());
        } catch (Throwable ignored) {}
    }
}
