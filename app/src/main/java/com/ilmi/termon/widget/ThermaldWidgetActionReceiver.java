package com.ilmi.termon.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.NetworkManager;

public class ThermaldWidgetActionReceiver extends BroadcastReceiver {
    public static final String ACTION_BYPASS = "com.ilmi.termon.WIDGET_BYPASS";
    public static final String ACTION_COOLING = "com.ilmi.termon.WIDGET_COOLING";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        final Context app = context.getApplicationContext();
        String act = intent.getAction();
        if (ACTION_BYPASS.equals(act)) {
            final boolean next = !ProfileState.isBypassEnabled(app);
            ProfileState.setBypassEnabled(app, next);
            ThermaldWidget.requestUpdate(app);
            new Thread(() -> {
                try { ChargingManager.bypass(next); } catch (Throwable ignored) {}
                ProfileState.syncAllSurfaces(app);
            }).start();
        } else if (ACTION_COOLING.equals(act)) {
            final boolean enableCool = ProfileState.getMode(app) != ProfileState.MODE_COOL;
            ProfileState.setMode(app, enableCool ? ProfileState.MODE_COOL : ProfileState.MODE_BALANCED);
            if (enableCool) {
                ProfileState.setGamingBoostEnabled(app, false);
                ProfileState.setTcpBbrEnabled(app, false);
            }
            ThermaldWidget.requestUpdate(app);
            new Thread(() -> {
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
                ProfileState.syncAllSurfaces(app);
            }).start();
        }
    }
}
