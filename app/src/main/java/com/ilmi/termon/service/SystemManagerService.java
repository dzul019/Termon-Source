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
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.utils.Lang;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class SystemManagerService extends Service {
    private static final String CHANNEL_ID = "sysman";
    private static final int NOTIF_ID = 9004;
    private static final long CYCLE_MS = 15000;
    private static final String FREEZER_WD_PID = "/data/adb/termon_freezer_wd.pid";
    private static final String FREEZER_WD_MARKER = "termon_freezer_wd";
    private static final String FROZEN_PIDS_FILE = "/data/adb/termon_frozen_pids";
    private static final ExecutorService LIFECYCLE_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-sysman-lifecycle");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicLong LIFECYCLE_GEN = new AtomicLong(0L);

    private android.os.HandlerThread bgThread;
    private volatile Handler handler;
    private volatile boolean running = false;
    private volatile boolean receiverRegistered = false;

    private static String buildSafeKillFreezerWatchdogCmd() {
        return "if [ -f '" + FREEZER_WD_PID + "' ]; then "
            + "p=$(cat '" + FREEZER_WD_PID + "' 2>/dev/null); "
            + "case \"$p\" in \"\"|*[!0-9]*) ;; *) "
            + "if [ -r \"/proc/$p/cmdline\" ] && grep -qa '" + FREEZER_WD_MARKER + "' \"/proc/$p/cmdline\" 2>/dev/null; then kill \"$p\" 2>/dev/null; fi ;; esac; "
            + "rm -f '" + FREEZER_WD_PID + "'; fi; ";
    }

    private static String buildRootThawCmd() {
        return "for d in /sys/fs/cgroup/freezer/* /dev/cgroup/frozen/*; do "
            + "[ -f \"$d/cgroup.freeze\" ] && echo 0 > \"$d/cgroup.freeze\" 2>/dev/null; "
            + "[ -f \"$d/freezer.state\" ] && echo THAWED > \"$d/freezer.state\" 2>/dev/null; "
            + "done; "
            + "if [ -f '" + FROZEN_PIDS_FILE + "' ]; then "
            + "while read p; do case \"$p\" in \"\"|*[!0-9]*) ;; *) kill -CONT \"$p\" 2>/dev/null ;; esac; done < '" + FROZEN_PIDS_FILE + "'; "
            + "rm -f '" + FROZEN_PIDS_FILE + "'; fi; "
            + "if [ -f /data/local/tmp/termon_frozen_pids ]; then "
            + "while read p; do case \"$p\" in \"\"|*[!0-9]*) ;; *) kill -CONT \"$p\" 2>/dev/null ;; esac; done < /data/local/tmp/termon_frozen_pids; "
            + "rm -f /data/local/tmp/termon_frozen_pids; fi";
    }

    private static void runRootThawRecovery() {
        if (!RootHandler.isRooted()) return;
        RootHandler.executeCommand(buildSafeKillFreezerWatchdogCmd() + buildRootThawCmd());
    }

    private static void startFreezerWatchdog() {
        if (!RootHandler.isRooted()) return;
        int myPid = android.os.Process.myPid();
        String killWd = buildSafeKillFreezerWatchdogCmd();
        String wdScript = "'echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null || echo $$ > /acct/tasks 2>/dev/null; "
            + "(umask 077; echo $$ > \"$2\"); "
            + "while [ -d \"/proc/$1\" ]; do sleep 10; done; "
            + "for d in /sys/fs/cgroup/freezer/* /dev/cgroup/frozen/*; do "
            + "[ -f \"$d/cgroup.freeze\" ] && echo 0 > \"$d/cgroup.freeze\" 2>/dev/null; "
            + "[ -f \"$d/freezer.state\" ] && echo THAWED > \"$d/freezer.state\" 2>/dev/null; "
            + "done; "
            + "if [ -f \"$3\" ]; then "
            + "while read p; do case \"$p\" in \"\"|*[!0-9]*) ;; *) kill -CONT \"$p\" 2>/dev/null ;; esac; done < \"$3\"; "
            + "rm -f \"$3\"; fi; "
            + "if [ -f /data/local/tmp/termon_frozen_pids ]; then "
            + "while read p; do case \"$p\" in \"\"|*[!0-9]*) ;; *) kill -CONT \"$p\" 2>/dev/null ;; esac; done < /data/local/tmp/termon_frozen_pids; "
            + "rm -f /data/local/tmp/termon_frozen_pids; fi; "
            + "rm -f \"$2\"' ";
        String wdArgs = FREEZER_WD_MARKER + " " + myPid + " '" + FREEZER_WD_PID + "' '" + FROZEN_PIDS_FILE + "'";
        RootHandler.executeCommand(
            killWd
            + "if command -v setsid >/dev/null 2>&1; then "
            + "setsid sh -c " + wdScript + wdArgs + " </dev/null >/dev/null 2>&1 & "
            + "else "
            + "sh -c " + wdScript + wdArgs + " </dev/null >/dev/null 2>&1 & "
            + "fi; "
            + "(umask 077; [ -s '" + FREEZER_WD_PID + "' ] || echo $! > '" + FREEZER_WD_PID + "')"
        );
    }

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
                NativeBridge.runAutoThermal();
                if (RootHandler.isRooted()) {
                    GovernorEngine.cool();
                    GPUManager.cool();
                }
                Logger.add("[SYSMAN] Emergency throttle: CPU=" + cpuTemp
                    + " GPU=" + gpuTemp + " BAT=" + batTemp);
            } else if (!hudAlive && (cpuTemp > 55 || gpuTemp > 60)) {
                NativeBridge.runAutoThermal();
            }

            Handler h = handler;
            if (running && h != null) h.postDelayed(this, hudAlive ? 45000L : CYCLE_MS);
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

    private boolean ensureRuntimeInitialized() {
        try {
            if (handler == null) {
                if (bgThread == null || !bgThread.isAlive()) {
                    bgThread = new android.os.HandlerThread("termon-sysman");
                    bgThread.start();
                }
                handler = new Handler(bgThread.getLooper());
            }
            if (!receiverRegistered) {
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    registerReceiver(screenReceiver, filter);
                }
                receiverRegistered = true;
            }
            return handler != null;
        } catch (Throwable t) {
            Logger.add("[SYSMAN] Runtime init failed: " + t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        if (!startForegroundSafe()) return;
        if (!ensureRuntimeInitialized()) {
            stopSelf();
            return;
        }

        final String pkg = getPackageName();
        final long gen = LIFECYCLE_GEN.incrementAndGet();
        LIFECYCLE_EXEC.execute(() -> {
            if (LIFECYCLE_GEN.get() != gen) return;
            try {
                runRootThawRecovery();
                if (LIFECYCLE_GEN.get() != gen) return;
                if (NativeBridge.startSystemManager()) {
                    if (LIFECYCLE_GEN.get() != gen) {
                        try { NativeBridge.stopAllServices(); } catch (Throwable ignored) {}
                        return;
                    }
                    startFreezerWatchdog();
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
        if (handler == null || !receiverRegistered) {
            if (!ensureRuntimeInitialized()) {
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        if (!running && handler != null) {
            running = true;
            handler.post(loop);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        Handler h = handler;
        handler = null;
        if (h != null) h.removeCallbacksAndMessages(null);
        if (bgThread != null) {
            try { bgThread.quitSafely(); } catch (Throwable ignored) {}
            bgThread = null;
        }
        final long destroyGen = LIFECYCLE_GEN.incrementAndGet();
        LIFECYCLE_EXEC.execute(() -> {
            if (LIFECYCLE_GEN.get() != destroyGen) return;
            try { NativeBridge.stopAllServices(); } catch (Throwable ignored) {}
            try { runRootThawRecovery(); } catch (Throwable ignored) {}
        });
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
            if (intent == null || !running) return;
            String action = intent.getAction();
            Handler h = handler;
            if (h == null) return;
            if (Intent.ACTION_SCREEN_ON.equals(action)) {
                h.post(() -> {
                    NativeBridge.thawAllProcesses();
                    runRootThawRecovery();
                    startFreezerWatchdog();
                    NativeBridge.focusForegroundApp();
                    Logger.add("[SYSMAN] Screen ON: foreground focus");
                });
            } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                h.post(() -> {
                    startFreezerWatchdog();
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
            .setContentText(Lang.t(this, "Keeping device temperature and performance optimal", "Menjaga suhu dan performa perangkat"))
            .setSmallIcon(R.drawable.ic_info)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build();
    }
}
