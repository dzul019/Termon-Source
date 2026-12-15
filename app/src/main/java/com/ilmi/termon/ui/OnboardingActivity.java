package com.ilmi.termon.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.button.MaterialButton;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.widget.AnimatedTermonLogoView;
import com.ilmi.termon.utils.HapticFeedback;

public class OnboardingActivity extends AppCompatActivity {
    private ViewPager2 viewPager;
    private MaterialButton btnNext;
    private TextView pageIndicator, btnSkip;
    private View[] dots;
    private int currentPage = 0;

    private final int[] icons = {
        R.drawable.ic_nav_thermal,
        R.drawable.ic_nav_gaming,
        R.drawable.ic_security
    };

    private final String[] titles = {
        "Pantau HP Langsung dari Sensornya",
        "Game Space & Jendela Melayang",
        "Asisten AI & Privasi di Tangan Sendiri"
    };

    private final String[] descriptions = {
        "Cek suhu CPU, baterai, pemakaian RAM, dan kecepatan prosesor secara langsung. Semua angka dibaca apa adanya dari sistem, bukan angka perkiraan.",
        "Atur profil per game, tampilkan HUD FPS di pojok layar, buka aplikasi lain di jendela pop-up, sampai ubah suara saat mabar.",
        "Pakai API key pribadi untuk coding di sandbox atau kontrol layar, plus cek izin aplikasi dan hapus metadata lokasi foto sebelum dikirim."
    };

    private final String[] notes = {
        "Langsung jalan tanpa root. Jika ada sensor yang dikunci pabrikan, tampil apa adanya.",
        "Fitur tambahan berjalan lewat Shizuku. Opsi kernel dan bypass charging baru aktif kalau HP sudah root.",
        "Tanpa akun dan tanpa server pelacak. Kunci API, obrolan, dan pengaturan hanya tersimpan di HP kamu."
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        AnimatedTermonLogoView obLogo = findViewById(R.id.obLogo);
        if (obLogo != null) {
            obLogo.prepareIntro();
            obLogo.post(() -> obLogo.startLogoAnimation(1400L));
        }

        viewPager = findViewById(R.id.viewPager);
        btnNext = findViewById(R.id.btnNext);
        btnSkip = findViewById(R.id.btnSkip);
        pageIndicator = findViewById(R.id.pageIndicator);
        dots = new View[]{
            findViewById(R.id.dot1),
            findViewById(R.id.dot2),
            findViewById(R.id.dot3)
        };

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
            public void onPageSelected(int position) {
                currentPage = position;
                updateUI();
            }
        });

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

        updateUI();
    }

    private void updateUI() {
        boolean last = (currentPage == titles.length - 1);
        btnNext.setText(last ? "Mulai Pakai Termon" : "Lanjut");
        btnSkip.setVisibility(last ? View.INVISIBLE : View.VISIBLE);
        pageIndicator.setText("0" + (currentPage + 1) + " / 0" + titles.length);

        float d = getResources().getDisplayMetrics().density;
        int activeW = Math.round(28 * d);
        int idleW = Math.round(8 * d);
        for (int i = 0; i < dots.length; i++) {
            final View dot = dots[i];
            boolean sel = (i == currentPage);
            int targetW = sel ? activeW : idleW;
            dot.setBackgroundResource(sel ? R.drawable.active_pill_bg : R.drawable.badge_bg);
            ViewGroup.LayoutParams lp = dot.getLayoutParams();
            if (lp.width != targetW && AnimationHelper.animationsEnabled()) {
                android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(lp.width, targetW);
                va.setDuration(180L);
                va.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f));
                va.addUpdateListener(a -> {
                    ViewGroup.LayoutParams p = dot.getLayoutParams();
                    p.width = (int) a.getAnimatedValue();
                    dot.setLayoutParams(p);
                });
                va.start();
            } else {
                lp.width = targetW;
                dot.setLayoutParams(lp);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (dots != null) {
            for (View d : dots) {
                if (d != null) d.animate().cancel();
            }
        }
    }

    private void finishOnboarding() {
        getSharedPreferences("onboarding", MODE_PRIVATE)
            .edit()
            .putBoolean("completed", true)
            .apply();
        startActivity(new Intent(this, DashboardActivity.class));
        finish();
        overridePendingTransition(R.anim.fade_scale_in, R.anim.fade_scale_out);
    }
}
