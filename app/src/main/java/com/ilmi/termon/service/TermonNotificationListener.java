package com.ilmi.termon.service;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TermonNotificationListener extends NotificationListenerService {
    private static WeakReference<TermonNotificationListener> instanceRef = new WeakReference<>(null);
    private static final int MAX_ITEMS = 20;
    private static final Object LOCK = new Object();
    private static final List<NotifItem> RECENT = new ArrayList<>();

    public static class NotifItem {
        public final String pkg;
        public final String title;
        public final String text;
        public final long timeMs;
        public final Notification.Action replyAction;
        public final RemoteInput remoteInput;

        public NotifItem(String pkg, String title, String text, long timeMs, Notification.Action replyAction, RemoteInput remoteInput) {
            this.pkg = pkg;
            this.title = title;
            this.text = text;
            this.timeMs = timeMs;
            this.replyAction = replyAction;
            this.remoteInput = remoteInput;
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instanceRef = new WeakReference<>(this);
    }

    @Override
    public void onListenerDisconnected() {
        TermonNotificationListener cur = instanceRef.get();
        if (cur == this) instanceRef.clear();
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        String pkg = sbn.getPackageName() != null ? sbn.getPackageName() : "";
        if ("com.ilmi.termon".equals(pkg) || "android".equals(pkg)) return;
        Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        String title = "";
        String text = "";
        if (ex != null) {
            CharSequence tc = ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence tx = ex.getCharSequence(Notification.EXTRA_TEXT);
            if (tc != null) title = tc.toString().trim();
            if (tx != null) text = tx.toString().trim();
        }
        if (title.isEmpty() && text.isEmpty()) return;

        Notification.Action replyAct = null;
        RemoteInput ri = null;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a != null && a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) {
                    replyAct = a;
                    ri = a.getRemoteInputs()[0];
                    break;
                }
            }
        }
        synchronized (LOCK) {
            RECENT.add(0, new NotifItem(pkg, title, text, System.currentTimeMillis(), replyAct, ri));
            while (RECENT.size() > MAX_ITEMS) {
                RECENT.remove(RECENT.size() - 1);
            }
        }
    }

    public static boolean isReady() {
        return instanceRef.get() != null;
    }

    public static void openNotificationSettings(Context ctx) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public static String listNotifications(String filter) {
        String q = filter != null ? filter.trim().toLowerCase(Locale.ROOT) : "";
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        synchronized (LOCK) {
            for (NotifItem item : RECENT) {
                String hay = (item.pkg + " " + item.title + " " + item.text).toLowerCase(Locale.ROOT);
                if (!q.isEmpty() && !hay.contains(q)) continue;
                sb.append("[").append(sdf.format(new Date(item.timeMs))).append("] ")
                    .append(item.title).append(" (").append(item.pkg).append("): ")
                    .append(item.text);
                if (item.replyAction != null) sb.append(" [bisa dibalas]");
                sb.append("\n");
                count++;
                if (count >= 12) break;
            }
        }
        return count == 0 ? "Belum ada notifikasi masuk yang cocok." : sb.toString().trim();
    }

    public static String replyToNotification(Context ctx, String query, String message) {
        if (ctx == null || query == null || message == null || message.trim().isEmpty()) {
            return "Format: notif_reply <nama_pengirim_atau_app> | <pesan>";
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        NotifItem match = null;
        synchronized (LOCK) {
            for (NotifItem item : RECENT) {
                if (item.replyAction == null || item.remoteInput == null) continue;
                String hay = (item.pkg + " " + item.title).toLowerCase(Locale.ROOT);
                if (hay.contains(q)) {
                    match = item;
                    break;
                }
            }
        }
        if (match == null) {
            return "Tidak ditemukan notifikasi dari '" + query + "' yang mendukung balas langsung.";
        }
        try {
            Intent fill = new Intent();
            Bundle bundle = new Bundle();
            bundle.putCharSequence(match.remoteInput.getResultKey(), message.trim());
            RemoteInput.addResultsToIntent(new RemoteInput[]{match.remoteInput}, fill, bundle);
            PendingIntent pi = match.replyAction.actionIntent;
            pi.send(ctx, 0, fill);
            return "Berhasil membalas notifikasi '" + match.title + "' dengan: " + message.trim();
        } catch (Throwable e) {
            return "Gagal membalas notifikasi: " + e.getMessage();
        }
    }
}
