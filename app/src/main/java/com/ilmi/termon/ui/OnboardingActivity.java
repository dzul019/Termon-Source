package com.ilmi.termon.ui;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.button.MaterialButton;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.widget.AnimatedTermonLogoView;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;

public class OnboardingActivity extends AppCompatActivity {
    private ViewPager2 viewPager;
    private MaterialButton btnNext;
    private TextView pageIndicator, btnSkip;
    private PillIndicatorView pillIndicator;
    private int currentPage = 0;
    private boolean finishing = false;

    private final int[] icons = {
        R.drawable.ic_nav_thermal,
        R.drawable.ic_nav_gaming,
        R.drawable.ic_security
    };

    private String[] titles;
    private String[] descriptions;
    private String[] notes;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        titles = new String[] {
            Lang.t(this, "Monitor Your Phone Straight from Its Sensors", "Pantau HP Langsung dari Sensornya"),
            Lang.t(this, "Game Space & Floating Windows", "Game Space & Jendela Melayang"),
            Lang.t(this, "AI Agent & Privacy in Your Own Hands", "AI Agent & Privasi di Tangan Sendiri")
        };
        descriptions = new String[] {
            Lang.t(this,
                "Check CPU temperature, battery, RAM usage, and processor speed live. Every number is read directly from the system, not estimated.",
                "Cek suhu CPU, baterai, pemakaian RAM, dan kecepatan prosesor secara langsung. Semua angka dibaca apa adanya dari sistem, bukan angka perkiraan."),
            Lang.t(this,
                "Configure per-game profiles, display an FPS HUD on screen, open other apps in pop-up windows, and add mic voice effects while screen recording.",
                "Atur profil per game, tampilkan HUD FPS di pojok layar, buka aplikasi lain di jendela pop-up, sampai efek suara mic saat rekam layar."),
            Lang.t(this,
                "Use your own API Key for coding in a Sandbox or screen control, plus inspect app permissions and strip photo location metadata before sharing.",
                "Pakai API Key pribadi untuk coding di Sandbox atau kontrol layar, plus cek izin aplikasi dan hapus metadata lokasi foto sebelum dikirim.")
        };
        notes = new String[] {
            Lang.t(this,
                "Works out of the box without Root. If a sensor is locked by the manufacturer, it is shown as-is.",
                "Langsung jalan tanpa Root. Jika ada sensor yang dikunci pabrikan, tampil apa adanya."),
            Lang.t(this,
                "Extra features run via Shizuku. Kernel options and Bypass Charging activate when your device is rooted.",
                "Fitur tambahan berjalan lewat Shizuku. Opsi kernel dan Bypass Charging baru aktif kalau HP sudah Root."),
            Lang.t(this,
                "No account and no tracking servers. Your API Key, chats, and settings stay only on your device.",
                "Tanpa akun dan tanpa server pelacak. API Key, obrolan, dan pengaturan hanya tersimpan di HP kamu.")
        };

        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        boolean isLight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(isLight);
            controller.setAppearanceLightNavigationBars(isLight);
        }

        setContentView(R.layout.activity_onboarding);

        View root = findViewById(R.id.onboardingRoot);
        if (root != null) {
            float d = getResources().getDisplayMetrics().density;
            final int baseH = Math.round(20f * d);
            final int baseTop = Math.round(16f * d);
            final int baseBottom = Math.round(26f * d);
            ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(baseH + bars.left, baseTop + bars.top, baseH + bars.right, baseBottom + bars.bottom);
                return insets;
            });
            ViewCompat.requestApplyInsets(root);
        }

        AnimatedTermonLogoView obLogo = findViewById(R.id.obLogo);
        if (obLogo != null) {
            obLogo.setIdleOrbitEnabled(false);
            if (AnimationHelper.animationsEnabled()) {
                obLogo.setAlpha(0f);
                obLogo.animate()
                    .alpha(1f)
                    .setDuration(280L)
                    .setInterpolator(AnimationHelper.EASE_OUT)
                    .start();
            }
        }

        viewPager = findViewById(R.id.viewPager);
        btnNext = findViewById(R.id.btnNext);
        btnSkip = findViewById(R.id.btnSkip);
        pageIndicator = findViewById(R.id.pageIndicator);

        FrameLayout dotsContainer = findViewById(R.id.dotsContainer);
        if (dotsContainer != null) {
            pillIndicator = new PillIndicatorView(this, titles.length);
            dotsContainer.removeAllViews();
            dotsContainer.addView(pillIndicator, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ));
        }

        AnimationHelper.attachPressScale(btnNext);
        AnimationHelper.attachPressScale(btnSkip);

        viewPager.setAdapter(new OnboardingAdapter(this, icons, titles, descriptions, notes));
        viewPager.setPageTransformer((page, position) -> {
            float abs = Math.abs(position);
            page.setAlpha(Math.max(0.45f, 1f - abs * 0.55f));
            float scale = Math.max(0.94f, 1f - abs * 0.06f);
            page.setScaleX(scale);
            page.setScaleY(scale);
        });
        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                if (pillIndicator != null) {
                    pillIndicator.setPagePosition(position + positionOffset);
                }
            }

            @Override
            public void onPageSelected(int position) {
                currentPage = position;
                updateUI(true);
            }
        });

        btnSkip.setText(Lang.t(this, "Skip", "Lewati"));
        btnSkip.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            finishOnboarding();
        });

        btnNext.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (currentPage < titles.length - 1) {
                viewPager.setCurrentItem(currentPage + 1, true);
            } else {
                finishOnboarding();
            }
        });

        updateUI(false);
    }

    private void updateUI(boolean animate) {
        boolean last = (currentPage == titles.length - 1);
        btnNext.setText(last ? Lang.t(this, "Start Using Termon", "Mulai Pakai Termon") : Lang.t(this, "Next", "Lanjut"));
        btnSkip.setEnabled(!last);
        btnSkip.setClickable(!last);
        float targetSkipAlpha = last ? 0f : 1f;
        if (animate && AnimationHelper.animationsEnabled()) {
            btnSkip.animate().cancel();
            btnSkip.animate()
                .alpha(targetSkipAlpha)
                .setDuration(180L)
                .setInterpolator(AnimationHelper.EASE_OUT)
                .start();
        } else {
            btnSkip.setAlpha(targetSkipAlpha);
        }
        pageIndicator.setText("0" + (currentPage + 1) + " / 0" + titles.length);
        if (!animate && pillIndicator != null) {
            pillIndicator.setPagePosition(currentPage);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (btnSkip != null) {
            btnSkip.animate().cancel();
        }
    }

    private void finishOnboarding() {
        if (finishing) return;
        finishing = true;
        getSharedPreferences("onboarding", MODE_PRIVATE)
            .edit()
            .putBoolean("completed", true)
            .apply();
        startActivity(new Intent(this, DashboardActivity.class));
        finish();
        overridePendingTransition(R.anim.fade_scale_in, R.anim.fade_scale_out);
    }

    private static final class PillIndicatorView extends View {
        private final int count;
        private final float activeW;
        private final float idleW;
        private final float pillH;
        private final float gap;
        private final float radius;
        private final int activeColor;
        private final int idleColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float pagePosition = 0f;

        PillIndicatorView(Context context, int count) {
            super(context);
            this.count = Math.max(1, count);
            float d = context.getResources().getDisplayMetrics().density;
            this.activeW = 28f * d;
            this.idleW = 8f * d;
            this.pillH = 8f * d;
            this.gap = 6f * d;
            this.radius = 4f * d;
            this.activeColor = ContextCompat.getColor(context, R.color.accent);
            this.idleColor = ContextCompat.getColor(context, R.color.stroke);
            paint.setStyle(Paint.Style.FILL);
        }

        void setPagePosition(float pos) {
            float clamped = Math.max(0f, Math.min(count - 1, pos));
            if (Math.abs(clamped - pagePosition) < 0.0005f) return;
            pagePosition = clamped;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int totalW = Math.round(activeW + (count - 1) * (idleW + gap));
            int totalH = Math.round(pillH);
            setMeasuredDimension(
                resolveSize(totalW, widthMeasureSpec),
                resolveSize(totalH, heightMeasureSpec)
            );
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float top = (getHeight() - pillH) * 0.5f;
            float x = 0f;
            for (int i = 0; i < count; i++) {
                float dist = Math.abs(pagePosition - i);
                float weight = Math.max(0f, 1f - dist);
                float w = idleW + (activeW - idleW) * weight;
                paint.setColor(blendColor(idleColor, activeColor, weight));
                rect.set(x, top, x + w, top + pillH);
                canvas.drawRoundRect(rect, radius, radius, paint);
                x += w + gap;
            }
        }

        private static int blendColor(int from, int to, float ratio) {
            float inv = 1f - ratio;
            int a = Math.round(Color.alpha(from) * inv + Color.alpha(to) * ratio);
            int r = Math.round(Color.red(from) * inv + Color.red(to) * ratio);
            int g = Math.round(Color.green(from) * inv + Color.green(to) * ratio);
            int b = Math.round(Color.blue(from) * inv + Color.blue(to) * ratio);
            return Color.argb(a, r, g, b);
        }
    }
}
