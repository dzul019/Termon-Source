package com.ilmi.termon.tile;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.monitor.FloatingMonitorService;
import com.ilmi.termon.utils.Lang;

public class GamingTile extends TileService {
    private static final String SIDEBAR_PREFS = "termon_sidebar_prefs";

    public static void requestSync(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            TileService.requestListeningState(ctx.getApplicationContext(), new ComponentName(ctx.getApplicationContext(), GamingTile.class));
        } catch (Throwable ignored) {}
    }

    private boolean isSidebarEnabledNow() {
        boolean running = FloatingMonitorService.sidebarRunning || FloatingMonitorService.sSidebarActive;
        SharedPreferences sp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        if (!running && sp.getBoolean("sidebar_enabled", false)) {
            sp.edit().putBoolean("sidebar_enabled", false).apply();
        }
        return running;
    }

    private void applyTileVisual(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("Termon Game");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(active ? Lang.t(this, "Active", "Aktif") : Lang.t(this, "Off", "Mati"));
        }
        tile.updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        applyTileVisual(isSidebarEnabledNow());
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        applyTileVisual(isSidebarEnabledNow());
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onClick() {
        super.onClick();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, Lang.t(this, "Enable Display over other apps permission in Termon first", "Aktifkan izin Tampil di Atas Aplikasi Lain di Termon terlebih dahulu"), Toast.LENGTH_LONG).show();
            applyTileVisual(false);
            return;
        }
        SharedPreferences sp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        boolean current = isSidebarEnabledNow();
        boolean next = !current;
        sp.edit().putBoolean("sidebar_enabled", next).apply();

        Intent svc = new Intent(this, FloatingMonitorService.class);
        svc.putExtra(FloatingMonitorService.EXTRA_SHOW_SIDEBAR, next);
        svc.putExtra(FloatingMonitorService.EXTRA_SHOW_HUD, ProfileState.isMonitorOverlayEnabled(this));
        boolean started = false;
        if (!next && !FloatingMonitorService.isServiceAlive()) {
            started = true;
        } else {
            try {
                if (FloatingMonitorService.isServiceAlive()) {
                    startService(svc);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                started = true;
            } catch (Throwable ignored) {
                started = false;
            }
        }

        if (!started && next) {
            if (RootHandler.isRooted() || ShizukuBridge.isReady()) {
                final String hudExtra = ProfileState.isMonitorOverlayEnabled(this) ? " --ez show_hud true" : " --ez show_hud false";
                final String cmd = "am start-foreground-service -n " + getPackageName()
                    + "/.monitor.FloatingMonitorService --ez show_sidebar true" + hudExtra + " 2>/dev/null || "
                    + "am startservice -n " + getPackageName() + "/.monitor.FloatingMonitorService --ez show_sidebar true" + hudExtra + " 2>/dev/null; true";
                new Thread(() -> {
                    if (RootHandler.isRooted()) RootHandler.executeCommand(cmd);
                    else ShizukuBridge.exec(cmd);
                }).start();
                started = true;
            }
        }

        if (!started && next) {
            try {
                Intent act = new Intent(this, TileLaunchActivity.class);
                act.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                act.putExtra(TileLaunchActivity.EXTRA_TARGET_SIDEBAR, true);
                if (Build.VERSION.SDK_INT >= 34) {
                    PendingIntent pi = PendingIntent.getActivity(this, 9201, act, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    startActivityAndCollapse(pi);
                } else {
                    startActivityAndCollapse(act);
                }
                started = true;
            } catch (Throwable ignored) {
                started = false;
            }
        }

        if (!started) {
            sp.edit().putBoolean("sidebar_enabled", current).apply();
            applyTileVisual(current);
        } else {
            applyTileVisual(next);
        }
        ProfileState.syncAllSurfacesExcept(this, GamingTile.class);
    }
}
