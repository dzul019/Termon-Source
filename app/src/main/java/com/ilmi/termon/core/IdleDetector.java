package com.ilmi.termon.core;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.PowerManager;

public class IdleDetector {
    public static boolean isIdle(Context context) {
        if (context == null) return false;
        PowerManager pm =
            (PowerManager)
                context.getSystemService(
                    Context.POWER_SERVICE
                );
        KeyguardManager km =
            (KeyguardManager)
                context.getSystemService(
                    Context.KEYGUARD_SERVICE
                );
        boolean screenOff = pm != null && !pm.isInteractive();
        boolean locked = km != null && km.isKeyguardLocked();
        return screenOff || locked;
    }
}
