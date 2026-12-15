package com.ilmi.termon.tile;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.monitor.FloatingMonitorService;

public class TileLaunchActivity extends Activity {
    public static final String EXTRA_TARGET_SIDEBAR = "target_sidebar";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean next = getIntent() == null || getIntent().getBooleanExtra(EXTRA_TARGET_SIDEBAR, true);
        getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).edit().putBoolean("sidebar_enabled", next).apply();
        FloatingMonitorService.sidebarRunning = next;
        FloatingMonitorService.sSidebarActive = next;
        Intent svc = new Intent(this, FloatingMonitorService.class);
        svc.putExtra(FloatingMonitorService.EXTRA_SHOW_SIDEBAR, next);
        svc.putExtra(FloatingMonitorService.EXTRA_SHOW_HUD, ProfileState.isMonitorOverlayEnabled(this));
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable ignored) {}
        GamingTile.requestSync(this);
        ProfileState.syncAllSurfaces(this);
        finish();
        overridePendingTransition(0, 0);
    }
}
