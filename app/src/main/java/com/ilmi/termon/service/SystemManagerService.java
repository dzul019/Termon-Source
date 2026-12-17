package com.ilmi.termon.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.Logger;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.core.ThermalMap;

public class SystemManagerService extends Service {
    private static final String CHANNEL_ID = "sysman";
    private static final int NOTIF_ID = 9004;
    private static final long CYCLE_MS = 15000;

    private android.os.HandlerThread bgThread;
    private Handler handler;
    private volatile boolean running = false;
    private volatile boolean receiverRegistered = false;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;

            int cpuTemp = NativeBridge.readCPUTemp();
            if (cpuTemp == 0) cpuTemp = ThermalMap.cpuTemp();
            int gpuTemp = NativeBridge.readGPUTemp();
            int batTemp = NativeBridge.readBatteryTemp();

            boolean hudAlive = com.ilmi.termon.monitor.FloatingMonitorService.isServiceAlive();
            if (cpuTemp > 75 || gpuTemp > 80 || batTemp > 45) {
                NativeBridge.emergencyThrottle();
                Logger.add("[SYSMAN] Emergency throttle: CPU=" + cpuTemp
                    + " GPU=" + gpuTemp + " BAT=" + batTemp);
            } else if (!hudAlive && (cpuTemp > 55 || gpuTemp > 60)) {
                NativeBridge.runAutoThermal();
            }

            if (handler != null) handler.postDelayed(this, hudAlive ? 45000L : CYCLE_MS);
        }
    };

    private boolean startForegroundSafe() {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
            return true;
        } catch (Throwable t) {
            Logger.add("[SYSMAN] FGS start failed: " + t.getClass().getSimpleName());
            stopSelf();
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        if (!startForegroundSafe()) return;
        bgThread = new android.os.HandlerThread("termon-sysman");
        bgThread.start();
        handler = new Handler(bgThread.getLooper());

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenReceiver, filter);
        }
        receiverRegistered = true;

        final String pkg = getPackageName();
        handler.post(() -> {
            try {
                if (NativeBridge.startSystemManager()) {
                    NativeBridge.startAllServices();
                    NativeBridge.whitelistApp(pkg);
                    Logger.add("[SYSMAN] Native system manager started");
                } else {
                    Logger.add("[SYSMAN] Fallback to Java-only mode");
                }
            } catch (Throwable e) {
                Logger.add("[SYSMAN] Native init error: " + e.getMessage());
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!startForegroundSafe()) return START_NOT_STICKY;
        if (!running && handler != null) {
            running = true;
            handler.post(loop);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) handler.removeCallbacks(loop);
        if (bgThread != null) {
            try { bgThread.quitSafely(); } catch (Throwable ignored) {}
            bgThread = null;
        }
        try { NativeBridge.stopAllServices(); } catch (Throwable ignored) {}
        if (receiverRegistered) {
            receiverRegistered = false;
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
        }
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (handler == null) return;
            if (Intent.ACTION_SCREEN_ON.equals(action)) {
                handler.post(() -> {
                    NativeBridge.thawAllProcesses();
                    NativeBridge.focusForegroundApp();
                    Logger.add("[SYSMAN] Screen ON: foreground focus");
                });
            } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                handler.post(() -> {
                    NativeBridge.freezeBackground();
                    NativeBridge.optimizeRAM();
                    Logger.add("[SYSMAN] Screen OFF: freeze + RAM opt");
                });
            }
        }
    };

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "System Manager", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Termon system optimization service");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("System Manager")
            .setContentText("Menjaga suhu dan performa perangkat")
            .setSmallIcon(R.drawable.ic_info)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build();
    }
}
