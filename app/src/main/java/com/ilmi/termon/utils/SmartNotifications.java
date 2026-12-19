package com.ilmi.termon.utils;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.DashboardActivity;

public class SmartNotifications {
    private static final String CHANNEL_TEMP = "temp_alerts";
    private static final String CHANNEL_AI = "ai_suggestions";
    private static final String CHANNEL_SECURITY = "security_alerts";

    private static int lastNotificationTemp = 0;
    private static long lastNotificationTime = 0;
    private static final long COOLDOWN = 15 * 60 * 1000;

    public static void init(Context context) {
        if (context == null) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;

        NotificationChannel tempChannel = new NotificationChannel(
            CHANNEL_TEMP, "Temperature Alerts", NotificationManager.IMPORTANCE_HIGH
        );
        tempChannel.setDescription("High temperature warnings");
        tempChannel.enableVibration(true);
        tempChannel.setVibrationPattern(new long[]{0, 500, 200, 500});
        nm.createNotificationChannel(tempChannel);

        NotificationChannel aiChannel = new NotificationChannel(
            CHANNEL_AI, "AI Suggestions", NotificationManager.IMPORTANCE_DEFAULT
        );
        aiChannel.setDescription("Smart cooling suggestions");
        nm.createNotificationChannel(aiChannel);

        NotificationChannel securityChannel = new NotificationChannel(
            CHANNEL_SECURITY, "Security Alerts", NotificationManager.IMPORTANCE_HIGH
        );
        securityChannel.setDescription("Malware and port security alerts");
        securityChannel.enableVibration(true);
        nm.createNotificationChannel(securityChannel);
    }

    public static synchronized void checkTemperature(Context context, int temp) {
        if (context == null) return;
        if (temp < 50) {
            lastNotificationTemp = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (temp >= 70 && lastNotificationTemp < 70) {
            sendTempAlert(context, temp, "CRITICAL", 0xFFFF0000);
            sendAISuggestion(context, temp);
            lastNotificationTemp = temp;
            lastNotificationTime = now;
            return;
        }
        if (now - lastNotificationTime < COOLDOWN) return;

        if (temp >= 55 && temp < 70 && lastNotificationTemp < 55) {
            sendTempAlert(context, temp, "WARNING", 0xFFFFA500);
            lastNotificationTemp = temp;
            lastNotificationTime = now;
        }
    }

    private static void sendTempAlert(Context context, int temp, String level, int color) {
        if (context == null) return;
        Intent intent = new Intent(context, DashboardActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String message = "Temperature: " + temp + "°C (" + level + ")";
        if (temp >= 70) {
            message += "\nEnable bypass charging to reduce heat!";
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_TEMP)
            .setSmallIcon(R.drawable.ic_security)
            .setContentTitle("🔥 " + level + " Temperature Alert!")
            .setContentText(message)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setColor(color);

        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(2001, builder.build());
    }

    private static void sendAISuggestion(Context context, int temp) {
        if (context == null) return;
        String suggestion = getAISuggestion(temp);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_AI)
            .setSmallIcon(R.drawable.ic_nav_ai)
            .setContentTitle("AI Suggestion")
            .setContentText(suggestion)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(suggestion))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true);

        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(2002, builder.build());
    }

    private static String getAISuggestion(int temp) {
        if (temp >= 75) {
            return "Critical temperature detected! Enable bypass charging, close background apps, and consider using cooling mode. AI recommends immediate action to prevent thermal throttling.";
        } else if (temp >= 65) {
            return "Temperature rising. Consider enabling bypass charging and reducing screen brightness. AI suggests closing unused apps to reduce CPU load.";
        } else if (temp >= 55) {
            return "Moderate temperature detected. AI recommends monitoring for the next few minutes. If gaming, consider enabling performance profile.";
        }
        return "Temperature normal. No action needed.";
    }

    public static void sendSecurityAlert(Context context, String title, String message) {
        if (context == null) return;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_SECURITY)
            .setSmallIcon(R.drawable.ic_security)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true);

        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(2003, builder.build());
    }
}
