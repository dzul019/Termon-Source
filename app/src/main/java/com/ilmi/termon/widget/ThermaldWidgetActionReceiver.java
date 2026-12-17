package com.ilmi.termon.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.NetworkManager;
import com.ilmi.termon.core.NodeCapability;
import com.ilmi.termon.core.RootHandler;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ThermaldWidgetActionReceiver extends BroadcastReceiver {
    public static final String ACTION_BYPASS = "com.ilmi.termon.WIDGET_BYPASS";
    public static final String ACTION_COOLING = "com.ilmi.termon.WIDGET_COOLING";
    private static final ExecutorService ACTION_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-widget-act");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        final String act = intent.getAction();
        if (!ACTION_BYPASS.equals(act) && !ACTION_COOLING.equals(act)) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        ACTION_EXEC.execute(() -> {
            try {
                if (ACTION_BYPASS.equals(act)) {
                    if (!RootHandler.isRooted()) return;
                    NodeCapability.loadBypassNode();
                    String node = NodeCapability.bypassNode;
                    if (node == null || !node.matches("^/sys/class/power_supply/[a-zA-Z0-9._/-]+$")) {
                        node = "/sys/class/power_supply/battery/bypass_charging";
                    }
                    String probe = RootHandler.executeCommand("test -w '" + node + "' && echo OK");
                    if (probe == null || !probe.contains("OK")) {
                        ProfileState.setBypassEnabled(app, false);
                        ThermaldWidget.requestUpdate(app);
                        ProfileState.syncAllSurfaces(app);
                        return;
                    }
                    final boolean next = !ProfileState.isBypassEnabled(app);
                    try { ChargingManager.bypass(next); } catch (Throwable ignored) {}
                    ProfileState.setBypassEnabled(app, next);
                    ThermaldWidget.requestUpdate(app);
                    ProfileState.syncAllSurfaces(app);
                } else if (ACTION_COOLING.equals(act)) {
                    final boolean enableCool = ProfileState.getMode(app) != ProfileState.MODE_COOL;
                    ProfileState.setMode(app, enableCool ? ProfileState.MODE_COOL : ProfileState.MODE_BALANCED);
                    if (enableCool) {
                        ProfileState.setGamingBoostEnabled(app, false);
                        ProfileState.setTcpBbrEnabled(app, false);
                    }
                    ThermaldWidget.requestUpdate(app);
                    if (RootHandler.isRooted()) {
                        try {
                            if (enableCool) {
                                GovernorEngine.cool();
                                GPUManager.cool();
                                NetworkManager.idle();
                            } else {
                                GovernorEngine.balanced();
                                GPUManager.balanced();
                            }
                        } catch (Throwable ignored) {}
                    }
                    ProfileState.syncAllSurfaces(app);
                }
            } catch (Throwable ignored) {
            } finally {
                try { pending.finish(); } catch (Throwable ignored) {}
            }
        });
    }
}
