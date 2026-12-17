package com.ilmi.termon.tile;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.monitor.FloatingMonitorService;

public class TileLaunchActivity extends Activity {
    public static final String EXTRA_TARGET_SIDEBAR = "target_sidebar";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean next = getIntent() == null || getIntent().getBooleanExtra(EXTRA_TARGET_SIDEBAR, true);
        SharedPreferences sp = getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE);
        if (next && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            sp.edit().putBoolean("sidebar_enabled", false).apply();
            GamingTile.requestSync(this);
            ProfileState.syncAllSurfaces(this);
            finish();
            overridePendingTransition(0, 0);
            return;
        }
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
                try {
                    startService(svc);
                    started = true;
                } catch (Throwable ignored2) {
                    started = false;
                }
            }
        }
        if (!started && next) {
            sp.edit().putBoolean("sidebar_enabled", false).apply();
        }
        GamingTile.requestSync(this);
        ProfileState.syncAllSurfaces(this);
        finish();
        overridePendingTransition(0, 0);
    }
}
