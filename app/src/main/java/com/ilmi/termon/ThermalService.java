package com.ilmi.termon;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.GameDetector;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.IdleDetector;
import com.ilmi.termon.core.NetworkManager;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.core.ThermalHistoryStore;
import com.ilmi.termon.core.ThermalMap;

public class ThermalService extends Service {
    private static final String CHANNEL_ID = "thermal_service";
    private static final int NOTIF_ID = 1001;
    private static final IntentFilter BATTERY_FILTER = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);

    private HandlerThread workerThread;
    private volatile Handler workerHandler;
    private volatile boolean destroyed = false;

    private float readBatteryTempC() {
        try {
            Intent bi = registerReceiver(null, BATTERY_FILTER);
            if (bi != null) {
                int tenthC = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (tenthC > 0) {
                    return tenthC / 10f;
                }
            }
        } catch (Throwable ignored) {}
        try {
            int fallback = ThermalMap.batteryTemp(this);
            if (fallback > 0) return (float) fallback;
        } catch (Throwable ignored) {}
        return 0f;
    }

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            try {
                int temp = ThermalMap.cpuTemp();
                if (temp <= 0) {
                    try { temp = NativeBridge.readCPUTemp(); } catch (Throwable ignored) {}
                }
                if (temp <= 0 && ShizukuBridge.isReady()) {
                    try { temp = AntiFpsDropEngine.readCpuTempViaShizuku(); } catch (Throwable ignored) {}
                }
                int gpuTemp = ThermalMap.gpuTemp();
                if (gpuTemp <= 0) {
                    try { gpuTemp = NativeBridge.readGPUTemp(); } catch (Throwable ignored) {}
                }
                if (gpuTemp <= 0 && ShizukuBridge.isReady()) {
                    try { gpuTemp = AntiFpsDropEngine.readGpuTempViaShizuku(); } catch (Throwable ignored) {}
                }
                float batTemp = readBatteryTempC();
                if (temp > 0 || gpuTemp > 0 || batTemp > 0f) {
                    ThermalHistoryStore.record(
                        ThermalService.this,
                        temp > 0 ? (float) temp : 0f,
                        gpuTemp > 0 ? (float) gpuTemp : 0f,
                        batTemp
                    );
                }
                boolean gaming = GameDetector.isGaming(ThermalService.this);
                boolean idle = IdleDetector.isIdle(ThermalService.this);
                if (temp <= 0) {
                    Logger.add("Temp unavailable");
                } else {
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
                }
            } catch (Throwable ignored) {}
            Handler h = workerHandler;
            if (!destroyed && h != null) {
                h.postDelayed(this, 5000L);
            }
        }
    };

    private boolean startForegroundSafe() {
        try {
            Notification notif = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
            return true;
        } catch (Throwable t) {
            Logger.add("[ThermalService] FGS start failed: " + t.getClass().getSimpleName());
            stopSelf();
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        if (!startForegroundSafe()) return;
        workerThread = new HandlerThread("termon-thermal");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.post(() -> {
            try { ThermalMap.warmUp(); } catch (Throwable ignored) {}
        });
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Thermal Service", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Monitors and manages device temperature");
            nm.createNotificationChannel(channel);
        }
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
        if (!startForegroundSafe()) return START_NOT_STICKY;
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
