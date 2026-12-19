package com.ilmi.termon;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.CapabilityScanner;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class BootReceiver extends BroadcastReceiver {
    private static final ExecutorService BOOT_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-boot-rx");
        t.setDaemon(true);
        return t;
    });
    private static final ScheduledExecutorService BOOT_TIMEOUT_EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "termon-boot-timeout");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Runnable finishOnce = () -> {
            if (finished.compareAndSet(false, true)) {
                try { pending.finish(); } catch (Throwable ignored) {}
            }
        };
        final ScheduledFuture<?> timeoutGuard = BOOT_TIMEOUT_EXEC.schedule(finishOnce, 14L, TimeUnit.SECONDS);
        BOOT_EXEC.execute(() -> {
            try {
                Prefs.init(app);
                try { RootHandler.init(app); } catch (Throwable ignored) {}
                CapabilityScanner.scan();
                android.content.SharedPreferences sbSp = app.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE);
                boolean wantSb = sbSp.getBoolean("sidebar_enabled", false);
                ProfileState.syncBootResetIfNeeded(app);
                if (RootHandler.isRooted()) {
                    try {
                        ChargingManager.bypass(false);
                    } catch (Throwable ignored) {}
                }
                if (RootHandler.isRooted() || ShizukuBridge.isReady()) {
                    try {
                        ShizukuBridge.runPendingBootRestoreIfReady(app);
                    } catch (Throwable ignored) {}
                }
                com.ilmi.termon.utils.BootAnimationManager.ensureAutoInstalled(app);
                if (wantSb) {
                    boolean canOverlay = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M
                        || android.provider.Settings.canDrawOverlays(app);
                    if (canOverlay) {
                        try {
                            Intent svc = new Intent(app, com.ilmi.termon.monitor.FloatingMonitorService.class);
                            svc.putExtra(com.ilmi.termon.monitor.FloatingMonitorService.EXTRA_SHOW_SIDEBAR, true);
                            boolean wantHud = ProfileState.isMonitorOverlayEnabled(app)
                                && (RootHandler.isRooted() || ShizukuBridge.isReady());
                            svc.putExtra(com.ilmi.termon.monitor.FloatingMonitorService.EXTRA_SHOW_HUD, wantHud);
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                app.startForegroundService(svc);
                            } else {
                                app.startService(svc);
                            }
                            sbSp.edit().putBoolean("sidebar_enabled", true).apply();
                        } catch (Throwable t) {
                            Logger.add("[Boot] Deferred sidebar FGS start: " + t.getClass().getSimpleName());
                        }
                    }
                }
                ProfileState.syncAllSurfaces(app);
            } catch (Throwable ignored) {
            } finally {
                try { timeoutGuard.cancel(false); } catch (Throwable ignored) {}
                finishOnce.run();
            }
        });
    }
}
