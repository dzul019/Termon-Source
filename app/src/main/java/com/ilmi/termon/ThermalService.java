package com.ilmi.termon;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.core.GameDetector;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.IdleDetector;
import com.ilmi.termon.core.NetworkManager;
import com.ilmi.termon.core.ThermalMap;

public class ThermalService extends Service {
    private static final String CHANNEL_ID = "thermal_service";
    private static final int NOTIF_ID = 1001;

    private HandlerThread workerThread;
    private volatile Handler workerHandler;
    private volatile boolean destroyed = false;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            try {
                int temp = ThermalMap.cpuTemp();
                boolean gaming = GameDetector.isGaming(ThermalService.this);
                boolean idle = IdleDetector.isIdle(ThermalService.this);
                Logger.add("Temp " + temp + "C");
                if (gaming) {
                    if (temp < 40) {
                        GovernorEngine.gaming();
                        GPUManager.gaming();
                        NetworkManager.gaming();
                    } else if (temp > 48) {
                        GovernorEngine.cool();
                        GPUManager.cool();
                    } else if (temp > 45) {
                        GovernorEngine.balanced();
                        GPUManager.balanced();
                    }
                } else {
                    if (idle) {
                        GovernorEngine.cool();
                        GPUManager.cool();
                        NetworkManager.idle();
                    } else {
                        GovernorEngine.balanced();
                    }
                }
            } catch (Throwable ignored) {}
            Handler h = workerHandler;
            if (!destroyed && h != null) {
                h.postDelayed(this, 5000L);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        workerThread = new HandlerThread("termon-thermal");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.post(() -> {
            try { ThermalMap.warmUp(); } catch (Throwable ignored) {}
        });
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
            CHANNEL_ID, "Thermal Service", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Monitors and manages device temperature");
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Termon Active")
            .setContentText("Monitoring temperature...")
            .setSmallIcon(R.drawable.ic_nav_thermal)
            .setOngoing(true)
            .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotification());
        Handler h = workerHandler;
        if (h != null) {
            h.removeCallbacks(loop);
            h.post(() -> {
                if (destroyed) return;
                try { RootShell.init(); } catch (Throwable ignored) {}
                Handler cur = workerHandler;
                if (!destroyed && cur != null) {
                    cur.removeCallbacks(loop);
                    cur.post(loop);
                }
            });
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        Handler h = workerHandler;
        workerHandler = null;
        if (h != null) h.removeCallbacksAndMessages(null);
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
        }
        super.onDestroy();
    }
}
