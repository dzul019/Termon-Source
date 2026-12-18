package com.ilmi.termon.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.Logger;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.BotController;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.CoreController;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.core.ThermalPredictor;
import com.ilmi.termon.utils.Lang;

public class ThermalDaemonService extends Service {
    private static final String CHANNEL_ID = "thermal_daemon";
    private static final int NOTIF_ID = 9001;
    private android.os.HandlerThread bgThread;
    private volatile Handler handler;
    private volatile boolean running = false;
    private String lastAppliedState = "";
    private boolean powerReceiverRegistered = false;

    private final BroadcastReceiver powerConnectedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())) return;
            final Context app = getApplicationContext();
            Runnable task = () -> {
                try {
                    if (ChargingManager.isKnownUnsupported()) {
                        if (ProfileState.isBypassEnabled(app)) {
                            ProfileState.setBypassEnabled(app, false);
                        }
                        if (ChargingManager.isChargeLimitEnabled(app)) {
                            ChargingManager.setChargeLimitEnabled(app, false);
                        }
                        ProfileState.syncAllSurfaces(app);
                        return;
                    }
                    if (ProfileState.isBypassEnabled(app)) {
                        boolean ok = ChargingManager.bypass(true);
                        if (!ok) {
                            ProfileState.setBypassEnabled(app, false);
                            ProfileState.syncAllSurfaces(app);
                        }
                    } else if (ChargingManager.isChargeLimitEnabled(app)) {
                        Intent batIntent = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                        if (batIntent != null) {
                            int level = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                            int scale = batIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                            if (level >= 0 && scale > 0) {
                                int pct = (level * 100) / scale;
                                ChargingManager.enforceChargeLimit(app, pct, true);
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            };
            Handler h = handler;
            if (h != null) {
                h.post(task);
            } else {
                Thread t = new Thread(task, "termon-power-reapply");
                t.setDaemon(true);
                t.start();
            }
        }
    };

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int temp = ThermalMap.cpuTemp();
            boolean risingFast = temp > 0 && ThermalPredictor.overheating(temp);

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
                } else if (temp > 38 && temp < 58
                        && ("cool".equals(lastAppliedState) || "emergency".equals(lastAppliedState))) {
                    BotController.executeGovernor("schedutil");
                    BotController.executeGpu("balanced");
                    lastAppliedState = "balanced";
                } else if (temp > 0 && temp <= 38) {
                    if (!"performance".equals(lastAppliedState)) {
                        BotController.executeGovernor("performance");
                        BotController.executeGpu("gaming");
                        CoreController.gaming();
                        lastAppliedState = "performance";
                    }
                }

                if (risingFast
                        && temp > 0 && temp < 68
                        && !"emergency".equals(lastAppliedState)
                        && !"cool".equals(lastAppliedState)) {
                    GovernorEngine.balanced();
                    lastAppliedState = "balanced";
                }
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
            Handler h = handler;
            if (running && h != null) h.postDelayed(this, nextMs);
        }
    };

    private boolean startForegroundSafe() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
            return true;
        } catch (Throwable t) {
            Logger.add("[BotDaemon] startForeground failed: " + t.getClass().getSimpleName());
            stopSelf();
            return false;
        }
    }

    private void ensurePowerReceiverRegistered() {
        if (!powerReceiverRegistered) {
            try {
                IntentFilter pf = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(powerConnectedReceiver, pf, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    registerReceiver(powerConnectedReceiver, pf);
                }
                powerReceiverRegistered = true;
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        if (!startForegroundSafe()) return;
        bgThread = new android.os.HandlerThread("termon-thermal-daemon");
        bgThread.start();
        handler = new Handler(bgThread.getLooper());
        running = true;
        ensurePowerReceiverRegistered();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        try {
            createChannel();
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification());
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!startForegroundSafe()) return START_NOT_STICKY;
        if (handler == null) {
            bgThread = new android.os.HandlerThread("termon-thermal-daemon");
            bgThread.start();
            handler = new Handler(bgThread.getLooper());
        }
        ensurePowerReceiverRegistered();
        running = true;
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
        running = false;
        if (powerReceiverRegistered) {
            try { unregisterReceiver(powerConnectedReceiver); } catch (Throwable ignored) {}
            powerReceiverRegistered = false;
        }
        Handler h = handler;
        handler = null;
        if (h != null) h.removeCallbacksAndMessages(null);
        if (bgThread != null) {
            try { bgThread.quitSafely(); } catch (Throwable ignored) {}
            bgThread = null;
        }
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Termon Daemon",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription(Lang.t(this, "Termon background thermal monitor service", "Layanan pemantau suhu latar Termon"));
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Termon")
            .setContentText(Lang.t(this, "Thermal monitor active", "Pemantau suhu aktif"))
            .setSmallIcon(R.drawable.ic_thermald)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build();
    }
}
