package com.ilmi.termon;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.CapabilityScanner;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.SystemInstaller;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                Prefs.init(app);
                try { com.ilmi.termon.core.RootHandler.init(app); } catch (Throwable ignored) {}
                CapabilityScanner.scan();
                ProfileState.syncBootResetIfNeeded(app);
                com.ilmi.termon.utils.BootAnimationManager.ensureAutoInstalled(app);
                if (SystemInstaller.isDaemonInstalled()) {
                    SystemInstaller.startDaemon();
                }
                android.content.SharedPreferences sbSp = app.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE);
                boolean wantSb = sbSp.getBoolean("sidebar_enabled", false);
                if (wantSb) {
                    boolean canOverlay = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M
                        || android.provider.Settings.canDrawOverlays(app);
                    if (canOverlay) {
                        try {
                            Intent svc = new Intent(app, com.ilmi.termon.monitor.FloatingMonitorService.class);
                            svc.putExtra(com.ilmi.termon.monitor.FloatingMonitorService.EXTRA_SHOW_SIDEBAR, true);
                            boolean wantHud = ProfileState.isMonitorOverlayEnabled(app)
                                && (com.ilmi.termon.core.RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady());
                            if (!wantHud) ProfileState.setMonitorOverlayEnabled(app, false);
                            svc.putExtra(com.ilmi.termon.monitor.FloatingMonitorService.EXTRA_SHOW_HUD, wantHud);
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                app.startForegroundService(svc);
                            } else {
                                app.startService(svc);
                            }
                        } catch (Throwable t) {
                            sbSp.edit().putBoolean("sidebar_enabled", false).apply();
                            ProfileState.setMonitorOverlayEnabled(app, false);
                        }
                    } else {
                        sbSp.edit().putBoolean("sidebar_enabled", false).apply();
                        ProfileState.setMonitorOverlayEnabled(app, false);
                    }
                }
                ProfileState.syncAllSurfaces(app);
            } catch (Throwable ignored) {
            } finally {
                pending.finish();
            }
        }).start();
    }
}
