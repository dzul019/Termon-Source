package com.ilmi.termon.tile;

import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ChargingManager;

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
        refreshTile(com.ilmi.termon.core.RootHandler.isRooted() && ProfileState.isBypassEnabled(this));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refreshTile(com.ilmi.termon.core.RootHandler.isRooted() && ProfileState.isBypassEnabled(this));
    }

    @Override
    public void onClick() {
        if (!com.ilmi.termon.core.RootHandler.isRooted()) {
            ProfileState.setBypassEnabled(this, false);
            refreshTile(false);
            Toast.makeText(getApplicationContext(), "Bypass Charging memerlukan akses Root", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean next = !ProfileState.isBypassEnabled(this);
        ProfileState.setBypassEnabled(this, next);
        refreshTile(next);
        Toast.makeText(getApplicationContext(), next ? "Bypass Charging: AKTIF" : "Bypass Charging: NONAKTIF", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try { ChargingManager.bypass(next); } catch (Throwable ignored) {}
            ProfileState.syncAllSurfacesExcept(getApplicationContext(), BypassTile.class);
        }).start();
    }
}
