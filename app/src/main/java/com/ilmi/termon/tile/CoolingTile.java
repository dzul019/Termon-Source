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
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;

public class CoolingTile extends TileService {

    private boolean hasKernelOrShellPrivilege() {
        return RootHandler.isRooted() || ShizukuBridge.isReady();
    }

    private void refreshTile(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(active ? "Cooling: ON" : "Cooling");
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_cooling));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (!active) {
                tile.setSubtitle("Nonaktif");
            } else if (hasKernelOrShellPrivilege()) {
                tile.setSubtitle("Hemat Aktif");
            } else {
                tile.setSubtitle("Hemat (Non-Root)");
            }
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
        final boolean rooted = RootHandler.isRooted();
        final boolean privileged = rooted || ShizukuBridge.isReady();
        ProfileState.setMode(this, enable ? ProfileState.MODE_COOL : ProfileState.MODE_BALANCED);
        if (enable) {
            ProfileState.setGamingBoostEnabled(this, false);
            ProfileState.setTcpBbrEnabled(this, false);
        }
        refreshTile(enable);
        String msg;
        if (enable) {
            msg = privileged ? "Cooling Mode: Aktif (Hemat)" : "Cooling Mode: Hemat (Non-Root, profil lokal saja)";
        } else {
            msg = "Cooling Mode: Seimbang";
        }
        Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            if (rooted) {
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
            }
            ProfileState.syncAllSurfacesExcept(getApplicationContext(), CoolingTile.class);
        }).start();
    }
}
