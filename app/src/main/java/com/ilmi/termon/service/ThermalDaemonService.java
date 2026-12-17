package com.ilmi.termon.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.Logger;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.BotController;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.CoreController;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.core.ThermalPredictor;

public class ThermalDaemonService extends Service {
    private static final String CHANNEL_ID = "thermal_daemon";
    private static final int NOTIF_ID = 9001;
    private android.os.HandlerThread bgThread;
    private Handler handler;
    private String lastAppliedState = "";

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            int temp = ThermalMap.cpuTemp();

            if (BotController.isThermalBotEnabled()) {
                if (temp >= 75) {
                    if (!"emergency".equals(lastAppliedState)) {
                        NativeBridge.emergencyThrottle();
                        BotController.executeGovernor("powersave");
                        BotController.executeGpu("cool");
                        CoreController.idle();
                        lastAppliedState = "emergency";
                    }
                } else if (temp >= 68) {
                    if (!"cool".equals(lastAppliedState)) {
                        BotController.executeGovernor("powersave");
                        BotController.executeGpu("cool");
                        CoreController.idle();
                        lastAppliedState = "cool";
                    }
                } else if (temp >= 58) {
                    if (!"balanced".equals(lastAppliedState)) {
                        BotController.executeGovernor("schedutil");
                        BotController.executeGpu("balanced");
                        lastAppliedState = "balanced";
                    }
                } else if (temp > 0 && temp <= 38) {
                    if (!"performance".equals(lastAppliedState)) {
                        BotController.executeGovernor("performance");
                        BotController.executeGpu("gaming");
                        CoreController.gaming();
                        lastAppliedState = "performance";
                    }
                }
            }

            if (temp > 0 && temp < 68
                    && !"emergency".equals(lastAppliedState)
                    && !"cool".equals(lastAppliedState)
                    && ThermalPredictor.overheating(temp)) {
                GovernorEngine.balanced();
            }

            Intent batIntent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batIntent != null) {
                int level = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) {
                    ChargingManager.enforceChargeLimit(ThermalDaemonService.this, (level * 100) / scale);
                }
            }

            Logger.add("[BotDaemon] Temp: " + temp + "C | State: " + lastAppliedState);
            long nextMs = com.ilmi.termon.monitor.FloatingMonitorService.isServiceAlive() ? 30000L : 12000L;
            if (handler != null) handler.postDelayed(this, nextMs);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        bgThread = new android.os.HandlerThread("termon-thermal-daemon");
        bgThread.start();
        handler = new Handler(bgThread.getLooper());
        createChannel();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, buildNotification());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        BotController.startBypassBot(true);
        BotController.startThermalBot(true);
        handler.removeCallbacks(loop);
        handler.post(loop);
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (handler != null) handler.removeCallbacks(loop);
        if (bgThread != null) {
            try { bgThread.quitSafely(); } catch (Throwable ignored) {}
            bgThread = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Termon Daemon",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Layanan pemantau suhu latar Termon");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Termon")
            .setContentText("Pemantau suhu aktif")
            .setSmallIcon(R.drawable.ic_thermald)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build();
    }
}
