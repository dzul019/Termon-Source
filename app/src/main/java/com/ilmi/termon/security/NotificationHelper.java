package com.ilmi.termon.security;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.DashboardActivity;

public class NotificationHelper {
    private static final String CHANNEL_SECURITY = "security_alerts";
    private static final int NOTIFICATION_ID = 1001;

    public static void createChannel(Context context) {
        if (context == null) return;
        NotificationChannel channel = new NotificationChannel(
            CHANNEL_SECURITY,
            "Security Alerts",
            NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("Malware and port security alerts");
        channel.enableVibration(true);
        channel.setVibrationPattern(new long[]{0, 500, 200, 500});

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    public static void showSecurityAlert(Context context, String message) {
        if (context == null) return;
        String safeMessage = message != null ? message : "";
        createChannel(context);

        Intent intent = new Intent(context, DashboardActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_SECURITY)
            .setSmallIcon(R.drawable.ic_security)
            .setContentTitle("Termon Security Alert!")
            .setContentText(safeMessage)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(safeMessage))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_ALARM);

        if (safeMessage.contains("MALWARE")) {
            builder.setColor(0xFFFF0000);
        } else {
            builder.setColor(0xFFFFA500);
        }

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, builder.build());
        }
    }

    public static void showInfo(Context context, String title, String message) {
        if (context == null) return;
        String safeTitle = title != null ? title : "";
        String safeMessage = message != null ? message : "";
        createChannel(context);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_SECURITY)
            .setSmallIcon(R.drawable.ic_info)
            .setContentTitle(safeTitle)
            .setContentText(safeMessage)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true);

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID + 1, builder.build());
        }
    }
}
