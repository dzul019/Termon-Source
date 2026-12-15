package com.ilmi.termon;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.DashboardActivity;
import com.ilmi.termon.ui.OnboardingActivity;
import com.ilmi.termon.ui.widget.AnimatedTermonLogoView;

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends AppCompatActivity {
    private AnimatedTermonLogoView logo;
    private TextView wordmark, subtitle, credit;
    private View divider;
    private final Handler splashHandler = new Handler(Looper.getMainLooper());
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }

        setContentView(R.layout.activity_splash);

        logo = findViewById(R.id.splash_logo);
        wordmark = findViewById(R.id.splash_wordmark);
        divider = findViewById(R.id.splash_divider);
        subtitle = findViewById(R.id.splash_subtitle);
        credit = findViewById(R.id.splash_credit);

        if (!AnimationHelper.animationsEnabled()) {
            if (wordmark != null) { wordmark.setAlpha(1f); wordmark.setTranslationY(0f); }
            if (divider != null) { divider.setAlpha(1f); divider.setScaleX(1f); }
            if (subtitle != null) { subtitle.setAlpha(1f); subtitle.setTranslationY(0f); }
            if (credit != null) { credit.setAlpha(0.75f); }
            splashHandler.postDelayed(this::navigateNext, 550L);
            return;
        }

        if (logo != null) {
            logo.prepareIntro();
            logo.post(() -> splashHandler.postDelayed(this::startAnimations, 40L));
        }
        else splashHandler.postDelayed(this::navigateNext, 400L);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        splashHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void startAnimations() {
        if (destroyed) return;
        logo.startLogoAnimation(1480L);
        splashHandler.postDelayed(this::navigateNext, 1950L);
    }

    private void navigateNext() {
        if (destroyed) return;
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
