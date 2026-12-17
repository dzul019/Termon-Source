package com.ilmi.termon;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.DashboardActivity;
import com.ilmi.termon.ui.OnboardingActivity;
import com.ilmi.termon.ui.widget.AnimatedTermonLogoView;

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends AppCompatActivity {
    private AnimatedTermonLogoView logo;
    private final Handler splashHandler = new Handler(Looper.getMainLooper());
    private boolean destroyed = false;
    private boolean exiting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        int splashBg = ContextCompat.getColor(this, R.color.splash_bg);
        window.setStatusBarColor(splashBg);
        window.setNavigationBarColor(splashBg);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }

        setContentView(R.layout.activity_splash);

        View root = findViewById(R.id.splash_root);
        logo = findViewById(R.id.splash_logo);

        if (root != null) {
            root.setOnClickListener(v -> exitAndNavigate());
        }

        if (!AnimationHelper.animationsEnabled()) {
            splashHandler.postDelayed(this::navigateNext, 360L);
            return;
        }

        if (logo != null) {
            logo.setIdleOrbitEnabled(true);
            logo.prepareIntro();
            logo.post(() -> splashHandler.postDelayed(this::startAnimations, 32L));
        } else {
            splashHandler.postDelayed(this::navigateNext, 320L);
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        splashHandler.removeCallbacksAndMessages(null);
        if (logo != null) {
            logo.animate().cancel();
        }
        super.onDestroy();
    }

    private void startAnimations() {
        if (destroyed || exiting || logo == null) return;
        logo.startLogoAnimation(1350L);
        splashHandler.postDelayed(this::exitAndNavigate, 1420L);
    }

    private void exitAndNavigate() {
        if (destroyed || exiting) return;
        exiting = true;
        splashHandler.removeCallbacksAndMessages(null);
        if (logo == null || !AnimationHelper.animationsEnabled()) {
            navigateNext();
            return;
        }
        float exitDy = -12f * getResources().getDisplayMetrics().density;
        logo.animate().cancel();
        logo.animate()
            .scaleX(0.94f)
            .scaleY(0.94f)
            .translationY(exitDy)
            .alpha(0f)
            .setDuration(220L)
            .setInterpolator(AnimationHelper.EASE_EXIT)
            .withLayer()
            .withEndAction(this::navigateNext)
            .start();
    }

    private void navigateNext() {
        if (destroyed) return;
        destroyed = true;
        splashHandler.removeCallbacksAndMessages(null);
        boolean onboardingDone = getSharedPreferences("onboarding", MODE_PRIVATE)
            .getBoolean("completed", false);
        Intent intent = onboardingDone
            ? new Intent(SplashActivity.this, DashboardActivity.class)
            : new Intent(SplashActivity.this, OnboardingActivity.class);
        startActivity(intent);
        finish();
        overridePendingTransition(R.anim.fade_scale_in, R.anim.fade_scale_out);
    }
}
