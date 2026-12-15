package com.ilmi.termon.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.ui.DashboardActivity;

public class ThermaldWidget extends AppWidgetProvider {

    public static void requestUpdate(Context context) {
        if (context == null) return;
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        ComponentName cn = new ComponentName(context, ThermaldWidget.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids != null && ids.length > 0) {
            for (int id : ids) {
                updateWidget(context, mgr, id);
            }
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int widgetId : appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId);
        }
    }

    private static void updateWidget(Context context, AppWidgetManager appWidgetManager, int widgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_thermald);

        int temp = ThermalMap.cpuTemp();
        int lim = ProfileState.getThermalAlertLimit(context);
        views.setTextViewText(R.id.widget_temp, temp + "°C");

        String status;
        int statusColor;
        if (temp < lim) {
            status = "Stabil";
            statusColor = 0xFFE2E8F0;
        } else if (temp < lim + 15) {
            status = "Hangat";
            statusColor = 0xFFF97316;
        } else {
            status = "Panas!";
            statusColor = 0xFFEF4444;
        }
        views.setTextViewText(R.id.widget_status, status);
        views.setTextColor(R.id.widget_status, statusColor);

        int mode = ProfileState.getMode(context);
        views.setTextViewText(R.id.widget_gpu, "Mode: " + ProfileState.getModeLabel(mode));
        views.setTextViewText(R.id.widget_bypass, ProfileState.isBypassEnabled(context) ? "Bypass ON" : "Bypass");
        views.setTextViewText(R.id.widget_cooling, mode == ProfileState.MODE_COOL ? "Cooling ON" : "Cooling");

        Intent launchIntent = new Intent(context, DashboardActivity.class);
        PendingIntent launchPi = PendingIntent.getActivity(
            context, 0, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        views.setOnClickPendingIntent(R.id.widget_temp, launchPi);

        Intent bypassIntent = new Intent(context, ThermaldWidgetActionReceiver.class);
        bypassIntent.setAction(ThermaldWidgetActionReceiver.ACTION_BYPASS);
        PendingIntent bypassPi = PendingIntent.getBroadcast(
            context, 1, bypassIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        views.setOnClickPendingIntent(R.id.widget_bypass, bypassPi);

        Intent coolingIntent = new Intent(context, ThermaldWidgetActionReceiver.class);
        coolingIntent.setAction(ThermaldWidgetActionReceiver.ACTION_COOLING);
        PendingIntent coolingPi = PendingIntent.getBroadcast(
            context, 2, coolingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        views.setOnClickPendingIntent(R.id.widget_cooling, coolingPi);

        appWidgetManager.updateAppWidget(widgetId, views);
    }
}
