package com.ilmi.termon.tile;

import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.NetworkManager;

public class CoolingTile extends TileService {

    private void refreshTile(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(active ? "Cooling: ON" : "Cooling");
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_cooling));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(active ? "Hemat Aktif" : "Nonaktif");
        }
        tile.updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        refreshTile(ProfileState.getMode(this) == ProfileState.MODE_COOL);
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refreshTile(ProfileState.getMode(this) == ProfileState.MODE_COOL);
    }

    @Override
    public void onClick() {
        final boolean enable = ProfileState.getMode(this) != ProfileState.MODE_COOL;
        ProfileState.setMode(this, enable ? ProfileState.MODE_COOL : ProfileState.MODE_BALANCED);
        if (enable) {
            ProfileState.setGamingBoostEnabled(this, false);
            ProfileState.setTcpBbrEnabled(this, false);
        }
        refreshTile(enable);
        Toast.makeText(getApplicationContext(), enable ? "Cooling Mode: AKTIF (Hemat)" : "Cooling Mode: Seimbang", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                if (enable) {
                    GovernorEngine.cool();
                    GPUManager.cool();
                    NetworkManager.idle();
                } else {
                    GovernorEngine.balanced();
                    GPUManager.balanced();
                }
            } catch (Throwable ignored) {}
            ProfileState.syncAllSurfacesExcept(getApplicationContext(), CoolingTile.class);
        }).start();
    }
}
