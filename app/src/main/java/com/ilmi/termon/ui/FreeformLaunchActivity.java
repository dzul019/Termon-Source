package com.ilmi.termon.ui;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.lang.reflect.Method;

public class FreeformLaunchActivity extends Activity {
    public static final String EXTRA_TARGET_PKG = "target_pkg";
    public static final String EXTRA_BOUNDS_LEFT = "b_left";
    public static final String EXTRA_BOUNDS_TOP = "b_top";
    public static final String EXTRA_BOUNDS_RIGHT = "b_right";
    public static final String EXTRA_BOUNDS_BOTTOM = "b_bottom";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getWindow() != null) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            getWindow().setDimAmount(0f);
        }
        Intent in = getIntent();
        String pkg = in != null ? in.getStringExtra(EXTRA_TARGET_PKG) : null;
        if (pkg != null && !pkg.isEmpty()) {
            Rect bounds = null;
            if (in.hasExtra(EXTRA_BOUNDS_RIGHT) && in.getIntExtra(EXTRA_BOUNDS_RIGHT, 0) > 0) {
                bounds = new Rect(
                    in.getIntExtra(EXTRA_BOUNDS_LEFT, 24),
                    in.getIntExtra(EXTRA_BOUNDS_TOP, 80),
                    in.getIntExtra(EXTRA_BOUNDS_RIGHT, 600),
                    in.getIntExtra(EXTRA_BOUNDS_BOTTOM, 900)
                );
                if (bounds != null && (bounds.width() < 120 || bounds.height() < 120 || bounds.left < 0 || bounds.top < 0)) {
                    bounds = null;
                }
            }
            launchTarget(pkg, bounds);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void launchTarget(String pkgName, Rect customBounds) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkgName);
            if (intent == null) return;

            Rect bounds = customBounds;
            if (bounds == null) {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                int sw = dm.widthPixels;
                int sh = dm.heightPixels;
                int winW = sw > sh ? Math.min(Math.round(sw * 0.44f), Math.round(330 * dm.density)) : Math.round(sw * 0.78f);
                int winH = sw > sh ? Math.round(sh * 0.78f) : Math.round(sh * 0.56f);
                int left = Math.max(16, (sw - winW) / 2);
                int top = Math.max(Math.round(48 * dm.density), (sh - winH) / 2);
                bounds = new Rect(left, top, left + winW, top + winH);
            }

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);

            ActivityOptions opts = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                opts.setLaunchBounds(bounds);
            }
            try {
                Method m = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                m.invoke(opts, 5);
            } catch (Throwable ignored) {}

            Bundle bundle = opts.toBundle();
            if (bundle == null) bundle = new Bundle();
            bundle.putInt("android.activity.windowingMode", 5);
            startActivity(intent, bundle);
        } catch (Throwable ignored) {
            try {
                Intent fallback = getPackageManager().getLaunchIntentForPackage(pkgName);
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(fallback);
                }
            } catch (Throwable ignored2) {}
        }
    }
}
