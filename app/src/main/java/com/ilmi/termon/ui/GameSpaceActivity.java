package com.ilmi.termon.ui;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.AdaptiveRefresh;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.DailyPerfEngine;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GameDetector;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.monitor.FloatingMonitorService;
import com.ilmi.termon.monitor.GameSpaceAudio;
import com.ilmi.termon.ui.widget.AnimatedTermonLogoView;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GameSpaceActivity extends AppCompatActivity {
    private static final PathInterpolator SMOOTH_OUT = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private static final int COL_BG = 0xFF090A0C;
    private static final int COL_SURFACE = 0xFF111317;
    private static final int COL_ELEVATED = 0xFF181B21;
    private static final int COL_BORDER = 0xFF2A2F38;
    private static final int COL_ACCENT_SURFACE = 0xFF262B35;
    private static final int COL_TITANIUM = 0xFFD0D7E2;
    private static final int COL_GLOSS_HI = 0xFFEAEFF6;
    private static final int COL_GLOSS_INK = 0xFF0A0C0F;
    private static final int COL_TEXT = 0xFFF4F6F9;
    private static final int COL_MUTED = 0xFF94A3B8;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView tvEngineStatus, btnSfx;
    private TeleGaugeView gaugeCpu, gaugeGpu, gaugeRam, gaugeBat;
    private TeleSparklineView teleSparkline;
    private RecyclerView gameCarousel;
    private GameCarouselAdapter carouselAdapter;
    private LinearSnapHelper snapHelper;
    private LinearLayout controlsStrip;
    private final List<ApplicationInfo> installedGames = new ArrayList<>();
    private final Map<String, Integer> gameAccentCache = new HashMap<>();
    private AmbientBackdropLayout rootBackdrop;
    private int currentAmbientColor = 0xFF38BDF8;
    private ValueAnimator ambientAnim;
    private BottomSheetDialog activePresetDialog;
    private int selectedGameIdx = 0;
    private int panelMaxHz = 60;
    private int cardWidthPx = 0;
    private volatile boolean isLaunchingGame = false;
    private volatile long lastLaunchClickMs = 0L;
    private boolean destroyed = false;
    private volatile boolean activityVisible = false;

    private final BroadcastReceiver syncReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!destroyed) {
                handler.post(() -> {
                    if (!destroyed) renderGamingControls();
                });
            }
        }
    };

    private final java.util.concurrent.ExecutorService teleExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "gs-tele");
            t.setDaemon(true);
            return t;
        });

    private final Runnable telemetryLoop = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            refreshLiveTelemetry();
            handler.postDelayed(this, 2500L);
        }
    };

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable box(int fill, int stroke, float rDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(rDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        WindowCompat.setDecorFitsSystemWindows(w, false);
        w.setStatusBarColor(COL_BG);
        w.setNavigationBarColor(COL_BG);
        WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, w.getDecorView());
        if (ctrl != null) {
            ctrl.setAppearanceLightStatusBars(false);
            ctrl.setAppearanceLightNavigationBars(false);
            ctrl.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            ctrl.hide(WindowInsetsCompat.Type.systemBars());
        }

        panelMaxHz = ShizukuBridge.getPanelMaxRefreshHz(this);
        GameSpaceAudio.preload(this);
        loadInstalledGames();
        GameSpaceAudio.playStartupChime(this);

        try {
            IntentFilter f = new IntentFilter("com.ilmi.termon.ACTION_SYNC_SURFACES");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(syncReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(syncReceiver, f);
            }
        } catch (Throwable ignored) {}

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = Math.max(dm.widthPixels, dm.heightPixels);
        cardWidthPx = Math.min(dp(360), Math.max(dp(286), Math.round(screenW * 0.54f)));

        rootBackdrop = new AmbientBackdropLayout(this);
        final FrameLayout rootWrap = rootBackdrop;
        if (!installedGames.isEmpty()) {
            updateAmbientForIndex(selectedGameIdx, false);
        }

        LinearLayout consoleRoot = new LinearLayout(this);
        consoleRoot.setOrientation(LinearLayout.VERTICAL);
        consoleRoot.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        consoleRoot.setPadding(dp(16), dp(8), dp(16), dp(8));
        rootWrap.addView(consoleRoot);

        ViewCompat.setOnApplyWindowInsetsListener(consoleRoot, (v, insets) -> {
            androidx.core.graphics.Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(dp(16) + cut.left, dp(8) + cut.top, dp(16) + cut.right, dp(8) + cut.bottom);
            return insets;
        });

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.bottomMargin = dp(6);
        topBar.setLayoutParams(tblp);

        TextView btnBack = new TextView(this);
        btnBack.setText("‹  Keluar");
        btnBack.setTextColor(COL_TEXT);
        btnBack.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        btnBack.setTypeface(null, Typeface.BOLD);
        btnBack.setPadding(dp(12), dp(6), dp(12), dp(6));
        btnBack.setBackground(box(0xE012151A, COL_BORDER, 8f));
        AnimationHelper.attachPressScale(btnBack);
        btnBack.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, false);
            finish();
        });
        topBar.addView(btnBack);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(12), 0, dp(10), 0);
        TextView titleTv = new TextView(this);
        titleTv.setText("GAME SPACE");
        titleTv.setTextColor(COL_TEXT);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setLetterSpacing(0.11f);
        titleCol.addView(titleTv);

        boolean rNow = RootHandler.isRooted();
        boolean sNow = ShizukuBridge.isReady();
        tvEngineStatus = new TextView(this);
        tvEngineStatus.setText(rNow ? "ROOT" : (sNow ? "SHIZUKU" : "STANDAR"));
        tvEngineStatus.setTextColor(COL_TITANIUM);
        tvEngineStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        tvEngineStatus.setTypeface(null, Typeface.BOLD);
        tvEngineStatus.setLetterSpacing(0.10f);
        titleCol.addView(tvEngineStatus);
        topBar.addView(titleCol);

        LinearLayout telePill = new LinearLayout(this);
        telePill.setOrientation(LinearLayout.HORIZONTAL);
        telePill.setGravity(Gravity.CENTER_VERTICAL);
        telePill.setPadding(dp(12), dp(5), dp(12), dp(5));
        telePill.setBackground(box(0xE412151A, COL_BORDER, 10f));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(8);
        telePill.setLayoutParams(tlp);
        gaugeCpu = addTeleGauge(telePill, "CPU");
        gaugeGpu = addTeleGauge(telePill, "GPU");
        gaugeRam = addTeleGauge(telePill, "RAM");
        gaugeBat = addTeleGauge(telePill, "BAT");
        teleSparkline = new TeleSparklineView(this);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(dp(58), dp(34));
        splp.leftMargin = dp(4);
        teleSparkline.setLayoutParams(splp);
        telePill.addView(teleSparkline);
        topBar.addView(telePill);

        btnSfx = new TextView(this);
        btnSfx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        btnSfx.setTypeface(null, Typeface.BOLD);
        btnSfx.setPadding(dp(11), dp(6), dp(11), dp(6));
        AnimationHelper.attachPressScale(btnSfx);
        btnSfx.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            boolean nextMuted = !GameSpaceAudio.isMuted(this);
            GameSpaceAudio.setMuted(this, nextMuted);
            if (!nextMuted) GameSpaceAudio.playUiClick(this, true);
            updateSfxButton();
        });
        updateSfxButton();
        topBar.addView(btnSfx);
        consoleRoot.addView(topBar);

        FrameLayout stageWrap = new FrameLayout(this);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        stageWrap.setLayoutParams(swlp);

        if (installedGames.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Belum ada game terdeteksi. Tambah game dari Profil Aplikasi di Pengaturan.");
            empty.setTextColor(COL_MUTED);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(20), dp(20), dp(20));
            empty.setBackground(box(COL_SURFACE, COL_BORDER, 10f));
            FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.gravity = Gravity.CENTER;
            stageWrap.addView(empty, elp);
        } else {
            gameCarousel = new RecyclerView(this);
            gameCarousel.setOverScrollMode(View.OVER_SCROLL_NEVER);
            gameCarousel.setClipToPadding(false);
            gameCarousel.setClipChildren(false);
            gameCarousel.setHasFixedSize(true);
            gameCarousel.setItemAnimator(null);
            gameCarousel.setItemViewCacheSize(6);
            gameCarousel.setNestedScrollingEnabled(false);
            int sidePad = Math.max(dp(12), (screenW - cardWidthPx) / 2 - dp(16));
            gameCarousel.setPadding(sidePad, dp(4), sidePad, dp(4));
            LinearLayoutManager lm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false);
            gameCarousel.setLayoutManager(lm);
            carouselAdapter = new GameCarouselAdapter();
            gameCarousel.setAdapter(carouselAdapter);
            snapHelper = new LinearSnapHelper();
            snapHelper.attachToRecyclerView(gameCarousel);
            gameCarousel.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                    applyCoverflowTransform();
                    checkSnappedIndex();
                }
                @Override
                public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        applyCoverflowTransform();
                        checkSnappedIndex();
                    }
                }
            });
            FrameLayout.LayoutParams rvlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            stageWrap.addView(gameCarousel, rvlp);
            gameCarousel.post(this::applyCoverflowTransform);
        }
        consoleRoot.addView(stageWrap);

        LinearLayout bottomDock = new LinearLayout(this);
        bottomDock.setOrientation(LinearLayout.HORIZONTAL);
        bottomDock.setGravity(Gravity.CENTER_VERTICAL);
        bottomDock.setPadding(dp(10), dp(6), dp(10), dp(6));
        bottomDock.setBackground(box(0xE4111419, COL_BORDER, 10f));
        LinearLayout.LayoutParams bdlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bdlp.topMargin = dp(6);
        bottomDock.setLayoutParams(bdlp);

        HorizontalScrollView ctrlScroll = new HorizontalScrollView(this);
        ctrlScroll.setHorizontalScrollBarEnabled(false);
        ctrlScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        ctrlScroll.setFillViewport(true);
        ctrlScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        controlsStrip = new LinearLayout(this);
        controlsStrip.setOrientation(LinearLayout.HORIZONTAL);
        controlsStrip.setGravity(Gravity.CENTER);
        controlsStrip.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        ctrlScroll.addView(controlsStrip);
        bottomDock.addView(ctrlScroll);
        consoleRoot.addView(bottomDock);

        renderGamingControls();

        final FrameLayout introOverlay = buildStealthIntro(rootWrap, consoleRoot);
        rootWrap.addView(introOverlay);

        setContentView(rootWrap);
        handler.post(telemetryLoop);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        isLaunchingGame = false;
        handler.removeCallbacks(telemetryLoop);
        handler.post(telemetryLoop);
        if (getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).getBoolean("ratio43_active", false)) {
            new Thread(() -> ShizukuBridge.applyRatio43(GameSpaceActivity.this, false)).start();
        }
        updateSfxButton();
        renderGamingControls();
        if (carouselAdapter != null) carouselAdapter.notifyDataSetChanged();
        if (!installedGames.isEmpty() && selectedGameIdx >= 0 && selectedGameIdx < installedGames.size()) {
            updateAmbientForIndex(selectedGameIdx, false);
        }
    }

    private void updateSfxButton() {
        if (btnSfx == null) return;
        boolean muted = GameSpaceAudio.isMuted(this);
        btnSfx.setText(muted ? "SFX OFF" : "SFX ON");
        btnSfx.setTextColor(muted ? COL_MUTED : COL_TITANIUM);
        btnSfx.setBackground(box(muted ? 0xE012151A : 0xFF1F242D, muted ? COL_BORDER : 0xFF9AA4B4, 8f));
    }

    private void applyCoverflowTransform() {
        if (gameCarousel == null) return;
        float rvCenter = gameCarousel.getWidth() * 0.5f;
        if (rvCenter <= 0f) return;
        float denom = Math.max(1f, cardWidthPx * 0.96f);
        int count = gameCarousel.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = gameCarousel.getChildAt(i);
            float childCenter = (child.getLeft() + child.getRight()) * 0.5f;
            float dist = Math.min(1f, Math.abs(childCenter - rvCenter) / denom);
            float scale = 1.0f - 0.09f * dist;
            float alpha = 1.0f - 0.42f * dist;
            child.setScaleX(scale);
            child.setScaleY(scale);
            child.setTranslationY(dp(4) * dist);
            child.setAlpha(alpha);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                child.setTranslationZ((1f - dist) * dp(10));
            }
        }
    }

    private void checkSnappedIndex() {
        if (gameCarousel == null || snapHelper == null) return;
        RecyclerView.LayoutManager lm = gameCarousel.getLayoutManager();
        if (lm == null) return;
        View snapView = snapHelper.findSnapView(lm);
        if (snapView == null) return;
        int pos = lm.getPosition(snapView);
        if (pos >= 0 && pos < installedGames.size() && pos != selectedGameIdx) {
            selectedGameIdx = pos;
            updateAmbientForIndex(pos, true);
            HapticFeedback.tap(gameCarousel);
            GameSpaceAudio.playTick(this);
        }
    }

    private FrameLayout buildStealthIntro(final FrameLayout rootWrap, final View content) {
        content.setAlpha(0f);
        content.setScaleX(0.97f);
        content.setScaleY(0.97f);
        content.setTranslationY(dp(12));
        final boolean[] dismissed = {false};

        final FrameLayout overlay = new FrameLayout(this) {
            private final Paint railP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint progressP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final long startMs = SystemClock.uptimeMillis();
            private float animT = 0f;
            private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (destroyed || dismissed[0]) return;
                    long elapsed = SystemClock.uptimeMillis() - startMs;
                    animT = Math.min(1f, elapsed / 920f);
                    invalidate();
                    if (animT < 1f) {
                        Choreographer.getInstance().postFrameCallback(this);
                    }
                }
            };
            {
                setWillNotDraw(false);
                railP.setStyle(Paint.Style.STROKE);
                railP.setStrokeWidth(dp(1.0f));
                railP.setColor(0xFF2A2F3A);
                progressP.setStyle(Paint.Style.STROKE);
                progressP.setStrokeWidth(dp(2.0f));
                progressP.setStrokeCap(Paint.Cap.ROUND);
                progressP.setColor(0xFFF4F6F9);
                Choreographer.getInstance().postFrameCallback(frameCb);
            }
            @Override
            protected void onSizeChanged(int gw, int gh, int oldw, int oldh) {
                super.onSizeChanged(gw, gh, oldw, oldh);
                if (gw > 0 && gh > 0) {
                    float cx = gw * 0.5f;
                    float barW = Math.min(gw * 0.26f, dp(132));
                    float barY = gh * 0.84f;
                    progressP.setShader(new LinearGradient(
                        cx - barW * 0.5f, barY, cx + barW * 0.5f, barY,
                        new int[]{0xFFE2E8F0, 0xFF38BDF8}, null, Shader.TileMode.CLAMP));
                }
            }
            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                try { Choreographer.getInstance().removeFrameCallback(frameCb); } catch (Throwable ignored) {}
            }
            @Override
            protected void onDraw(Canvas canvas) {
                int gw = getWidth();
                int gh = getHeight();
                if (gw <= 0 || gh <= 0) return;
                float cx = gw * 0.5f;
                float fadeOut = animT > 0.78f ? ((animT - 0.78f) / 0.22f) : 0f;
                float vis = 1f - (fadeOut * fadeOut);

                canvas.drawColor(COL_BG);

                float barW = Math.min(gw * 0.26f, dp(132));
                float barY = gh * 0.84f;
                float prog = Math.min(1f, animT / 0.82f);
                railP.setAlpha(Math.round(80 * vis));
                canvas.drawLine(cx - barW * 0.5f, barY, cx + barW * 0.5f, barY, railP);
                progressP.setAlpha(Math.round(235 * vis));
                canvas.drawLine(cx - barW * 0.5f, barY, (cx - barW * 0.5f) + barW * prog, barY, progressP);
            }
        };

        LinearLayout centerStack = new LinearLayout(this);
        centerStack.setOrientation(LinearLayout.VERTICAL);
        centerStack.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams cslp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cslp.gravity = Gravity.CENTER;
        cslp.bottomMargin = dp(12);

        AnimatedTermonLogoView logoView = new AnimatedTermonLogoView(this);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(116), dp(116));
        llp.bottomMargin = dp(14);
        logoView.setLayoutParams(llp);
        centerStack.addView(logoView);

        TextView titleTv = new TextView(this);
        titleTv.setText("GAME SPACE");
        titleTv.setTextColor(0xFFF8FAFC);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setLetterSpacing(0.22f);
        titleTv.setGravity(Gravity.CENTER);
        titleTv.setShadowLayer(dp(8), 0f, dp(2), 0xCC000000);
        centerStack.addView(titleTv);

        View accentBar = new View(this);
        GradientDrawable abBg = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xFFE2E8F0, 0xFF38BDF8}
        );
        abBg.setCornerRadius(dp(2f));
        accentBar.setBackground(abBg);
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(dp(48), dp(2.5f));
        ablp.topMargin = dp(7);
        ablp.bottomMargin = dp(6);
        accentBar.setLayoutParams(ablp);
        centerStack.addView(accentBar);

        TextView subTv = new TextView(this);
        subTv.setText("TERMON");
        subTv.setTextColor(0xFF9AA3B0);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        subTv.setTypeface(null, Typeface.BOLD);
        subTv.setLetterSpacing(0.26f);
        subTv.setGravity(Gravity.CENTER);
        centerStack.addView(subTv);

        overlay.addView(centerStack, cslp);

        logoView.post(() -> logoView.startLogoAnimation(720L));

        titleTv.setAlpha(0f);
        titleTv.setTranslationY(dp(8));
        titleTv.animate().alpha(1f).translationY(0f).setStartDelay(90L).setDuration(280L).setInterpolator(SMOOTH_OUT).start();

        accentBar.setAlpha(0f);
        accentBar.setScaleX(0.2f);
        accentBar.animate().alpha(1f).scaleX(1f).setStartDelay(140L).setDuration(260L).setInterpolator(SMOOTH_OUT).start();

        subTv.setAlpha(0f);
        subTv.setTranslationY(dp(4));
        subTv.animate().alpha(1f).translationY(0f).setStartDelay(180L).setDuration(240L).setInterpolator(SMOOTH_OUT).start();

        final Runnable finishIntro = () -> {
            if (destroyed || dismissed[0]) return;
            dismissed[0] = true;
            overlay.animate().alpha(0f).setDuration(220L).setInterpolator(SMOOTH_OUT).withEndAction(() -> {
                try { rootWrap.removeView(overlay); } catch (Throwable ignored) {}
            }).start();
            content.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(240L).setInterpolator(SMOOTH_OUT).start();
        };

        overlay.setOnClickListener(v -> finishIntro.run());
        handler.postDelayed(finishIntro, 920L);
        return overlay;
    }

    private void loadInstalledGames() {
        installedGames.clear();
        PackageManager pm = getPackageManager();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
            if (GameDetector.isGamePackage(this, ai.packageName)) installedGames.add(ai);
        }
        Collections.sort(installedGames, (a, b) -> String.valueOf(pm.getApplicationLabel(a)).compareToIgnoreCase(String.valueOf(pm.getApplicationLabel(b))));
        if (selectedGameIdx >= installedGames.size()) selectedGameIdx = 0;
    }

    private Drawable tintedIcon(int resId, int color) {
        Drawable d = ContextCompat.getDrawable(this, resId);
        if (d == null) return null;
        Drawable mut = d.mutate();
        mut.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return mut;
    }

    private LinearLayout makeIconButton(int iconRes, String text, int textColor, int bgFill, int strokeColor, int iconDp, int padH, int padV) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        btn.setBackground(box(bgFill, strokeColor, 7f));
        if (iconRes != 0) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(tintedIcon(iconRes, textColor));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp));
            ilp.rightMargin = dp(5);
            iv.setLayoutParams(ilp);
            btn.addView(iv);
        }
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setSingleLine(true);
        btn.addView(tv);
        AnimationHelper.attachPressScale(btn);
        return btn;
    }

    private static int mixColor(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio);
        int g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio);
        int b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio);
        return Color.argb(Color.alpha(base), r, g, b);
    }

    private int getGameAccentColor(ApplicationInfo ai) {
        if (ai == null || ai.packageName == null) return 0xFF38BDF8;
        Integer cached = gameAccentCache.get(ai.packageName);
        if (cached != null) return cached;
        int fallback = 0xFF38BDF8;
        Bitmap bmp = null;
        try {
            Drawable d = getPackageManager().getApplicationIcon(ai);
            if (d != null) {
                int sz = 20;
                bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                d.setBounds(0, 0, sz, sz);
                d.draw(c);
                float[] hsv = new float[3];
                float bestScore = -1f;
                int bestColor = fallback;
                for (int y = 2; y < sz - 2; y += 2) {
                    for (int x = 2; x < sz - 2; x += 2) {
                        int px = bmp.getPixel(x, y);
                        if (Color.alpha(px) < 180) continue;
                        Color.colorToHSV(px, hsv);
                        if (hsv[1] < 0.22f || hsv[2] < 0.22f) continue;
                        float score = hsv[1] * 1.4f + hsv[2] * 0.6f;
                        if (score > bestScore) {
                            bestScore = score;
                            bestColor = px;
                        }
                    }
                }
                if (bestScore > 0f) {
                    Color.colorToHSV(bestColor, hsv);
                    hsv[1] = Math.max(0.42f, Math.min(0.78f, hsv[1]));
                    hsv[2] = Math.max(0.58f, Math.min(0.88f, hsv[2]));
                    fallback = Color.HSVToColor(0xFF, hsv);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
        gameAccentCache.put(ai.packageName, fallback);
        return fallback;
    }

    private void updateAmbientForIndex(int idx, boolean animate) {
        if (rootBackdrop == null || idx < 0 || idx >= installedGames.size()) return;
        final int target = getGameAccentColor(installedGames.get(idx));
        if (ambientAnim != null) {
            ambientAnim.cancel();
            ambientAnim = null;
        }
        if (!animate) {
            currentAmbientColor = target;
            rootBackdrop.setAmbientColor(target);
            return;
        }
        final int start = currentAmbientColor;
        ambientAnim = ValueAnimator.ofFloat(0f, 1f);
        ambientAnim.setDuration(300L);
        ambientAnim.setInterpolator(SMOOTH_OUT);
        ambientAnim.addUpdateListener(va -> {
            if (destroyed || rootBackdrop == null) return;
            float f = (Float) va.getAnimatedValue();
            currentAmbientColor = mixColor(start, target, f);
            rootBackdrop.setAmbientColor(currentAmbientColor);
        });
        ambientAnim.start();
    }

    private final class AmbientBackdropLayout extends FrameLayout {
        private final Paint bgGradP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint emberSpotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint vignetteP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int ambientColor = 0xFF38BDF8;

        AmbientBackdropLayout(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            lineP.setStyle(Paint.Style.STROKE);
            lineP.setStrokeWidth(dp(1f));
            lineP.setColor(0x2838BDF8);
        }

        void setAmbientColor(int color) {
            if (this.ambientColor == color) return;
            this.ambientColor = color;
            lineP.setColor((color & 0x00FFFFFF) | 0x2A000000);
            rebuildShaders(getWidth(), getHeight());
            invalidate();
        }

        private void rebuildShaders(int gw, int gh) {
            if (gw <= 0 || gh <= 0) return;
            int topTint = mixColor(COL_BG, ambientColor, 0.08f);
            bgGradP.setShader(new LinearGradient(
                0f, 0f, gw, gh,
                new int[]{topTint, COL_BG, 0xFF07080A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            int spotHi = (ambientColor & 0x00FFFFFF) | 0x2E000000;
            int spotMid = (ambientColor & 0x00FFFFFF) | 0x10000000;
            emberSpotP.setShader(new RadialGradient(
                gw * 0.5f, gh * 0.42f, Math.max(gw, gh) * 0.58f,
                new int[]{spotHi, spotMid, 0x00000000},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            vignetteP.setShader(new LinearGradient(
                0f, gh * 0.72f, 0f, gh,
                new int[]{0x00000000, 0x26080A0D, 0x52050608},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onSizeChanged(int gw, int gh, int oldw, int oldh) {
            super.onSizeChanged(gw, gh, oldw, oldh);
            rebuildShaders(gw, gh);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int gw = getWidth();
            int gh = getHeight();
            if (gw <= 0 || gh <= 0) return;
            canvas.drawRect(0, 0, gw, gh, bgGradP);
            canvas.drawRect(0, 0, gw, gh, emberSpotP);
            canvas.drawRect(0, gh * 0.72f, gw, gh, vignetteP);
            float hy = gh * 0.81f;
            canvas.drawLine(gw * 0.06f, hy, gw * 0.94f, hy, lineP);
        }
    }

    private class ChamferedGameCard extends LinearLayout {
        private final Path clipP = new Path();
        private final RectF boundsRect = new RectF();
        private final Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint topSpecP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint washP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int cardAccent = 0xFF38BDF8;

        ChamferedGameCard() {
            super(GameSpaceActivity.this);
            setWillNotDraw(false);
            setOrientation(VERTICAL);
            borderP.setStyle(Paint.Style.STROKE);
            borderP.setStrokeWidth(dp(1.1f));
            borderP.setColor(0xFF282D38);
            topSpecP.setStyle(Paint.Style.STROKE);
            topSpecP.setStrokeWidth(dp(1.2f));
            topSpecP.setColor(0x38FFFFFF);
        }

        void setCardAccent(int color) {
            if (this.cardAccent == color) return;
            this.cardAccent = color;
            borderP.setColor(mixColor(0xFF242833, color, 0.28f));
            topSpecP.setColor((color & 0x00FFFFFF) | 0x55000000);
            rebuildWash(getWidth(), getHeight());
            invalidate();
        }

        private void rebuildWash(int w, int h) {
            if (w > 0 && h > 0) {
                int topLeft = mixColor(0xF5161A23, cardAccent, 0.16f);
                washP.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{topLeft, 0xF511141B, 0xFA0B0D11},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float r = dp(18);
            boundsRect.set(0f, 0f, w, h);
            clipP.reset();
            clipP.addRoundRect(boundsRect, r, r, Path.Direction.CW);
            rebuildWash(w, h);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = dp(18);
            int sc = canvas.save();
            canvas.clipPath(clipP);
            canvas.drawRect(0, 0, w, h, washP);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(sc);
            canvas.drawPath(clipP, borderP);
            canvas.drawLine(r + dp(8), dp(0.9f), w - r - dp(8), dp(0.9f), topSpecP);
        }
    }

    private class GameCardHolder extends RecyclerView.ViewHolder {
        final ChamferedGameCard card;
        final FrameLayout iconFrame;
        final ImageView ivIcon;
        final TextView tvIndex;
        final TextView tvName;
        final LinearLayout summaryRow;
        final LinearLayout modeRow;
        final LinearLayout quickRow;
        final LinearLayout btnPlay;

        GameCardHolder(ChamferedGameCard root) {
            super(root);
            this.card = root;
            card.setPadding(dp(15), dp(12), dp(15), dp(12));
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(cardWidthPx, ViewGroup.LayoutParams.MATCH_PARENT);
            rlp.leftMargin = dp(8);
            rlp.rightMargin = dp(8);
            card.setLayoutParams(rlp);

            LinearLayout heroRow = new LinearLayout(GameSpaceActivity.this);
            heroRow.setOrientation(LinearLayout.HORIZONTAL);
            heroRow.setGravity(Gravity.CENTER_VERTICAL);

            iconFrame = new FrameLayout(GameSpaceActivity.this);
            iconFrame.setPadding(dp(3), dp(3), dp(3), dp(3));
            iconFrame.setBackground(box(0xFF1A1E26, 0x33FFFFFF, 12f));
            LinearLayout.LayoutParams iflp = new LinearLayout.LayoutParams(dp(50), dp(50));
            iflp.rightMargin = dp(12);
            iconFrame.setLayoutParams(iflp);

            ivIcon = new ImageView(GameSpaceActivity.this);
            ivIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconFrame.addView(ivIcon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            heroRow.addView(iconFrame);

            LinearLayout info = new LinearLayout(GameSpaceActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            tvIndex = new TextView(GameSpaceActivity.this);
            tvIndex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            tvIndex.setTypeface(null, Typeface.BOLD);
            tvIndex.setLetterSpacing(0.14f);
            tvIndex.setFontFeatureSettings("tnum");
            info.addView(tvIndex);

            tvName = new TextView(GameSpaceActivity.this);
            tvName.setTextColor(COL_TEXT);
            tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(1);
            tvName.setLayoutParams(nlp);
            info.addView(tvName);

            summaryRow = new LinearLayout(GameSpaceActivity.this);
            summaryRow.setOrientation(LinearLayout.HORIZONTAL);
            summaryRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srlp.topMargin = dp(4);
            summaryRow.setLayoutParams(srlp);
            info.addView(summaryRow);

            heroRow.addView(info);
            card.addView(heroRow);

            TextView presetLbl = new TextView(GameSpaceActivity.this);
            presetLbl.setText("PRESET GAME");
            presetLbl.setTextColor(COL_MUTED);
            presetLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
            presetLbl.setTypeface(null, Typeface.BOLD);
            presetLbl.setLetterSpacing(0.12f);
            LinearLayout.LayoutParams pllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pllp.topMargin = dp(10);
            pllp.bottomMargin = dp(5);
            presetLbl.setLayoutParams(pllp);
            card.addView(presetLbl);

            modeRow = new LinearLayout(GameSpaceActivity.this);
            modeRow.setOrientation(LinearLayout.HORIZONTAL);
            modeRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(modeRow);

            quickRow = new LinearLayout(GameSpaceActivity.this);
            quickRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams qrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qrlp.topMargin = dp(6);
            quickRow.setLayoutParams(qrlp);
            card.addView(quickRow);

            View spacer = new View(GameSpaceActivity.this);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            card.addView(spacer);

            btnPlay = new LinearLayout(GameSpaceActivity.this);
            btnPlay.setOrientation(LinearLayout.HORIZONTAL);
            btnPlay.setGravity(Gravity.CENTER);
            btnPlay.setPadding(dp(14), dp(8), dp(16), dp(8));
            LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
            bplp.topMargin = dp(8);
            btnPlay.setLayoutParams(bplp);
            AnimationHelper.attachPressScale(btnPlay);
            card.addView(btnPlay);
        }
    }

    private TextView makeSummaryChip(String text, int textColor, int fillColor, int strokeColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setSingleLine(true);
        tv.setFontFeatureSettings("tnum");
        tv.setPadding(dp(9), dp(4), dp(9), dp(4));
        tv.setBackground(box(fillColor, strokeColor, 7f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void openGamePresetSheet(final String pkg, final String label, final Drawable icon, final int accent, final int adapterPos) {
        if (destroyed || isFinishing()) return;
        if (activePresetDialog != null && activePresetDialog.isShowing()) {
            try { activePresetDialog.dismiss(); } catch (Throwable ignored) {}
        }
        final BottomSheetDialog dialog = new BottomSheetDialog(this);
        activePresetDialog = dialog;
        dialog.setOnDismissListener(di -> {
            if (activePresetDialog == dialog) activePresetDialog = null;
        });
        final LinearLayout sheetRoot = new LinearLayout(this);
        sheetRoot.setOrientation(LinearLayout.VERTICAL);
        sheetRoot.setPadding(dp(18), dp(10), dp(18), dp(18));
        sheetRoot.setBackground(box(0xFF111318, 0xFF282D38, 18f));

        View handle = new View(this);
        handle.setBackground(box(0xFF3A4150, 0, 3f));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        handle.setLayoutParams(hlp);
        sheetRoot.addView(handle);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrlp.bottomMargin = dp(12);
        header.setLayoutParams(hdrlp);

        ImageView iv = new ImageView(this);
        if (icon != null) iv.setImageDrawable(icon);
        LinearLayout.LayoutParams ivlp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ivlp.rightMargin = dp(10);
        iv.setLayoutParams(ivlp);
        header.addView(iv);

        LinearLayout hdrInfo = new LinearLayout(this);
        hdrInfo.setOrientation(LinearLayout.VERTICAL);
        hdrInfo.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvTitle = new TextView(this);
        tvTitle.setText(label);
        tvTitle.setTextColor(COL_TEXT);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        hdrInfo.addView(tvTitle);
        TextView tvSub = new TextView(this);
        tvSub.setText("PRESET KONSOL PER-GAME");
        tvSub.setTextColor(accent);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        tvSub.setTypeface(null, Typeface.BOLD);
        tvSub.setLetterSpacing(0.10f);
        hdrInfo.addView(tvSub);
        header.addView(hdrInfo);

        TextView btnClose = new TextView(this);
        btnClose.setText("Selesai");
        btnClose.setTextColor(COL_TEXT);
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        btnClose.setTypeface(null, Typeface.BOLD);
        btnClose.setPadding(dp(12), dp(6), dp(12), dp(6));
        btnClose.setBackground(box(COL_ELEVATED, COL_BORDER, 8f));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        header.addView(btnClose);
        sheetRoot.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout contentCol = new LinearLayout(this);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(contentCol);
        sheetRoot.addView(scroll);

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            contentCol.removeAllViews();

            TextView lblMode = makeSheetLabel("MODE PERFORMA");
            contentCol.addView(lblMode);
            LinearLayout presetModeRow = new LinearLayout(this);
            presetModeRow.setOrientation(LinearLayout.HORIZONTAL);
            int savedMode = ShizukuBridge.getSavedGameMode(this, pkg);
            int[] mVals = {-1, 1, 2, 3};
            String[] mLabels = {"Global", "Hemat", "Seimbang", "Turbo"};
            int[] mIcons = {R.drawable.ic_gs_smart, R.drawable.ic_gs_cool, R.drawable.ic_gs_bal, R.drawable.ic_gs_turbo};
            int[] mSlots = {ProfileState.SLOT_SMART, ProfileState.SLOT_COOL, ProfileState.SLOT_BALANCED, ProfileState.SLOT_TURBO};
            for (int i = 0; i < 4; i++) {
                final int mv = mVals[i];
                boolean act = (savedMode == mv);
                int mAccent = ProfileState.getModeOverlayAccentColor(mSlots[i]);
                int mFill = (mAccent & 0x00FFFFFF) | 0x30000000;
                LinearLayout mp = makeIconButton(
                    mIcons[i], mLabels[i],
                    act ? mAccent : COL_MUTED,
                    act ? mFill : COL_ELEVATED,
                    act ? mAccent : COL_BORDER,
                    12, 6, 8
                );
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 3) mlp.rightMargin = dp(6);
                mp.setLayoutParams(mlp);
                mp.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(this, true);
                    ShizukuBridge.setSavedGameMode(this, pkg, mv);
                    if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                        carouselAdapter.notifyItemChanged(adapterPos);
                    }
                    rebuildRef[0].run();
                });
                presetModeRow.addView(mp);
            }
            contentCol.addView(presetModeRow);

            boolean hasRoot = RootHandler.isRooted();
            boolean supRes = ShizukuBridge.supportsPerGameResolution();
            int curDispMode = ShizukuBridge.getSavedGameDisplayMode(this, pkg);
            boolean dispActive = hasRoot && curDispMode != ShizukuBridge.DISPLAY_MODE_NORMAL;
            float curRes = supRes ? ShizukuBridge.getSavedGameResolution(this, pkg) : 1.0f;
            boolean resDown = supRes && curRes < 0.99f;

            contentCol.addView(makeSheetLabel(supRes ? "RASIO LAYAR & RESOLUSI RENDER" : "RASIO LAYAR & OPTIMASI GAME"));
            LinearLayout resOrBoostRow = new LinearLayout(this);
            resOrBoostRow.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout normBtn = makeIconButton(
                0, "Normal",
                !dispActive ? COL_TEXT : COL_MUTED,
                !dispActive ? COL_ACCENT_SURFACE : COL_ELEVATED,
                !dispActive ? COL_TITANIUM : COL_BORDER,
                10, 10, 8
            );
            LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nblp.rightMargin = dp(6);
            normBtn.setLayoutParams(nblp);
            normBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                GameSpaceAudio.playUiClick(this, false);
                ShizukuBridge.setSavedGameDisplayMode(this, pkg, ShizukuBridge.DISPLAY_MODE_NORMAL);
                if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                    carouselAdapter.notifyItemChanged(adapterPos);
                }
                rebuildRef[0].run();
            });
            resOrBoostRow.addView(normBtn);

            LinearLayout tabBtn = makeIconButton(
                R.drawable.ic_game_res,
                hasRoot ? "iPad View" : "iPad (Root)",
                (dispActive && hasRoot) ? COL_TEXT : COL_MUTED,
                (dispActive && hasRoot) ? COL_ACCENT_SURFACE : COL_ELEVATED,
                (dispActive && hasRoot) ? COL_TITANIUM : COL_BORDER,
                11, 9, 8
            );
            tabBtn.setAlpha((!hasRoot || (resDown && !dispActive)) ? 0.45f : 1f);
            LinearLayout.LayoutParams tblp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tblp2.rightMargin = dp(6);
            tabBtn.setLayoutParams(tblp2);
            tabBtn.setOnClickListener(v -> {
                if (!RootHandler.isRooted()) {
                    Toast.makeText(this, "iPad View khusus perangkat Root", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (resDown && !dispActive) {
                    Toast.makeText(this, "Kembalikan resolusi ke 100% dulu untuk iPad View", Toast.LENGTH_SHORT).show();
                    return;
                }
                HapticFeedback.tap(v);
                GameSpaceAudio.playUiClick(this, true);
                ShizukuBridge.setSavedGameDisplayMode(this, pkg, ShizukuBridge.DISPLAY_MODE_TABLET);
                if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                    carouselAdapter.notifyItemChanged(adapterPos);
                }
                rebuildRef[0].run();
            });
            resOrBoostRow.addView(tabBtn);

            if (supRes) {
                float[] rVals = {1.0f, 0.75f, 0.65f, 0.50f};
                String[] rNames = {"100%", "0.75x", "0.65x", "0.50x"};
                for (int i = 0; i < rVals.length; i++) {
                    final float val = rVals[i];
                    boolean act = (i == 0 && curRes >= 0.99f) || (i > 0 && Math.abs(curRes - val) < 0.04f);
                    boolean blockedBy43 = dispActive && i > 0;
                    TextView rp = new TextView(this);
                    rp.setText(rNames[i]);
                    rp.setTextColor(act ? COL_TEXT : COL_MUTED);
                    rp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
                    rp.setTypeface(null, Typeface.BOLD);
                    rp.setGravity(Gravity.CENTER);
                    rp.setPadding(dp(6), dp(8), dp(6), dp(8));
                    rp.setBackground(box(act ? COL_ACCENT_SURFACE : COL_ELEVATED, act ? COL_TITANIUM : COL_BORDER, 7f));
                    rp.setAlpha(blockedBy43 ? 0.45f : 1f);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i < 3) plp.rightMargin = dp(5);
                    rp.setLayoutParams(plp);
                    rp.setOnClickListener(v -> {
                        if (blockedBy43) {
                            Toast.makeText(this, "Kembalikan rasio ke Normal dulu untuk menurunkan resolusi", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        HapticFeedback.tap(v);
                        GameSpaceAudio.playUiClick(this, true);
                        new Thread(() -> {
                            String err = ShizukuBridge.setPerGameResolutionWithVerify(this, pkg, val);
                            handler.post(() -> {
                                if (!destroyed) {
                                    if (err != null && !err.isEmpty()) Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                                    if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                                        carouselAdapter.notifyItemChanged(adapterPos);
                                    }
                                    rebuildRef[0].run();
                                }
                            });
                        }).start();
                    });
                    resOrBoostRow.addView(rp);
                }
            } else {
                boolean boostOn = ShizukuBridge.getSavedGameAutoBoost(this, pkg);
                LinearLayout b1 = makeIconButton(
                    R.drawable.ic_gs_turbo,
                    boostOn ? "Auto Boost: Aktif" : "Auto Boost: Mati",
                    boostOn ? COL_TEXT : COL_MUTED,
                    boostOn ? COL_ACCENT_SURFACE : COL_ELEVATED,
                    boostOn ? COL_TITANIUM : COL_BORDER,
                    11, 8, 8
                );
                b1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                b1.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    boolean next = !boostOn;
                    GameSpaceAudio.playUiClick(this, next);
                    ShizukuBridge.setSavedGameAutoBoost(this, pkg, next);
                    if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                        carouselAdapter.notifyItemChanged(adapterPos);
                    }
                    rebuildRef[0].run();
                });
                resOrBoostRow.addView(b1);
            }
            contentCol.addView(resOrBoostRow);

            contentCol.addView(makeSheetLabel("TARGET REFRESH RATE"));
            LinearLayout hzRow = new LinearLayout(this);
            hzRow.setOrientation(LinearLayout.HORIZONTAL);
            List<Integer> hzChoices = new ArrayList<>();
            hzChoices.add(0);
            hzChoices.add(60);
            if (panelMaxHz >= 85) hzChoices.add(90);
            if (panelMaxHz >= 115) hzChoices.add(120);
            int savedHz = ShizukuBridge.getSavedGameTargetHz(this, pkg);
            for (int i = 0; i < hzChoices.size(); i++) {
                final int hzOpt = hzChoices.get(i);
                boolean act = (savedHz == hzOpt);
                LinearLayout pill = makeIconButton(
                    R.drawable.ic_gs_hz,
                    hzOpt == 0 ? "Auto" : (hzOpt + " Hz"),
                    act ? COL_TEXT : COL_MUTED,
                    act ? COL_ACCENT_SURFACE : COL_ELEVATED,
                    act ? COL_TITANIUM : COL_BORDER,
                    11, 8, 8
                );
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < hzChoices.size() - 1) plp.rightMargin = dp(6);
                pill.setLayoutParams(plp);
                pill.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(this, true);
                    ShizukuBridge.setSavedGameTargetHz(this, pkg, hzOpt);
                    if (hzOpt > 0) {
                        getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).edit().putInt("refresh_hz", hzOpt).apply();
                        new Thread(() -> AdaptiveRefresh.setRate(hzOpt)).start();
                    }
                    ProfileState.syncAllSurfaces(this);
                    if (carouselAdapter != null && adapterPos >= 0 && adapterPos < installedGames.size()) {
                        carouselAdapter.notifyItemChanged(adapterPos);
                    }
                    rebuildRef[0].run();
                });
                hzRow.addView(pill);
            }
            contentCol.addView(hzRow);
        };

        rebuildRef[0].run();
        dialog.setContentView(sheetRoot);
        dialog.setOnShowListener(di -> {
            try {
                View bs = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                if (bs != null) {
                    bs.setBackgroundColor(Color.TRANSPARENT);
                    BottomSheetBehavior<View> beh = BottomSheetBehavior.from(bs);
                    beh.setSkipCollapsed(true);
                    beh.setState(BottomSheetBehavior.STATE_EXPANDED);
                }
            } catch (Throwable ignored) {}
        });
        dialog.show();
    }

    private TextView makeSheetLabel(String txt) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextColor(COL_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setLetterSpacing(0.10f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private class GameCarouselAdapter extends RecyclerView.Adapter<GameCardHolder> {
        @NonNull
        @Override
        public GameCardHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new GameCardHolder(new ChamferedGameCard());
        }

        @Override
        public void onBindViewHolder(@NonNull GameCardHolder h, int position) {
            final ApplicationInfo ai = installedGames.get(position);
            final String pkg = ai.packageName;
            PackageManager pm = getPackageManager();
            final String label = String.valueOf(pm.getApplicationLabel(ai));
            final int accent = getGameAccentColor(ai);
            Drawable appIcon = null;
            try { appIcon = pm.getApplicationIcon(ai); } catch (Throwable ignored) {}
            final Drawable finalIcon = appIcon;

            h.card.setCardAccent(accent);
            h.iconFrame.setBackground(box(0xFF1A1E26, (accent & 0x00FFFFFF) | 0x44000000, 14f));
            h.tvIndex.setText(String.format(Locale.US, "%02d / %02d", position + 1, installedGames.size()));
            h.tvIndex.setTextColor(accent);
            h.tvName.setText(label);
            if (appIcon != null) h.ivIcon.setImageDrawable(appIcon);

            int savedMode = ShizukuBridge.getSavedGameMode(GameSpaceActivity.this, pkg);
            int modeSlot = savedMode == 1 ? ProfileState.SLOT_COOL
                : (savedMode == 2 ? ProfileState.SLOT_BALANCED
                : (savedMode == 3 ? ProfileState.SLOT_TURBO : ProfileState.SLOT_SMART));
            String modeLabel = savedMode == 1 ? "Hemat"
                : (savedMode == 2 ? "Seimbang"
                : (savedMode == 3 ? "Turbo" : "Global"));
            int modeAccent = ProfileState.getModeOverlayAccentColor(modeSlot);

            int savedHz = ShizukuBridge.getSavedGameTargetHz(GameSpaceActivity.this, pkg);
            String hzLabel = savedHz > 0 ? (savedHz + " Hz") : "Auto Hz";

            boolean hasRoot = RootHandler.isRooted();
            boolean supRes = ShizukuBridge.supportsPerGameResolution();
            int curDispMode = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
            boolean dispActive = hasRoot && curDispMode != ShizukuBridge.DISPLAY_MODE_NORMAL;
            float curRes = supRes ? ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg) : 1.0f;
            boolean boostOn = ShizukuBridge.getSavedGameAutoBoost(GameSpaceActivity.this, pkg);

            String extraLabel;
            if (dispActive) extraLabel = "iPad View";
            else if (supRes && curRes < 0.99f) extraLabel = String.format(Locale.US, "%.2fx", curRes);
            else extraLabel = boostOn ? "Auto Boost" : "Normal";

            h.summaryRow.removeAllViews();
            h.summaryRow.setOnClickListener(null);
            h.summaryRow.setClickable(false);
            h.summaryRow.addView(makeSummaryChip(
                modeLabel,
                modeAccent,
                (modeAccent & 0x00FFFFFF) | 0x22000000,
                (modeAccent & 0x00FFFFFF) | 0x55000000
            ));
            h.summaryRow.addView(makeSummaryChip(
                hzLabel,
                savedHz > 0 ? COL_TEXT : COL_MUTED,
                COL_ELEVATED,
                savedHz > 0 ? COL_TITANIUM : COL_BORDER
            ));
            h.summaryRow.addView(makeSummaryChip(
                extraLabel,
                (dispActive || boostOn || (supRes && curRes < 0.99f)) ? COL_TEXT : COL_MUTED,
                COL_ELEVATED,
                (dispActive || boostOn || (supRes && curRes < 0.99f)) ? COL_TITANIUM : COL_BORDER
            ));

            h.modeRow.removeAllViews();
            int[] mVals = {-1, 1, 2, 3};
            String[] mLabels = {"Global", "Hemat", "Seimbang", "Turbo"};
            int[] mSlots = {ProfileState.SLOT_SMART, ProfileState.SLOT_COOL, ProfileState.SLOT_BALANCED, ProfileState.SLOT_TURBO};
            for (int i = 0; i < 4; i++) {
                final int mv = mVals[i];
                boolean act = (savedMode == mv);
                int mAcc = ProfileState.getModeOverlayAccentColor(mSlots[i]);
                int mFill = (mAcc & 0x00FFFFFF) | 0x2E000000;
                TextView mp = new TextView(GameSpaceActivity.this);
                mp.setText(mLabels[i]);
                mp.setTextColor(act ? mAcc : COL_MUTED);
                mp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                mp.setTypeface(null, Typeface.BOLD);
                mp.setGravity(Gravity.CENTER);
                mp.setSingleLine(true);
                mp.setPadding(dp(4), dp(7), dp(4), dp(7));
                mp.setBackground(box(act ? mFill : COL_ELEVATED, act ? mAcc : COL_BORDER, 7f));
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 3) mlp.rightMargin = dp(5);
                mp.setLayoutParams(mlp);
                mp.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(GameSpaceActivity.this, true);
                    ShizukuBridge.setSavedGameMode(GameSpaceActivity.this, pkg, mv);
                    int pos = h.getBindingAdapterPosition();
                    if (carouselAdapter != null && pos >= 0 && pos < installedGames.size()) {
                        carouselAdapter.notifyItemChanged(pos);
                    }
                });
                h.modeRow.addView(mp);
            }

            h.quickRow.removeAllViews();
            LinearLayout boostBtn = makeIconButton(
                R.drawable.ic_gs_turbo,
                boostOn ? "Boost: Aktif" : "Boost: Mati",
                boostOn ? COL_TEXT : COL_MUTED,
                boostOn ? COL_ACCENT_SURFACE : COL_ELEVATED,
                boostOn ? COL_TITANIUM : COL_BORDER,
                10, 6, 6
            );
            LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
            bblp.rightMargin = dp(5);
            boostBtn.setLayoutParams(bblp);
            boostBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                boolean next = !boostOn;
                GameSpaceAudio.playUiClick(GameSpaceActivity.this, next);
                ShizukuBridge.setSavedGameAutoBoost(GameSpaceActivity.this, pkg, next);
                int pos = h.getBindingAdapterPosition();
                if (carouselAdapter != null && pos >= 0 && pos < installedGames.size()) {
                    carouselAdapter.notifyItemChanged(pos);
                }
            });
            h.quickRow.addView(boostBtn);

            List<Integer> hzChoices = new ArrayList<>();
            hzChoices.add(0);
            hzChoices.add(60);
            if (panelMaxHz >= 85) hzChoices.add(90);
            if (panelMaxHz >= 115) hzChoices.add(120);
            LinearLayout hzBtn = makeIconButton(
                R.drawable.ic_gs_hz,
                hzLabel,
                savedHz > 0 ? COL_TEXT : COL_MUTED,
                savedHz > 0 ? COL_ACCENT_SURFACE : COL_ELEVATED,
                savedHz > 0 ? COL_TITANIUM : COL_BORDER,
                10, 6, 6
            );
            LinearLayout.LayoutParams hzlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f);
            hzlp.rightMargin = dp(5);
            hzBtn.setLayoutParams(hzlp);
            hzBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                int curIdx = hzChoices.indexOf(savedHz);
                int nextHz = hzChoices.get((curIdx + 1) % hzChoices.size());
                GameSpaceAudio.playUiClick(GameSpaceActivity.this, nextHz > 0);
                ShizukuBridge.setSavedGameTargetHz(GameSpaceActivity.this, pkg, nextHz);
                int pos = h.getBindingAdapterPosition();
                if (carouselAdapter != null && pos >= 0 && pos < installedGames.size()) {
                    carouselAdapter.notifyItemChanged(pos);
                }
            });
            h.quickRow.addView(hzBtn);

            LinearLayout dispBtn = makeIconButton(
                R.drawable.ic_game_res,
                dispActive ? "iPad View" : (hasRoot ? "Layar Normal" : "iPad (Root)"),
                dispActive ? COL_TEXT : COL_MUTED,
                dispActive ? COL_ACCENT_SURFACE : COL_ELEVATED,
                dispActive ? COL_TITANIUM : COL_BORDER,
                10, 6, 6
            );
            dispBtn.setAlpha(hasRoot ? 1f : 0.45f);
            dispBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
            dispBtn.setOnClickListener(v -> {
                if (!RootHandler.isRooted()) {
                    HapticFeedback.tap(v);
                    Toast.makeText(GameSpaceActivity.this, "iPad View khusus perangkat Root", Toast.LENGTH_SHORT).show();
                    return;
                }
                HapticFeedback.tap(v);
                int nextDisp = dispActive ? ShizukuBridge.DISPLAY_MODE_NORMAL : ShizukuBridge.DISPLAY_MODE_TABLET;
                GameSpaceAudio.playUiClick(GameSpaceActivity.this, nextDisp != ShizukuBridge.DISPLAY_MODE_NORMAL);
                ShizukuBridge.setSavedGameDisplayMode(GameSpaceActivity.this, pkg, nextDisp);
                int pos = h.getBindingAdapterPosition();
                if (carouselAdapter != null && pos >= 0 && pos < installedGames.size()) {
                    carouselAdapter.notifyItemChanged(pos);
                }
            });
            h.quickRow.addView(dispBtn);

            h.btnPlay.removeAllViews();
            h.btnPlay.setBackground(box(COL_GLOSS_HI, 0xFFFFFFFF, 10f));
            ImageView playIc = new ImageView(GameSpaceActivity.this);
            playIc.setImageDrawable(tintedIcon(R.drawable.ic_gs_play, COL_GLOSS_INK));
            LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(dp(14), dp(14));
            pilp.rightMargin = dp(6);
            playIc.setLayoutParams(pilp);
            h.btnPlay.addView(playIc);
            TextView playTv = new TextView(GameSpaceActivity.this);
            playTv.setText("MAINKAN");
            playTv.setTextColor(COL_GLOSS_INK);
            playTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            playTv.setTypeface(null, Typeface.BOLD);
            playTv.setLetterSpacing(0.08f);
            h.btnPlay.addView(playTv);

            h.btnPlay.setOnClickListener(v -> {
                long now = SystemClock.uptimeMillis();
                if (isLaunchingGame && (now - lastLaunchClickMs) < 1600L) return;
                isLaunchingGame = true;
                lastLaunchClickMs = now;

                HapticFeedback.success(v);
                GameSpaceAudio.playUiClick(GameSpaceActivity.this, true);

                final int gameMode = ShizukuBridge.getSavedGameMode(GameSpaceActivity.this, pkg);
                if (gameMode >= 0) applyModeSlot(gameMode);

                final int dispMode = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
                final float savedRes = ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg);
                final boolean doBoost = ShizukuBridge.getSavedGameAutoBoost(GameSpaceActivity.this, pkg);

                if (dispMode != ShizukuBridge.DISPLAY_MODE_NORMAL) {
                    try {
                        Intent guardSvc = new Intent(GameSpaceActivity.this, FloatingMonitorService.class);
                        guardSvc.putExtra(FloatingMonitorService.EXTRA_SHOW_SIDEBAR, FloatingMonitorService.sSidebarActive || getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).getBoolean("sidebar_enabled", false));
                        guardSvc.putExtra(FloatingMonitorService.EXTRA_SHOW_HUD, ProfileState.isMonitorOverlayEnabled(GameSpaceActivity.this));
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(guardSvc);
                        else startService(guardSvc);
                    } catch (Throwable ignored) {}
                }
                new Thread(() -> {
                    if (doBoost && AntiFpsDropEngine.readRamUsedPercent(GameSpaceActivity.this) >= 88) {
                        AntiFpsDropEngine.runQuickMemoryAndTrim(GameSpaceActivity.this);
                    }
                    if (dispMode != ShizukuBridge.DISPLAY_MODE_NORMAL && RootHandler.isRooted()) {
                        ShizukuBridge.applyDisplayMode(GameSpaceActivity.this, ShizukuBridge.DISPLAY_MODE_TABLET);
                        try { Thread.sleep(140L); } catch (Throwable ignored) {}
                    } else {
                        ShizukuBridge.applyDisplayMode(GameSpaceActivity.this, ShizukuBridge.DISPLAY_MODE_NORMAL);
                        if (savedRes < 0.99f && ShizukuBridge.supportsPerGameResolution()) {
                            ShizukuBridge.applyGameDownscale(pkg, savedRes);
                            try { Thread.sleep(120L); } catch (Throwable ignored) {}
                        }
                    }
                    handler.post(() -> {
                        if (!destroyed) AntiFpsDropEngine.launchFullscreenApp(GameSpaceActivity.this, pkg);
                    });

                }).start();
                handler.postDelayed(() -> isLaunchingGame = false, 1500L);
            });


        }

        @Override
        public int getItemCount() {
            return installedGames.size();
        }
    }

    private void applyModeSlot(int slot) {
        ProfileState.setSmartModeEnabled(this, slot == 0);
        int m = slot == 1 ? ProfileState.MODE_COOL : (slot == 3 ? ProfileState.MODE_TURBO : ProfileState.MODE_BALANCED);
        ProfileState.setMode(this, m);
        ProfileState.syncAllSurfaces(this);
        new Thread(() -> {
            if (RootHandler.isRooted()) {
                if (slot == 3) { GovernorEngine.gaming(); GPUManager.gaming(); }
                else if (slot == 1) { GovernorEngine.cool(); GPUManager.cool(); }
                else { GovernorEngine.balanced(); GPUManager.balanced(); }
            } else if (ShizukuBridge.isReady()) {
                ShizukuBridge.applyTurboShizuku(slot == 3, "");
            }
        }).start();
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        handler.removeCallbacks(telemetryLoop);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityVisible = false;
        destroyed = true;
        if (ambientAnim != null) {
            ambientAnim.cancel();
            ambientAnim = null;
        }
        if (activePresetDialog != null) {
            try { if (activePresetDialog.isShowing()) activePresetDialog.dismiss(); } catch (Throwable ignored) {}
            activePresetDialog = null;
        }
        try { unregisterReceiver(syncReceiver); } catch (Throwable ignored) {}
        handler.removeCallbacksAndMessages(null);
        try { teleExecutor.shutdownNow(); } catch (Throwable ignored) {}
        super.onDestroy();
    }


    private void refreshLiveTelemetry() {
        if (destroyed || teleExecutor.isShutdown()) return;
        teleExecutor.execute(() -> {
            int cpuPct = AntiFpsDropEngine.readCpuUsagePercent();
            int cpuC = ThermalMap.cpuTemp();
            if (cpuC <= 0 && ShizukuBridge.isReady()) cpuC = AntiFpsDropEngine.readCpuTempViaShizuku();
            int[] gpuF = AntiFpsDropEngine.readGpuFreqMhz();
            int gpuC = ThermalMap.gpuTemp();
            if (gpuC <= 0 && ShizukuBridge.isReady()) gpuC = AntiFpsDropEngine.readGpuTempViaShizuku();
            long[] ram = AntiFpsDropEngine.readRamInfo(this);

            int batC = NativeBridge.readBatteryTemp();
            int batPct = -1;
            try {
                Intent bi = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bi != null) {
                    if (batC <= 0) {
                        int tenth = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                        if (tenth > 0) batC = tenth / 10;
                    }
                    int lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (lv >= 0 && sc > 0) batPct = Math.round((lv * 100f) / sc);
                }
            } catch (Throwable ignored) {}

            final float cpuFrac = cpuPct >= 0 ? (cpuPct / 100f) : (cpuC > 0 ? Math.min(1f, Math.max(0f, (cpuC - 25f) / 55f)) : 0f);
            final String cpuVal = cpuPct >= 0 ? (cpuPct + "%") : (cpuC > 0 ? (cpuC + "°C") : "--");
            final String cpuSub = (cpuPct >= 0 && cpuC > 0) ? ("CPU " + cpuC + "°") : "CPU";
            final int cpuAlert = (cpuC >= 70 || cpuPct >= 92) ? 2 : ((cpuC >= 58 || cpuPct >= 80) ? 1 : 0);

            final float gpuFrac = gpuF[0] > 0 && gpuF[1] > 0 ? Math.min(1f, gpuF[0] / (float) gpuF[1]) : (gpuC > 0 ? Math.min(1f, Math.max(0f, (gpuC - 25f) / 55f)) : 0f);
            final String gpuVal = gpuF[0] > 0 ? (gpuF[0] + "M") : (gpuC > 0 ? (gpuC + "°C") : "--");
            final String gpuSub = (gpuF[0] > 0 && gpuC > 0) ? ("GPU " + gpuC + "°") : "GPU";
            final int gpuAlert = gpuC >= 68 ? 2 : (gpuC >= 56 ? 1 : 0);

            final float ramFrac = ram[2] > 0 ? Math.min(1f, ram[2] / 100f) : 0f;
            final String ramVal = ram[2] > 0 ? (ram[2] + "%") : "--";
            final int ramAlert = ram[2] >= 90 ? 2 : (ram[2] >= 80 ? 1 : 0);

            final float batFrac = batPct >= 0 ? Math.min(1f, batPct / 100f) : 0f;
            final String batVal = batPct >= 0 ? (batPct + "%") : "--";
            final String batSub = batC > 0 ? ("BAT " + batC + "°") : "BAT";
            final int batAlert = batC >= 46 ? 2 : (batC >= 42 ? 1 : 0);
            final float sparkVal = cpuPct >= 0 ? (cpuPct / 100f) : ramFrac;

            handler.post(() -> {
                if (destroyed) return;
                if (gaugeCpu != null) gaugeCpu.update(cpuFrac, cpuVal, cpuSub, cpuAlert);
                if (gaugeGpu != null) gaugeGpu.update(gpuFrac, gpuVal, gpuSub, gpuAlert);
                if (gaugeRam != null) gaugeRam.update(ramFrac, ramVal, "RAM", ramAlert);
                if (gaugeBat != null) gaugeBat.update(batFrac, batVal, batSub, batAlert);
                if (teleSparkline != null) teleSparkline.pushSample(sparkVal, Math.max(cpuAlert, batAlert));
            });
        });
    }

    private void renderGamingControls() {
        if (controlsStrip == null) return;
        controlsStrip.removeAllViews();
        boolean rooted = RootHandler.isRooted();
        boolean shz = ShizukuBridge.isReady();
        boolean privOk = rooted || shz;
        boolean canOverlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean fpsOn = privOk && (ProfileState.isAllCoresEnabled(this)
            || getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).getBoolean("fps_stability_lock", false));
        boolean sidebarOn = canOverlay && (FloatingMonitorService.sidebarRunning || FloatingMonitorService.sSidebarActive);
        android.app.NotificationManager dndNm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean hasDndPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
            || (dndNm != null && dndNm.isNotificationPolicyAccessGranted());
        boolean canDnd = privOk || hasDndPerm;
        boolean dndOn = canDnd && (ProfileState.isGamingBoostEnabled(this)
            || getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).getBoolean("dnd_blocked", false));
        int curHz = getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).getInt("refresh_hz", 60);

        addDockChip(R.drawable.ic_gs_fps, "FPS Lock", fpsOn, () -> {
            if (!rooted && !shz) { Toast.makeText(this, "Aktifkan Shizuku atau Root", Toast.LENGTH_SHORT).show(); return; }
            boolean next = !fpsOn;
            GameSpaceAudio.playUiClick(this, next);
            ProfileState.setAllCoresEnabled(this, next);
            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", next).apply();
            ProfileState.syncAllSurfaces(this);
            new Thread(() -> AntiFpsDropEngine.applyGameStability(this, next)).start();
            renderGamingControls();
        });

        addDockChip(R.drawable.ic_gs_hz, (panelMaxHz <= 65 || !privOk) ? "60 Hz" : (curHz + " Hz"), privOk && panelMaxHz > 65 && curHz > 60, () -> {
            if (!rooted && !shz) { Toast.makeText(this, "Aktifkan Shizuku atau Root", Toast.LENGTH_SHORT).show(); return; }
            if (panelMaxHz <= 65) { Toast.makeText(this, "Layar maksimal 60 Hz", Toast.LENGTH_SHORT).show(); return; }
            int nextHz = curHz <= 60 ? (panelMaxHz >= 115 ? 120 : panelMaxHz) : 60;
            GameSpaceAudio.playUiClick(this, nextHz > 60);
            getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).edit().putInt("refresh_hz", nextHz).apply();
            new Thread(() -> AdaptiveRefresh.setRate(nextHz)).start();
            ProfileState.syncAllSurfaces(this);
            renderGamingControls();
        });

        addDockChip(R.drawable.ic_game_deck, "Sidebar", sidebarOn, () -> {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Izinkan Tampil di Atas Aplikasi Lain", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean next = !sidebarOn;
            GameSpaceAudio.playUiClick(this, next);
            getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).edit().putBoolean("sidebar_enabled", next).apply();
            FloatingMonitorService.sSidebarActive = next;
            FloatingMonitorService.sidebarRunning = next;
            Intent svc = new Intent(this, FloatingMonitorService.class);
            svc.putExtra(FloatingMonitorService.EXTRA_SHOW_SIDEBAR, next);
            svc.putExtra(FloatingMonitorService.EXTRA_SHOW_HUD, FloatingMonitorService.hudRunning);
            if (next || FloatingMonitorService.hudRunning) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc); else startService(svc);
            } else {
                stopService(svc);
            }
            ProfileState.syncAllSurfaces(this);
            renderGamingControls();
        });

        addDockChip(R.drawable.ic_gs_dnd, "DND", dndOn, () -> {
            if (!canDnd) {
                Toast.makeText(this, "Aktifkan izin Jangan Ganggu, Shizuku, atau Root", Toast.LENGTH_SHORT).show();
                try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); } catch (Throwable ignored) {}
                return;
            }
            boolean next = !dndOn;
            GameSpaceAudio.playUiClick(this, next);
            ProfileState.setGamingBoostEnabled(this, next);
            getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).edit().putBoolean("dnd_blocked", next).apply();
            if (hasDndPerm && dndNm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    dndNm.setInterruptionFilter(next ? android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY : android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
                } catch (Throwable ignored) {}
            }
            ProfileState.syncAllSurfaces(this);
            if (privOk) new Thread(() -> AntiFpsDropEngine.setHeadsUpBlocked(next)).start();
            renderGamingControls();
        });

        addDockChip(R.drawable.ic_gs_ram, "Lega RAM", false, () -> {
            GameSpaceAudio.playUiClick(this, true);
            new Thread(() -> {
                String res = DailyPerfEngine.runPanicFreezeForFrozenList(this, getPackageName());
                handler.post(() -> {
                    if (!destroyed && res != null && !res.isEmpty()) Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
                });
            }).start();
        });

        boolean deskActive = privOk && AntiFpsDropEngine.isAospDesktopFlagsEnabled(this);
        addDockChip(R.drawable.ic_game_res, deskActive ? "AOSP Desk ON" : "AOSP Desk", deskActive, () -> {
            GameSpaceAudio.playUiClick(this, true);
            boolean nextState = !AntiFpsDropEngine.isAospDesktopFlagsEnabled(this);
            new Thread(() -> {
                boolean ok = AntiFpsDropEngine.toggleAospDesktopFlags(this, nextState);
                handler.post(() -> {
                    if (destroyed) return;
                    if (ok) {
                        Toast.makeText(this, nextState
                            ? "Flag AOSP Desktop & Freeform aktif (hubungkan layar eksternal / restart app)"
                            : "Flag AOSP Desktop & Freeform dinonaktifkan", Toast.LENGTH_SHORT).show();
                        renderGamingControls();
                    } else {
                        Toast.makeText(this, "Aktifkan Shizuku atau Root untuk toggle AOSP Desktop", Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        });
    }

    private void addDockChip(int iconRes, String label, boolean active, Runnable onClick) {
        LinearLayout chip = makeIconButton(
            iconRes, label,
            active ? COL_TEXT : COL_MUTED,
            active ? 0xFF242A34 : COL_ELEVATED,
            active ? 0xFFD0D7E2 : COL_BORDER,
            13, 11, 7
        );
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            onClick.run();
        });
        controlsStrip.addView(chip);
    }

    private TeleGaugeView addTeleGauge(LinearLayout parent, String label) {
        TeleGaugeView g = new TeleGaugeView(this, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        lp.leftMargin = dp(2);
        lp.rightMargin = dp(2);
        g.setLayoutParams(lp);
        parent.addView(g);
        return g;
    }

    private final class TeleGaugeView extends View {
        private final Paint cardP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint segIdleP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint segFillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lblP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF segRect = new RectF();
        private float progress = 0f;
        private String valueText = "--";
        private String subText;
        private int alertLevel = 0;

        TeleGaugeView(Context ctx, String label) {
            super(ctx);
            this.subText = label;
            cardP.setStyle(Paint.Style.FILL);
            cardP.setColor(0xFF14171D);

            strokeP.setStyle(Paint.Style.STROKE);
            strokeP.setStrokeWidth(dp(1.0f));
            strokeP.setColor(0xFF262B35);

            segIdleP.setStyle(Paint.Style.FILL);
            segIdleP.setColor(0xFF252A34);

            segFillP.setStyle(Paint.Style.FILL);
            segFillP.setColor(0xFF38BDF8);

            valP.setColor(COL_TEXT);
            valP.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10.5f, getResources().getDisplayMetrics()));
            valP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            valP.setFontFeatureSettings("tnum");
            valP.setTextAlign(Paint.Align.LEFT);

            lblP.setColor(COL_MUTED);
            lblP.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 7.5f, getResources().getDisplayMetrics()));
            lblP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            lblP.setTextAlign(Paint.Align.RIGHT);
        }

        void update(float frac, String val, String sub, int alert) {
            this.progress = Math.max(0f, Math.min(1f, frac));
            this.valueText = val != null ? val : "--";
            this.subText = sub != null ? sub : "";
            this.alertLevel = alert;
            if (alert >= 2) segFillP.setColor(0xFFF43F5E);
            else if (alert == 1) segFillP.setColor(0xFFF59E0B);
            else segFillP.setColor(0xFF38BDF8);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float ins = dp(0.6f);
            cardRect.set(ins, ins, w - ins, h - ins);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (cardRect.width() <= 8f) return;
            float r = dp(8f);
            canvas.drawRoundRect(cardRect, r, r, cardP);
            canvas.drawRoundRect(cardRect, r, r, strokeP);

            float padH = dp(6f);
            float textY = cardRect.top + dp(15f);
            canvas.drawText(valueText, cardRect.left + padH, textY, valP);
            canvas.drawText(subText, cardRect.right - padH, textY - dp(0.5f), lblP);

            int segs = 8;
            float barLeft = cardRect.left + padH;
            float barRight = cardRect.right - padH;
            float barW = Math.max(8f, barRight - barLeft);
            float gap = dp(2f);
            float segW = (barW - gap * (segs - 1)) / segs;
            float barTop = cardRect.bottom - dp(9.5f);
            float barBot = cardRect.bottom - dp(5f);
            int active = Math.round(progress * segs);
            if (progress > 0.01f && active == 0) active = 1;
            float sr = dp(1.5f);
            for (int i = 0; i < segs; i++) {
                float sx = barLeft + i * (segW + gap);
                segRect.set(sx, barTop, sx + segW, barBot);
                canvas.drawRoundRect(segRect, sr, sr, i < active ? segFillP : segIdleP);
            }
        }
    }

    private final class TeleSparklineView extends View {
        private final float[] samples = new float[24];
        private int count = 0;
        private final Paint gridP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final Path fillPath = new Path();

        TeleSparklineView(Context ctx) {
            super(ctx);
            gridP.setColor(0x22D0D7E2);
            gridP.setStrokeWidth(dp(0.7f));
            lineP.setStyle(Paint.Style.STROKE);
            lineP.setStrokeWidth(dp(1.6f));
            lineP.setStrokeCap(Paint.Cap.ROUND);
            lineP.setStrokeJoin(Paint.Join.ROUND);
            lineP.setColor(0xFFE6ECF4);
            fillP.setStyle(Paint.Style.FILL);
            fillP.setColor(0x20DCE3EC);
            dotP.setStyle(Paint.Style.FILL);
            dotP.setColor(0xFFFFFFFF);
        }

        void pushSample(float v, int alert) {
            float clamped = Math.max(0.05f, Math.min(1f, v));
            if (count < samples.length) {
                samples[count++] = clamped;
            } else {
                System.arraycopy(samples, 1, samples, 0, samples.length - 1);
                samples[samples.length - 1] = clamped;
            }
            if (alert >= 2) {
                lineP.setColor(0xFFEF4444);
                fillP.setColor(0x24EF4444);
            } else if (alert == 1) {
                lineP.setColor(0xFFF59E0B);
                fillP.setColor(0x24F59E0B);
            } else {
                lineP.setColor(0xFFE6ECF4);
                fillP.setColor(0x20DCE3EC);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 4 || h <= 4) return;
            float padY = dp(4f);
            float usableH = h - padY * 2f;
            canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, gridP);
            canvas.drawLine(0f, h - padY, w, h - padY, gridP);
            if (count < 2) return;
            linePath.reset();
            fillPath.reset();
            float stepX = w / (float) (samples.length - 1);
            float startX = w - (count - 1) * stepX;
            float lastX = startX;
            float lastY = h - padY;
            for (int i = 0; i < count; i++) {
                float x = startX + i * stepX;
                float y = (h - padY) - samples[i] * usableH;
                if (i == 0) {
                    linePath.moveTo(x, y);
                    fillPath.moveTo(x, h - padY);
                    fillPath.lineTo(x, y);
                } else {
                    linePath.lineTo(x, y);
                    fillPath.lineTo(x, y);
                }
                lastX = x;
                lastY = y;
            }
            fillPath.lineTo(lastX, h - padY);
            fillPath.close();
            canvas.drawPath(fillPath, fillP);
            canvas.drawPath(linePath, lineP);
            canvas.drawCircle(lastX, lastY, dp(2.1f), dotP);
        }
    }

}
