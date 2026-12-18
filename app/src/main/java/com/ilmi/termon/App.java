package com.ilmi.termon;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.DisplayMetrics;
import com.ilmi.termon.core.CapabilityScanner;
import com.ilmi.termon.security.SecurityManager;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.SmartNotifications;
import com.ilmi.termon.utils.CrashReporter;
import com.ilmi.termon.core.AppProfileManager;

public class App extends Application {
    private static Application instance;

    @Override
    public void onCreate() {
        super.onCreate();
        try { com.ilmi.termon.config.ProfileState.applyTheme(this); } catch (Throwable ignored) {}
        try { instance = this; } catch (Throwable ignored) {}
        try { com.ilmi.termon.ui.widget.AnimatedTermonLogoView.prewarmCache(this); } catch (Throwable ignored) {}
        try { registerAdaptiveUiScaling(); } catch (Throwable ignored) {}
        try { Prefs.init(this); } catch (Throwable e) { android.util.Log.e("App", "Prefs", e); }
        try { SecurityManager.init(this); } catch (Throwable e) { android.util.Log.e("App", "Security", e); }
        try { HapticFeedback.init(this); } catch (Throwable e) { android.util.Log.e("App", "Haptic", e); }
        try { SmartNotifications.init(this); } catch (Throwable e) { android.util.Log.e("App", "SmartNotif", e); }
        try { AppProfileManager.init(this); } catch (Throwable e) { android.util.Log.e("App", "Profile", e); }
        try { com.ilmi.termon.agent.CortexMemory.init(this); } catch (Throwable e) { android.util.Log.w("App", "CortexMemory", e); }
        try { com.ilmi.termon.agent.SmartMemory.init(this); } catch (Throwable e) { android.util.Log.w("App", "SmartMemory", e); }
        try { com.ilmi.termon.ai.HabitMemory.init(this); } catch (Throwable e) { android.util.Log.w("App", "HabitMemory", e); }
        try { CrashReporter.init(this); } catch (Throwable e) { android.util.Log.w("App", "CrashReporter", e); }
        Thread initThread = new Thread(() -> {
            try { com.ilmi.termon.core.RootHandler.init(this); } catch (Throwable e) { android.util.Log.w("App", "RootHandler", e); }
            try { com.ilmi.termon.config.ProfileState.syncAllSurfaces(this); } catch (Throwable ignored) {}
            try { CapabilityScanner.scan(); } catch (Throwable e) { android.util.Log.e("App", "CapScan", e); }
            try { com.ilmi.termon.core.TermonModuleManager.reconcileOnAppLaunch(this); } catch (Throwable e) { android.util.Log.w("App", "ModuleReconcile", e); }
        }, "termon-app-init");
        initThread.setDaemon(true);
        initThread.start();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            try { com.ilmi.termon.ui.widget.AnimatedTermonLogoView.clearCache(); } catch (Throwable ignored) {}
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            try { com.ilmi.termon.service.TermonAccessibilityService.clearScreenshotCache(); } catch (Throwable ignored) {}
        }
    }

    private void registerAdaptiveUiScaling() {
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                applyAdaptiveDensity(activity);
            }
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
            @Override public void onActivityDestroyed(Activity activity) {}
        });
    }

    public static void applyAdaptiveDensity(Activity activity) {
        if (activity == null) return;
        try {
            DisplayMetrics sysDm = Resources.getSystem().getDisplayMetrics();
            if (sysDm == null || sysDm.widthPixels <= 0 || sysDm.heightPixels <= 0) return;
            int shortSide = Math.min(sysDm.widthPixels, sysDm.heightPixels);
            float baseDensity = sysDm.density;
            float fontScale = sysDm.scaledDensity / Math.max(0.5f, baseDensity);
            float targetDensity = shortSide / 360f;
            float minD = baseDensity * 0.85f;
            float maxD = baseDensity * 1.15f;
            targetDensity = Math.max(minD, Math.min(maxD, targetDensity));
            int targetDpi = Math.round(targetDensity * 160f);
            float targetScaled = targetDensity * Math.max(0.85f, Math.min(1.15f, fontScale));

            DisplayMetrics actDm = activity.getResources().getDisplayMetrics();
            actDm.density = targetDensity;
            actDm.scaledDensity = targetScaled;
            actDm.densityDpi = targetDpi;
        } catch (Throwable ignored) {}
    }

    public static Context getAppContext() {
        if (instance == null) return null;
        return instance.getApplicationContext();
    }
}
