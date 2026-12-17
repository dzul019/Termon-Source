package com.ilmi.termon.tile;

import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.AgentBrain;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;

public class SmartModeTile extends TileService {

    private boolean hasKernelOrShellPrivilege() {
        return RootHandler.isRooted() || ShizukuBridge.isReady();
    }

    private void applyVisual(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(active ? "Smart: ON" : "Smart: OFF");
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_smart));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (!active) {
                tile.setSubtitle("Manual");
            } else if (hasKernelOrShellPrivilege()) {
                tile.setSubtitle("Adaptif Aktif");
            } else {
                tile.setSubtitle("Adaptif (Dasar)");
            }
        }
        tile.updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        applyVisual(ProfileState.isSmartModeEnabled(this));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        applyVisual(ProfileState.isSmartModeEnabled(this));
    }

    @Override
    public void onClick() {
        final boolean enable = !ProfileState.isSmartModeEnabled(this);
        final boolean rooted = RootHandler.isRooted();
        final boolean privileged = rooted || ShizukuBridge.isReady();
        ProfileState.setSmartModeEnabled(this, enable);
        applyVisual(enable);
        String msg;
        if (enable) {
            msg = privileged ? "Smart Mode: Adaptif Aktif" : "Smart Mode: Adaptif (Dasar, tanpa kontrol kernel)";
        } else {
            msg = "Smart Mode: Manual";
        }
        Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                AgentBrain.setEnabled(enable);
                if (rooted && enable && ProfileState.getMode(getApplicationContext()) == ProfileState.MODE_BALANCED) {
                    GovernorEngine.balanced();
                    GPUManager.balanced();
                }
            } catch (Throwable ignored) {}
            ProfileState.syncAllSurfacesExcept(getApplicationContext(), SmartModeTile.class);
        }).start();
    }
}
