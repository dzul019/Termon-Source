package com.ilmi.termon.tile;

import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.NodeCapability;
import com.ilmi.termon.core.RootHandler;

public class BypassTile extends TileService {

    private void refreshTile(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(active ? "Bypass: ON" : "Bypass");
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_bypass));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(active ? "Aktif" : "Nonaktif");
        }
        tile.updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        refreshTile(RootHandler.isRooted() && ProfileState.isBypassEnabled(this));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refreshTile(RootHandler.isRooted() && ProfileState.isBypassEnabled(this));
    }

    @Override
    public void onClick() {
        final Context app = getApplicationContext();
        if (!RootHandler.isRooted()) {
            ProfileState.setBypassEnabled(app, false);
            refreshTile(false);
            Toast.makeText(app, "Bypass Charging memerlukan akses Root", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean prev = ProfileState.isBypassEnabled(app);
        final boolean next = !prev;
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean applied = false;
            try {
                NodeCapability.loadBypassNode();
                String node = NodeCapability.bypassNode;
                if (node == null || !node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$")) {
                    node = "/sys/class/power_supply/battery/bypass_charging";
                }
                String probe = RootHandler.executeCommand("test -w '" + node + "' && echo OK");
                if (probe != null && probe.contains("OK")) {
                    ChargingManager.bypass(next);
                    applied = true;
                }
            } catch (Throwable ignored) {
                applied = false;
            }
            if (!applied) {
                ProfileState.setBypassEnabled(app, false);
                main.post(() -> {
                    refreshTile(false);
                    Toast.makeText(app, "Node bypass charging tidak didukung perangkat ini", Toast.LENGTH_SHORT).show();
                });
            } else {
                ProfileState.setBypassEnabled(app, next);
                main.post(() -> {
                    refreshTile(next);
                    Toast.makeText(app, next ? "Bypass Charging: Aktif" : "Bypass Charging: Nonaktif", Toast.LENGTH_SHORT).show();
                });
            }
            ProfileState.syncAllSurfacesExcept(app, BypassTile.class);
        }).start();
    }
}
