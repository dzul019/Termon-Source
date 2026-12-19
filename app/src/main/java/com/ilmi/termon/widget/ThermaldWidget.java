package com.ilmi.termon.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.widget.RemoteViews;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.ui.DashboardActivity;
import com.ilmi.termon.utils.Lang;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ThermaldWidget extends AppWidgetProvider {
    private static final ExecutorService WIDGET_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-widget-upd");
        t.setDaemon(true);
        return t;
    });

    public static void requestUpdate(Context context) {
        if (context == null) return;
        final Context app = context.getApplicationContext();
        Runnable task = () -> {
            try {
                AppWidgetManager mgr = AppWidgetManager.getInstance(app);
                ComponentName cn = new ComponentName(app, ThermaldWidget.class);
                int[] ids = mgr.getAppWidgetIds(cn);
                if (ids != null && ids.length > 0) {
                    int temp = ThermalMap.cpuTemp();
                    for (int id : ids) {
                        updateWidget(app, mgr, id, temp);
                    }
                }
            } catch (Throwable ignored) {}
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            WIDGET_EXEC.execute(task);
        } else {
            task.run();
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null || appWidgetIds.length == 0) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        WIDGET_EXEC.execute(() -> {
            try {
                int temp = ThermalMap.cpuTemp();
                for (int widgetId : idsCopy) {
                    updateWidget(app, appWidgetManager, widgetId, temp);
                }
            } catch (Throwable ignored) {
            } finally {
                try { pending.finish(); } catch (Throwable ignored) {}
            }
        });
    }

    private static void updateWidget(Context context, AppWidgetManager appWidgetManager, int widgetId, int temp) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_thermald);

        int lim = ProfileState.getThermalAlertLimit(context);
        views.setTextViewText(R.id.widget_temp, temp > 0 ? (temp + "°C") : "--°C");

        String status;
        int statusColor;
        if (temp <= 0) {
            status = Lang.t(context, "Sensor locked", "Sensor terkunci");
            statusColor = 0xFFA1A1AA;
        } else if (temp < lim) {
            status = Lang.t(context, "Stable", "Stabil");
            statusColor = 0xFF4CC38A;
        } else if (temp < lim + 15) {
            status = Lang.t(context, "Warm", "Hangat");
            statusColor = 0xFFF59E0B;
        } else {
            status = Lang.t(context, "Hot", "Panas");
            statusColor = 0xFFE5484D;
        }
        views.setTextViewText(R.id.widget_status, status);
        views.setTextColor(R.id.widget_status, statusColor);

        boolean smart = ProfileState.isSmartModeEnabled(context);
        int mode = ProfileState.getMode(context);
        boolean coolingActive = !smart && mode == ProfileState.MODE_COOL;
        String modeLabel;
        if (smart) {
            modeLabel = "Mode: Smart";
        } else if (coolingActive && !RootHandler.isRooted()) {
            modeLabel = Lang.t(context, "Mode: Cooling (Basic)", "Mode: Cooling (Dasar)");
        } else {
            modeLabel = "Mode: " + ProfileState.getModeLabel(mode);
        }
        views.setTextViewText(R.id.widget_gpu, modeLabel);
        views.setTextViewText(R.id.widget_bypass, ProfileState.isBypassEnabled(context) ? "Bypass ON" : "Bypass");
        views.setTextViewText(R.id.widget_cooling, coolingActive ? "Cooling ON" : "Cooling");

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
