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
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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
import com.ilmi.termon.utils.Lang;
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
    private DockChipHolder chipFps, chipHz, chipSidebar, chipDnd, chipRam, chipDesk;
    private final List<ApplicationInfo> installedGames = new ArrayList<>();
    private final Map<String, Integer> gameAccentCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> gameLabelCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final android.util.LruCache<String, Drawable> gameIconCache = new android.util.LruCache<>(32);
    private TextView emptyGamesView;
    private AmbientBackdropLayout rootBackdrop;
    private int currentAmbientColor = 0xFF38BDF8;
    private ValueAnimator ambientAnim;
    private BottomSheetDialog activePresetDialog;
    private int selectedGameIdx = 0;
    private int panelMaxHz = 60;
    private boolean panelSupports90Hz = false;
    private int cardWidthPx = 0;
    private volatile boolean isLaunchingGame = false;
    private volatile long lastLaunchClickMs = 0L;
    private volatile Boolean liveAospDeskState = null;
    private volatile boolean destroyed = false;
    private volatile boolean activityVisible = false;
    private final java.util.concurrent.atomic.AtomicLong hzChangeGen = new java.util.concurrent.atomic.AtomicLong(0L);
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong> resChangeGenMap = new java.util.concurrent.ConcurrentHashMap<>();

    private long nextResGen(String pkg) {
        java.util.concurrent.atomic.AtomicLong counter = resChangeGenMap.get(pkg);
        if (counter == null) {
            java.util.concurrent.atomic.AtomicLong created = new java.util.concurrent.atomic.AtomicLong(0L);
            java.util.concurrent.atomic.AtomicLong existing = resChangeGenMap.putIfAbsent(pkg, created);
            counter = existing != null ? existing : created;
        }
        return counter.incrementAndGet();
    }

    private long currentResGen(String pkg) {
        java.util.concurrent.atomic.AtomicLong counter = resChangeGenMap.get(pkg);
        return counter != null ? counter.get() : 0L;
    }
    private final java.util.concurrent.atomic.AtomicLong deskChangeGen = new java.util.concurrent.atomic.AtomicLong(0L);
    private final java.util.concurrent.atomic.AtomicBoolean ramFreeInFlight = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Map<String, Float> committedResMap = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Integer> committedDispMap = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile int committedHz = -1;
    private volatile Boolean committedDesk = null;

    private final BroadcastReceiver syncReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!destroyed) {
                handler.post(() -> {
                    if (!destroyed && !isFinishing() && !isDestroyed()) renderGamingControls();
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
    private final java.util.concurrent.ExecutorService actionExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "gs-action");
            t.setDaemon(true);
            return t;
        });

    private final Runnable telemetryLoop = new Runnable() {
        @Override
        public void run() {
            if (destroyed || isFinishing() || isDestroyed()) return;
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

    private void styleBox(GradientDrawable gd, int fill, int stroke) {
        if (gd == null) return;
        gd.setColor(fill);
        gd.setStroke(stroke != 0 ? dp(1) : 0, stroke);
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
        panelSupports90Hz = ShizukuBridge.panelSupportsHz(this, 90);
        GameSpaceAudio.preload(this);

        try {
            IntentFilter f = new IntentFilter("com.ilmi.termon.ACTION_SYNC_SURFACES");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(syncReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(syncReceiver, f);
            }
        } catch (Throwable ignored) {}

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        cardWidthPx = Math.min(dp(360), Math.max(dp(240), Math.min(screenW - dp(32), Math.round(screenW * 0.54f))));

        rootBackdrop = new AmbientBackdropLayout(this);
        final FrameLayout rootWrap = rootBackdrop;

        LinearLayout consoleRoot = new LinearLayout(this);
        consoleRoot.setOrientation(LinearLayout.VERTICAL);
        consoleRoot.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        consoleRoot.setPadding(dp(16), dp(8), dp(16), dp(8));
        rootWrap.addView(consoleRoot);

        ViewCompat.setOnApplyWindowInsetsListener(consoleRoot, (v, insets) -> {
            androidx.core.graphics.Insets cut = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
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
        btnBack.setText(Lang.t(this, "‹  Exit", "‹  Keluar"));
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
        tvEngineStatus.setText(rNow ? "ROOT" : (sNow ? "SHIZUKU" : Lang.t(this, "STANDARD", "STANDAR")));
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

        emptyGamesView = new TextView(this);
        emptyGamesView.setText(Lang.t(this, "No games detected yet. Add games from App Profiles in Settings.", "Belum ada game terdeteksi. Tambah game dari Profil Aplikasi di Pengaturan."));
        emptyGamesView.setTextColor(COL_MUTED);
        emptyGamesView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        emptyGamesView.setGravity(Gravity.CENTER);
        emptyGamesView.setPadding(dp(20), dp(20), dp(20), dp(20));
        emptyGamesView.setBackground(box(COL_SURFACE, COL_BORDER, 10f));
        emptyGamesView.setVisibility(View.GONE);
        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.gravity = Gravity.CENTER;
        stageWrap.addView(emptyGamesView, elp);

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
        loadInstalledGamesAsync();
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
        committedHz = getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).getInt("refresh_hz", 60);
        handler.removeCallbacks(telemetryLoop);
        handler.post(telemetryLoop);
        android.content.SharedPreferences sbSp = getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE);
        boolean needRatioReset = sbSp.getBoolean("ratio43_active", false);
        boolean needResReset = sbSp.getBoolean("res_downscaled", false);
        if ((needRatioReset || needResReset)
                && !isLaunchingGame
                && !ShizukuBridge.isWithinDisplayGraceWindow(this)) {
            final Context appCtx = getApplicationContext();
            if (!actionExecutor.isShutdown()) {
                actionExecutor.execute(() -> {
                    if (needRatioReset) ShizukuBridge.applyRatio43(appCtx, false);
                    if (needResReset) ShizukuBridge.applySafeResolutionDownscale(appCtx, false);
                });
            }
        }
        boolean canOverlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        if (!canOverlay) {
            FloatingMonitorService.sSidebarActive = false;
            FloatingMonitorService.sidebarRunning = false;
            getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).edit().putBoolean("sidebar_enabled", false).apply();
        }
        android.app.NotificationManager dndNm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && dndNm != null && dndNm.isNotificationPolicyAccessGranted()) {
            boolean sysDnd = dndNm.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
            boolean prefDnd = getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).getBoolean("dnd_blocked", false);
            if (prefDnd != sysDnd) {
                getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).edit().putBoolean("dnd_blocked", sysDnd).apply();
                ProfileState.setGamingBoostEnabled(this, sysDnd);
            }
        }
        refreshLiveDesktopFlagStateAsync();
        updateSfxButton();
        renderGamingControls();
        if (carouselAdapter != null) carouselAdapter.notifyDataSetChanged();
        if (!installedGames.isEmpty() && selectedGameIdx >= 0 && selectedGameIdx < installedGames.size()) {
            updateAmbientForIndex(selectedGameIdx, false);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        cardWidthPx = Math.min(dp(360), Math.max(dp(240), Math.min(screenW - dp(32), Math.round(screenW * 0.54f))));
        if (gameCarousel != null) {
            int sidePad = Math.max(dp(12), (screenW - cardWidthPx) / 2 - dp(16));
            gameCarousel.setPadding(sidePad, dp(4), sidePad, dp(4));
            if (carouselAdapter != null) {
                carouselAdapter.notifyDataSetChanged();
            }
            gameCarousel.post(this::applyCoverflowTransform);
        }
    }

    private void refreshLiveDesktopFlagStateAsync() {
        if (destroyed || teleExecutor.isShutdown()) return;
        if (!RootHandler.isRooted() && !ShizukuBridge.isReady()) {
            liveAospDeskState = null;
            return;
        }
        teleExecutor.execute(() -> {
            Boolean live = ShizukuBridge.readDesktopSystemFlagsState();
            if (live != null) {
                liveAospDeskState = live;
                committedDesk = live;
                getSharedPreferences("termon_desktop_flags", MODE_PRIVATE).edit().putBoolean("aosp_desk_on", live).apply();
                handler.post(() -> {
                    if (!destroyed && !isFinishing() && !isDestroyed()) renderGamingControls();
                });
            }
        });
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
        float camDist = 14000f * getResources().getDisplayMetrics().density;
        int count = gameCarousel.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = gameCarousel.getChildAt(i);
            float childCenter = (child.getLeft() + child.getRight()) * 0.5f;
            float norm = Math.max(-1f, Math.min(1f, (childCenter - rvCenter) / denom));
            float dist = Math.abs(norm);
            float eased = dist * dist * (3f - 2f * dist);
            float scale = 1.0f - 0.10f * eased;
            float alpha = 1.0f - 0.44f * eased;
            child.setCameraDistance(camDist);
            child.setRotationY(-norm * 10f);
            child.setScaleX(scale);
            child.setScaleY(scale);
            child.setTranslationY(dp(8) * eased);
            child.setAlpha(alpha);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                child.setTranslationZ((1f - eased) * dp(12));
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

        GameSpaceAudio.playStartupChime(this);

        final FrameLayout overlay = new FrameLayout(this) {
            private final Paint railP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint progressP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private long startNanos = 0L;
            private float animT = 0f;
            private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (destroyed || dismissed[0]) return;
                    if (startNanos == 0L) startNanos = frameTimeNanos;
                    float rawT = Math.min(1f, (frameTimeNanos - startNanos) / 920_000_000f);
                    animT = SMOOTH_OUT.getInterpolation(rawT);
                    invalidate();
                    if (rawT < 1f) {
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
                float fadeOut = animT > 0.84f ? ((animT - 0.84f) / 0.16f) : 0f;
                float vis = 1f - (fadeOut * fadeOut);

                canvas.drawColor(COL_BG);

                float barW = Math.min(gw * 0.26f, dp(132));
                float barY = gh * 0.84f;
                float prog = Math.min(1f, animT);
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
            overlay.animate().alpha(0f).setDuration(220L).setInterpolator(SMOOTH_OUT).withLayer().withEndAction(() -> {
                try { rootWrap.removeView(overlay); } catch (Throwable ignored) {}
            }).start();
            content.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(240L).setInterpolator(SMOOTH_OUT).withLayer().start();
        };

        overlay.setOnClickListener(v -> {
            GameSpaceAudio.cancelStartupChime(GameSpaceActivity.this);
            finishIntro.run();
        });
        handler.postDelayed(finishIntro, 920L);
        return overlay;
    }

    private void loadInstalledGamesAsync() {
        final Context appCtx = getApplicationContext();
        new Thread(() -> {
            PackageManager pm = appCtx.getPackageManager();
            List<ApplicationInfo> found = new ArrayList<>();
            Map<String, String> labels = new HashMap<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai == null || ai.packageName == null) continue;
                if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
                if (GameDetector.isGamePackage(appCtx, ai.packageName)) {
                    found.add(ai);
                    labels.put(ai.packageName, String.valueOf(pm.getApplicationLabel(ai)));
                }
            }
            Collections.sort(found, (a, b) -> {
                String la = labels.get(a.packageName);
                String lb = labels.get(b.packageName);
                return (la != null ? la : "").compareToIgnoreCase(lb != null ? lb : "");
            });
            for (ApplicationInfo ai : found) {
                try {
                    Drawable ic = pm.getApplicationIcon(ai);
                    if (ic != null) {
                        gameIconCache.put(ai.packageName, ic);
                        computeGameAccentColor(ai.packageName, ic);
                    }
                } catch (Throwable ignored) {}
            }
            handler.post(() -> {
                if (destroyed || isFinishing() || isDestroyed()) return;
                installedGames.clear();
                installedGames.addAll(found);
                gameLabelCache.clear();
                gameLabelCache.putAll(labels);
                if (selectedGameIdx >= installedGames.size()) selectedGameIdx = 0;
                if (emptyGamesView != null) emptyGamesView.setVisibility(installedGames.isEmpty() ? View.VISIBLE : View.GONE);
                if (gameCarousel != null) gameCarousel.setVisibility(installedGames.isEmpty() ? View.GONE : View.VISIBLE);
                if (carouselAdapter != null) carouselAdapter.notifyDataSetChanged();
                if (!installedGames.isEmpty()) {
                    updateAmbientForIndex(selectedGameIdx, false);
                    if (gameCarousel != null) gameCarousel.post(this::applyCoverflowTransform);
                }
            });
        }, "gs-scan").start();
    }

    private Drawable tintedIcon(int resId, int color) {
        Drawable d = ContextCompat.getDrawable(this, resId);
        if (d == null) return null;
        Drawable mut = d.mutate();
        mut.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return mut;
    }

    private static final class IconButtonHolder {
        final LinearLayout root;
        final ImageView icon;
        final TextView label;
        final GradientDrawable bg;
        final int iconRes;

        IconButtonHolder(LinearLayout root, ImageView icon, TextView label, GradientDrawable bg, int iconRes) {
            this.root = root;
            this.icon = icon;
            this.label = label;
            this.bg = bg;
            this.iconRes = iconRes;
        }
    }

    private IconButtonHolder createIconButtonHolder(int iconRes, String text, int textColor, int bgFill, int strokeColor, int iconDp, int padH, int padV) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        GradientDrawable bg = box(bgFill, strokeColor, 7f);
        btn.setBackground(bg);
        ImageView iv = null;
        if (iconRes != 0) {
            iv = new ImageView(this);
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
        return new IconButtonHolder(btn, iv, tv, bg, iconRes);
    }

    private void updateIconButtonHolder(IconButtonHolder h, String text, int textColor, int bgFill, int strokeColor, float alpha) {
        if (h == null) return;
        h.label.setText(text);
        h.label.setTextColor(textColor);
        if (h.icon != null) {
            h.icon.setColorFilter(textColor, PorterDuff.Mode.SRC_IN);
        }
        styleBox(h.bg, bgFill, strokeColor);
        h.root.setAlpha(alpha);
    }

    private LinearLayout makeIconButton(int iconRes, String text, int textColor, int bgFill, int strokeColor, int iconDp, int padH, int padV) {
        return createIconButtonHolder(iconRes, text, textColor, bgFill, strokeColor, iconDp, padH, padV).root;
    }

    private static int mixColor(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio);
        int g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio);
        int b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio);
        return Color.argb(Color.alpha(base), r, g, b);
    }

    private static int mixColorHsv(int startColor, int endColor, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        float[] a = new float[3];
        float[] b = new float[3];
        Color.colorToHSV(startColor, a);
        Color.colorToHSV(endColor, b);
        float dh = b[0] - a[0];
        if (dh > 180f) dh -= 360f;
        else if (dh < -180f) dh += 360f;
        float[] out = new float[3];
        out[0] = (a[0] + dh * t + 360f) % 360f;
        out[1] = a[1] + (b[1] - a[1]) * t;
        out[2] = a[2] + (b[2] - a[2]) * t;
        int alpha = Math.round(Color.alpha(startColor) + (Color.alpha(endColor) - Color.alpha(startColor)) * t);
        return Color.HSVToColor(alpha, out);
    }

    private int computeGameAccentColor(String pkg, Drawable d) {
        if (pkg == null) return 0xFF38BDF8;
        Integer cached = gameAccentCache.get(pkg);
        if (cached != null) return cached;
        int fallback = 0xFF38BDF8;
        Bitmap bmp = null;
        try {
            if (d != null) {
                int sz = 24;
                bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                boolean drawn = false;
                if (d instanceof BitmapDrawable) {
                    Bitmap srcBmp = ((BitmapDrawable) d).getBitmap();
                    if (srcBmp != null && !srcBmp.isRecycled()) {
                        c.drawBitmap(srcBmp, null, new Rect(0, 0, sz, sz), null);
                        drawn = true;
                    }
                }
                if (!drawn) {
                    Drawable.ConstantState cs = d.getConstantState();
                    if (cs != null) {
                        Drawable copy = cs.newDrawable().mutate();
                        copy.setBounds(0, 0, sz, sz);
                        copy.draw(c);
                        drawn = true;
                    }
                }
                if (drawn) {
                    final int buckets = 18;
                    float[] weightSum = new float[buckets];
                    float[] cosSum = new float[buckets];
                    float[] sinSum = new float[buckets];
                    float[] satSum = new float[buckets];
                    float[] valSum = new float[buckets];
                    float[] hsv = new float[3];
                    for (int y = 2; y < sz - 2; y += 2) {
                        for (int x = 2; x < sz - 2; x += 2) {
                            int px = bmp.getPixel(x, y);
                            if (Color.alpha(px) < 180) continue;
                            Color.colorToHSV(px, hsv);
                            if (hsv[1] < 0.22f || hsv[2] < 0.22f) continue;
                            int bIdx = ((int) (hsv[0] / 20f)) % buckets;
                            if (bIdx < 0) bIdx += buckets;
                            float w = 0.5f + hsv[1] * 1.2f + hsv[2] * 0.45f;
                            double rad = Math.toRadians(hsv[0]);
                            weightSum[bIdx] += w;
                            cosSum[bIdx] += (float) (Math.cos(rad) * w);
                            sinSum[bIdx] += (float) (Math.sin(rad) * w);
                            satSum[bIdx] += hsv[1] * w;
                            valSum[bIdx] += hsv[2] * w;
                        }
                    }
                    int bestBucket = -1;
                    float bestWeight = 0f;
                    for (int i = 0; i < buckets; i++) {
                        if (weightSum[i] > bestWeight) {
                            bestWeight = weightSum[i];
                            bestBucket = i;
                        }
                    }
                    if (bestBucket >= 0 && bestWeight > 0f) {
                        float meanHue = (float) Math.toDegrees(Math.atan2(sinSum[bestBucket], cosSum[bestBucket]));
                        if (meanHue < 0f) meanHue += 360f;
                        float meanSat = satSum[bestBucket] / bestWeight;
                        float meanVal = valSum[bestBucket] / bestWeight;
                        hsv[0] = meanHue;
                        hsv[1] = Math.max(0.42f, Math.min(0.78f, meanSat));
                        hsv[2] = Math.max(0.58f, Math.min(0.88f, meanVal));
                        fallback = Color.HSVToColor(0xFF, hsv);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
        gameAccentCache.put(pkg, fallback);
        return fallback;
    }

    private int getGameAccentColor(ApplicationInfo ai) {
        if (ai == null || ai.packageName == null) return 0xFF38BDF8;
        Integer cached = gameAccentCache.get(ai.packageName);
        if (cached != null) return cached;
        return 0xFF38BDF8;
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
            currentAmbientColor = mixColorHsv(start, target, f);
            rootBackdrop.setAmbientColor(currentAmbientColor);
        });
        ambientAnim.start();
    }

    private final class AmbientBackdropLayout extends FrameLayout {
        private final Paint bgBaseP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint topTintP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint emberSpotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint vignetteP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int ambientColor = 0xFF38BDF8;

        AmbientBackdropLayout(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            lineP.setStyle(Paint.Style.STROKE);
            lineP.setStrokeWidth(dp(1f));
            applyColorFilter(ambientColor);
        }

        private void applyColorFilter(int color) {
            int opaque = (color & 0x00FFFFFF) | 0xFF000000;
            PorterDuffColorFilter cf = new PorterDuffColorFilter(opaque, PorterDuff.Mode.SRC_IN);
            topTintP.setColorFilter(cf);
            emberSpotP.setColorFilter(cf);
            lineP.setColorFilter(cf);
        }

        void setAmbientColor(int color) {
            if (this.ambientColor == color) return;
            this.ambientColor = color;
            applyColorFilter(color);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int gw, int gh, int oldw, int oldh) {
            super.onSizeChanged(gw, gh, oldw, oldh);
            if (gw <= 0 || gh <= 0) return;
            bgBaseP.setShader(new LinearGradient(
                0f, 0f, gw, gh,
                new int[]{COL_BG, COL_BG, 0xFF07080A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            topTintP.setShader(new LinearGradient(
                0f, 0f, gw, gh,
                new int[]{0x16FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.55f}, Shader.TileMode.CLAMP));
            emberSpotP.setShader(new RadialGradient(
                gw * 0.5f, gh * 0.42f, Math.max(gw, gh) * 0.58f,
                new int[]{0x2EFFFFFF, 0x10FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            vignetteP.setShader(new LinearGradient(
                0f, gh * 0.72f, 0f, gh,
                new int[]{0x00000000, 0x26080A0D, 0x52050608},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            float hy = gh * 0.81f;
            lineP.setShader(new LinearGradient(
                gw * 0.06f, hy, gw * 0.94f, hy,
                new int[]{0x00FFFFFF, 0x2AFFFFFF, 0x2AFFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.18f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int gw = getWidth();
            int gh = getHeight();
            if (gw <= 0 || gh <= 0) return;
            canvas.drawRect(0, 0, gw, gh, bgBaseP);
            canvas.drawRect(0, 0, gw, gh, topTintP);
            canvas.drawRect(0, 0, gw, gh, emberSpotP);
            canvas.drawRect(0, gh * 0.72f, gw, gh, vignetteP);
            float hy = gh * 0.81f;
            canvas.drawLine(gw * 0.06f, hy, gw * 0.94f, hy, lineP);
        }
    }

    private class ChamferedGameCard extends LinearLayout {
        private final RectF borderRect = new RectF();
        private final Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint topSpecP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint washBaseP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint washTintP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float cornerRadius;
        private final int touchSlop;
        private int cardAccent = 0xFF38BDF8;
        private float downX = 0f;
        private float downY = 0f;

        ChamferedGameCard() {
            super(GameSpaceActivity.this);
            setWillNotDraw(false);
            setOrientation(VERTICAL);
            cornerRadius = dp(18);
            touchSlop = ViewConfiguration.get(GameSpaceActivity.this).getScaledTouchSlop();
            borderP.setStyle(Paint.Style.STROKE);
            borderP.setStrokeWidth(dp(1.1f));
            borderP.setColor(0xFF282D38);
            topSpecP.setStyle(Paint.Style.STROKE);
            topSpecP.setStrokeWidth(dp(1.2f));
            topSpecP.setStrokeCap(Paint.Cap.ROUND);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadius);
                    }
                });
                setClipToOutline(true);
            }
            applyAccentTint(cardAccent);
        }

        private boolean isOffCenterCard() {
            if (gameCarousel == null) return false;
            int pos = gameCarousel.getChildAdapterPosition(this);
            return pos != RecyclerView.NO_POSITION && pos != selectedGameIdx;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && isOffCenterCard()) {
                downX = ev.getX();
                downY = ev.getY();
                return true;
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (isOffCenterCard()) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = ev.getX();
                    downY = ev.getY();
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (Math.hypot(dx, dy) <= touchSlop && gameCarousel != null) {
                        int pos = gameCarousel.getChildAdapterPosition(this);
                        if (pos != RecyclerView.NO_POSITION) {
                            HapticFeedback.tap(this);
                            gameCarousel.smoothScrollToPosition(pos);
                        }
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        private void applyAccentTint(int color) {
            borderP.setColor(mixColor(0xFF242833, color, 0.28f));
            int opaque = (color & 0x00FFFFFF) | 0xFF000000;
            PorterDuffColorFilter cf = new PorterDuffColorFilter(opaque, PorterDuff.Mode.SRC_IN);
            washTintP.setColorFilter(cf);
            topSpecP.setColorFilter(cf);
        }

        void setCardAccent(int color) {
            if (this.cardAccent == color) return;
            this.cardAccent = color;
            applyAccentTint(color);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float ins = borderP.getStrokeWidth() * 0.5f;
            borderRect.set(ins, ins, w - ins, h - ins);
            washBaseP.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{0xF5161A23, 0xF511141B, 0xFA0B0D11},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            washTintP.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{0x29FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.52f}, Shader.TileMode.CLAMP));
            float specL = cornerRadius + dp(6);
            float specR = Math.max(specL + 1f, w - cornerRadius - dp(6));
            float specY = ins + dp(0.6f);
            topSpecP.setShader(new LinearGradient(
                specL, specY, specR, specY,
                new int[]{0x00FFFFFF, 0x68FFFFFF, 0x68FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.22f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            canvas.drawRect(0, 0, w, h, washBaseP);
            canvas.drawRect(0, 0, w, h, washTintP);
            super.dispatchDraw(canvas);
            float ins = borderP.getStrokeWidth() * 0.5f;
            float innerR = Math.max(0f, cornerRadius - ins);
            canvas.drawRoundRect(borderRect, innerR, innerR, borderP);
            float specL = cornerRadius + dp(6);
            float specR = w - cornerRadius - dp(6);
            if (specR > specL) {
                canvas.drawLine(specL, ins + dp(0.6f), specR, ins + dp(0.6f), topSpecP);
            }
        }
    }

    private class GameCardHolder extends RecyclerView.ViewHolder {
        final ChamferedGameCard card;
        final FrameLayout iconFrame;
        final GradientDrawable iconFrameBg;
        final ImageView ivIcon;
        final TextView tvIndex;
        final TextView tvName;
        final LinearLayout summaryRow;
        final TextView[] summaryChips = new TextView[3];
        final GradientDrawable[] summaryBgs = new GradientDrawable[3];
        final LinearLayout modeRow;
        final TextView[] modePills = new TextView[4];
        final GradientDrawable[] modeBgs = new GradientDrawable[4];
        final LinearLayout quickRow;
        final IconButtonHolder boostBtn;
        final IconButtonHolder hzBtn;
        final IconButtonHolder dispBtn;
        final LinearLayout resRow;
        final TextView[] resPills = new TextView[4];
        final GradientDrawable[] resBgs = new GradientDrawable[4];
        final LinearLayout btnPlay;
        final GradientDrawable playBg;
        final ImageView playIc;
        final TextView playTv;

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
            iconFrameBg = box(0xFF1A1E26, 0x33FFFFFF, 14f);
            iconFrame.setBackground(iconFrameBg);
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
            summaryRow.setClickable(true);
            LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srlp.topMargin = dp(4);
            summaryRow.setLayoutParams(srlp);
            for (int i = 0; i < 3; i++) {
                TextView chip = new TextView(GameSpaceActivity.this);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                chip.setTypeface(null, Typeface.BOLD);
                chip.setSingleLine(true);
                chip.setFontFeatureSettings("tnum");
                chip.setPadding(dp(9), dp(4), dp(9), dp(4));
                GradientDrawable bg = box(COL_ELEVATED, COL_BORDER, 7f);
                chip.setBackground(bg);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(6);
                chip.setLayoutParams(clp);
                summaryChips[i] = chip;
                summaryBgs[i] = bg;
                summaryRow.addView(chip);
            }
            info.addView(summaryRow);

            heroRow.addView(info);

            ScrollView cardScroll = new ScrollView(GameSpaceActivity.this);
            cardScroll.setFillViewport(true);
            cardScroll.setVerticalScrollBarEnabled(false);
            cardScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            cardScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout scrollInner = new LinearLayout(GameSpaceActivity.this);
            scrollInner.setOrientation(LinearLayout.VERTICAL);
            scrollInner.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            scrollInner.addView(heroRow);

            TextView presetLbl = new TextView(GameSpaceActivity.this);
            presetLbl.setText(Lang.t(GameSpaceActivity.this, "GAME PRESET", "PRESET GAME"));
            presetLbl.setTextColor(COL_MUTED);
            presetLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
            presetLbl.setTypeface(null, Typeface.BOLD);
            presetLbl.setLetterSpacing(0.12f);
            LinearLayout.LayoutParams pllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pllp.topMargin = dp(8);
            pllp.bottomMargin = dp(4);
            presetLbl.setLayoutParams(pllp);
            scrollInner.addView(presetLbl);

            modeRow = new LinearLayout(GameSpaceActivity.this);
            modeRow.setOrientation(LinearLayout.HORIZONTAL);
            modeRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            String[] mLabels = {"Global", Lang.t(GameSpaceActivity.this, "Cooling", "Cooling"), Lang.t(GameSpaceActivity.this, "Balanced", "Balanced"), "Turbo"};
            for (int i = 0; i < 4; i++) {
                TextView mp = new TextView(GameSpaceActivity.this);
                mp.setText(mLabels[i]);
                mp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                mp.setTypeface(null, Typeface.BOLD);
                mp.setGravity(Gravity.CENTER);
                mp.setSingleLine(true);
                mp.setPadding(dp(4), dp(7), dp(4), dp(7));
                GradientDrawable bg = box(COL_ELEVATED, COL_BORDER, 7f);
                mp.setBackground(bg);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 3) mlp.rightMargin = dp(5);
                mp.setLayoutParams(mlp);
                AnimationHelper.attachPressScale(mp);
                modePills[i] = mp;
                modeBgs[i] = bg;
                modeRow.addView(mp);
            }
            scrollInner.addView(modeRow);

            quickRow = new LinearLayout(GameSpaceActivity.this);
            quickRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams qrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qrlp.topMargin = dp(6);
            quickRow.setLayoutParams(qrlp);

            boostBtn = createIconButtonHolder(R.drawable.ic_gs_turbo, Lang.t(GameSpaceActivity.this, "Boost: ON", "Boost: Aktif"), COL_TEXT, COL_ACCENT_SURFACE, COL_TITANIUM, 10, 6, 6);
            LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
            bblp.rightMargin = dp(5);
            boostBtn.root.setLayoutParams(bblp);
            quickRow.addView(boostBtn.root);

            hzBtn = createIconButtonHolder(R.drawable.ic_gs_hz, "Auto Hz", COL_MUTED, COL_ELEVATED, COL_BORDER, 10, 6, 6);
            LinearLayout.LayoutParams hzlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f);
            hzlp.rightMargin = dp(5);
            hzBtn.root.setLayoutParams(hzlp);
            quickRow.addView(hzBtn.root);

            dispBtn = createIconButtonHolder(R.drawable.ic_game_res, "iPad View", COL_MUTED, COL_ELEVATED, COL_BORDER, 10, 6, 6);
            dispBtn.root.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
            quickRow.addView(dispBtn.root);
            scrollInner.addView(quickRow);

            resRow = new LinearLayout(GameSpaceActivity.this);
            resRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams reslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            reslp.topMargin = dp(6);
            resRow.setLayoutParams(reslp);
            String[] rNames = {"100%", "0.75x", "0.65x", "0.50x"};
            for (int i = 0; i < 4; i++) {
                TextView rp = new TextView(GameSpaceActivity.this);
                rp.setText(rNames[i]);
                rp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                rp.setTypeface(null, Typeface.BOLD);
                rp.setGravity(Gravity.CENTER);
                rp.setSingleLine(true);
                rp.setPadding(dp(4), dp(6), dp(4), dp(6));
                GradientDrawable bg = box(COL_ELEVATED, COL_BORDER, 7f);
                rp.setBackground(bg);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 3) plp.rightMargin = dp(5);
                rp.setLayoutParams(plp);
                AnimationHelper.attachPressScale(rp);
                resPills[i] = rp;
                resBgs[i] = bg;
                resRow.addView(rp);
            }
            scrollInner.addView(resRow);

            cardScroll.addView(scrollInner);
            card.addView(cardScroll);

            btnPlay = new LinearLayout(GameSpaceActivity.this);
            btnPlay.setOrientation(LinearLayout.HORIZONTAL);
            btnPlay.setGravity(Gravity.CENTER);
            btnPlay.setPadding(dp(14), dp(8), dp(16), dp(8));
            playBg = box(COL_GLOSS_HI, 0xFFFFFFFF, 10f);
            btnPlay.setBackground(playBg);
            LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
            bplp.topMargin = dp(8);
            btnPlay.setLayoutParams(bplp);
            playIc = new ImageView(GameSpaceActivity.this);
            playIc.setImageDrawable(tintedIcon(R.drawable.ic_gs_play, COL_GLOSS_INK));
            LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(dp(14), dp(14));
            pilp.rightMargin = dp(6);
            playIc.setLayoutParams(pilp);
            btnPlay.addView(playIc);
            playTv = new TextView(GameSpaceActivity.this);
            playTv.setText(Lang.t(GameSpaceActivity.this, "PLAY", "MAINKAN"));
            playTv.setTextColor(COL_GLOSS_INK);
            playTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            playTv.setTypeface(null, Typeface.BOLD);
            playTv.setLetterSpacing(0.08f);
            btnPlay.addView(playTv);
            AnimationHelper.attachPressScale(btnPlay);
            card.addView(btnPlay);
        }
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
        tvSub.setText(Lang.t(this, "PER-GAME CONSOLE PRESET", "PRESET KONSOL PER-GAME"));
        tvSub.setTextColor(accent);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        tvSub.setTypeface(null, Typeface.BOLD);
        tvSub.setLetterSpacing(0.10f);
        hdrInfo.addView(tvSub);
        header.addView(hdrInfo);

        TextView btnClose = new TextView(this);
        btnClose.setText(Lang.t(this, "Done", "Selesai"));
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

            TextView lblMode = makeSheetLabel(Lang.t(this, "PERFORMANCE MODE", "MODE PERFORMA"));
            contentCol.addView(lblMode);
            LinearLayout presetModeRow = new LinearLayout(this);
            presetModeRow.setOrientation(LinearLayout.HORIZONTAL);
            int savedMode = ShizukuBridge.getSavedGameMode(this, pkg);
            int[] mVals = {-1, 1, 2, 3};
            String[] mLabels = {"Global", Lang.t(this, "Cooling", "Cooling"), Lang.t(this, "Balanced", "Balanced"), "Turbo"};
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
                    refreshVisibleCardInPlace(adapterPos);
                    rebuildRef[0].run();
                });
                presetModeRow.addView(mp);
            }
            contentCol.addView(presetModeRow);

            boolean hasPriv = RootHandler.isRooted() || ShizukuBridge.isReady();
            boolean supRes = ShizukuBridge.supportsPerGameResolution();
            int curDispMode = ShizukuBridge.getSavedGameDisplayMode(this, pkg);
            boolean dispActive = hasPriv && curDispMode != ShizukuBridge.DISPLAY_MODE_NORMAL;
            float curRes = supRes ? ShizukuBridge.getSavedGameResolution(this, pkg) : 1.0f;
            boolean resDown = supRes && curRes < 0.99f;

            contentCol.addView(makeSheetLabel(supRes ? Lang.t(this, "ASPECT RATIO & RENDER RESOLUTION", "RASIO LAYAR & RESOLUSI RENDER") : Lang.t(this, "ASPECT RATIO & GAME OPTIMIZATION", "RASIO LAYAR & OPTIMASI GAME")));
            LinearLayout dispRow = new LinearLayout(this);
            dispRow.setOrientation(LinearLayout.HORIZONTAL);
            dispRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout normBtn = makeIconButton(
                0, "Normal",
                !dispActive ? COL_TEXT : COL_MUTED,
                !dispActive ? COL_ACCENT_SURFACE : COL_ELEVATED,
                !dispActive ? COL_TITANIUM : COL_BORDER,
                10, 10, 8
            );
            LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nblp.rightMargin = dp(6);
            normBtn.setLayoutParams(nblp);
            normBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                GameSpaceAudio.playUiClick(this, false);
                ShizukuBridge.setSavedGameDisplayMode(this, pkg, ShizukuBridge.DISPLAY_MODE_NORMAL);
                committedDispMap.put(pkg, ShizukuBridge.DISPLAY_MODE_NORMAL);
                refreshVisibleCardInPlace(adapterPos);
                rebuildRef[0].run();
            });
            dispRow.addView(normBtn);

            LinearLayout tabBtn = makeIconButton(
                R.drawable.ic_game_res,
                hasPriv ? "iPad View" : "iPad (Shizuku/Root)",
                (dispActive && hasPriv) ? COL_TEXT : COL_MUTED,
                (dispActive && hasPriv) ? COL_ACCENT_SURFACE : COL_ELEVATED,
                (dispActive && hasPriv) ? COL_TITANIUM : COL_BORDER,
                11, 9, 8
            );
            tabBtn.setAlpha(hasPriv ? 1f : 0.45f);
            tabBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabBtn.setOnClickListener(v -> {
                if (!RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                    Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for iPad View", "Aktifkan Shizuku atau Root untuk iPad View"), Toast.LENGTH_SHORT).show();
                    return;
                }
                HapticFeedback.tap(v);
                GameSpaceAudio.playUiClick(this, true);
                final float prevRes = ShizukuBridge.getSavedGameResolution(this, pkg);
                final int prevDisp = ShizukuBridge.getSavedGameDisplayMode(this, pkg);
                committedResMap.putIfAbsent(pkg, prevRes);
                committedDispMap.putIfAbsent(pkg, prevDisp);
                ShizukuBridge.setSavedGameDisplayMode(this, pkg, ShizukuBridge.DISPLAY_MODE_TABLET);
                boolean hadDownscale = supRes && prevRes < 0.99f;
                if (hadDownscale) {
                    getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                    final long gen = nextResGen(pkg);
                    if (!actionExecutor.isShutdown()) {
                        actionExecutor.execute(() -> {
                            if (destroyed || currentResGen(pkg) != gen) return;
                            String err = ShizukuBridge.setPerGameResolutionWithVerify(this, pkg, 1.0f);
                            handler.post(() -> {
                                if (destroyed || isFinishing() || isDestroyed() || currentResGen(pkg) != gen) return;
                                if (err != null && !err.isEmpty()) {
                                    Float cResObj = committedResMap.get(pkg);
                                    float rbRes = cResObj != null ? cResObj : prevRes;
                                    Integer cDispObj = committedDispMap.get(pkg);
                                    int rbDisp = cDispObj != null ? cDispObj : prevDisp;
                                    if (rbRes >= 0.99f) {
                                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                                    } else {
                                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, rbRes).apply();
                                    }
                                    ShizukuBridge.setSavedGameDisplayMode(this, pkg, rbDisp);
                                    Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                                } else {
                                    committedResMap.put(pkg, 1.0f);
                                    committedDispMap.put(pkg, ShizukuBridge.DISPLAY_MODE_TABLET);
                                }
                                refreshVisibleCardInPlace(adapterPos);
                                rebuildRef[0].run();
                            });
                        });
                    }
                } else {
                    committedDispMap.put(pkg, ShizukuBridge.DISPLAY_MODE_TABLET);
                }
                Toast.makeText(this, Lang.t(this, "iPad View active · Tap PLAY now", "iPad View aktif · Langsung tap MAINKAN"), Toast.LENGTH_SHORT).show();
                refreshVisibleCardInPlace(adapterPos);
                rebuildRef[0].run();
            });
            dispRow.addView(tabBtn);
            contentCol.addView(dispRow);

            LinearLayout resOrBoostRow = new LinearLayout(this);
            resOrBoostRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rblp.topMargin = dp(6);
            resOrBoostRow.setLayoutParams(rblp);

            if (supRes) {
                float[] rVals = {1.0f, 0.75f, 0.65f, 0.50f};
                String[] rNames = {"100%", "0.75x", "0.65x", "0.50x"};
                for (int i = 0; i < rVals.length; i++) {
                    final float val = rVals[i];
                    final String rName = rNames[i];
                    boolean act = (i == 0 && curRes >= 0.99f) || (i > 0 && Math.abs(curRes - val) < 0.04f);
                    TextView rp = new TextView(this);
                    rp.setText(rName);
                    rp.setTextColor(act ? COL_TEXT : COL_MUTED);
                    rp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
                    rp.setTypeface(null, Typeface.BOLD);
                    rp.setGravity(Gravity.CENTER);
                    rp.setPadding(dp(6), dp(8), dp(6), dp(8));
                    rp.setBackground(box(act ? COL_ACCENT_SURFACE : COL_ELEVATED, act ? COL_TITANIUM : COL_BORDER, 7f));
                    rp.setAlpha(hasPriv ? 1f : 0.45f);
                    AnimationHelper.attachPressScale(rp);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i < 3) plp.rightMargin = dp(5);
                    rp.setLayoutParams(plp);
                    rp.setOnClickListener(v -> {
                        if (!RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                            Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root to change game resolution", "Aktifkan Shizuku atau Root untuk ubah resolusi game"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        HapticFeedback.tap(v);
                        GameSpaceAudio.playUiClick(this, true);
                        final float prevRes = ShizukuBridge.getSavedGameResolution(this, pkg);
                        final int prevDisp = ShizukuBridge.getSavedGameDisplayMode(this, pkg);
                        committedResMap.putIfAbsent(pkg, prevRes);
                        committedDispMap.putIfAbsent(pkg, prevDisp);
                        if (val < 0.99f && prevDisp != ShizukuBridge.DISPLAY_MODE_NORMAL) {
                            ShizukuBridge.setSavedGameDisplayMode(this, pkg, ShizukuBridge.DISPLAY_MODE_NORMAL);
                        }
                        if (val >= 0.99f) {
                            getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                        } else {
                            getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, val).apply();
                        }
                        refreshVisibleCardInPlace(adapterPos);
                        rebuildRef[0].run();
                        final long gen = nextResGen(pkg);
                        if (!actionExecutor.isShutdown()) {
                            actionExecutor.execute(() -> {
                                if (destroyed || currentResGen(pkg) != gen) return;
                                String err = ShizukuBridge.setPerGameResolutionWithVerify(this, pkg, val);
                                handler.post(() -> {
                                    if (!destroyed && !isFinishing() && !isDestroyed() && currentResGen(pkg) == gen) {
                                        if (err != null && !err.isEmpty()) {
                                            Float cResObj = committedResMap.get(pkg);
                                            float rbRes = cResObj != null ? cResObj : prevRes;
                                            Integer cDispObj = committedDispMap.get(pkg);
                                            int rbDisp = cDispObj != null ? cDispObj : prevDisp;
                                            if (rbRes >= 0.99f) {
                                                getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                                            } else {
                                                getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, rbRes).apply();
                                            }
                                            ShizukuBridge.setSavedGameDisplayMode(this, pkg, rbDisp);
                                            Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                                        } else {
                                            committedResMap.put(pkg, val);
                                            committedDispMap.put(pkg, ShizukuBridge.getSavedGameDisplayMode(this, pkg));
                                            String okMsg = val < 0.99f
                                                ? Lang.t(this, "Resolution " + rName + " applied · Tap PLAY now", "Resolusi " + rName + " diterapkan · Langsung tap MAINKAN")
                                                : Lang.t(this, "Resolution reset to 100%", "Resolusi dikembalikan ke 100%");
                                            Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show();
                                        }
                                        refreshVisibleCardInPlace(adapterPos);
                                        rebuildRef[0].run();
                                    }
                                });
                            });
                        }
                    });
                    resOrBoostRow.addView(rp);
                }
            } else {
                boolean boostOn = ShizukuBridge.getSavedGameAutoBoost(this, pkg);
                LinearLayout b1 = makeIconButton(
                    R.drawable.ic_gs_turbo,
                    boostOn ? Lang.t(this, "Clear RAM on launch: ON", "Bersihkan RAM saat buka: Aktif") : Lang.t(this, "Clear RAM on launch: OFF", "Bersihkan RAM saat buka: Mati"),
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
                    refreshVisibleCardInPlace(adapterPos);
                    rebuildRef[0].run();
                });
                resOrBoostRow.addView(b1);
            }
            contentCol.addView(resOrBoostRow);

            contentCol.addView(makeSheetLabel("TARGET REFRESH RATE"));
            LinearLayout hzRow = new LinearLayout(this);
            hzRow.setOrientation(LinearLayout.HORIZONTAL);
            List<Integer> hzChoices = buildGameHzChoices();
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
                    if (hzOpt > 0 && !RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                        Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root to lock Refresh Rate", "Aktifkan Shizuku atau Root untuk kunci Refresh Rate"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    GameSpaceAudio.playUiClick(this, true);
                    ShizukuBridge.setSavedGameTargetHz(this, pkg, hzOpt);
                    ProfileState.syncAllSurfaces(this);
                    refreshVisibleCardInPlace(adapterPos);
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

    private List<Integer> buildGameHzChoices() {
        List<Integer> hzChoices = new ArrayList<>();
        hzChoices.add(0);
        hzChoices.add(60);
        if (panelSupports90Hz || (panelMaxHz >= 85 && panelMaxHz < 115)) hzChoices.add(90);
        if (panelMaxHz >= 115) hzChoices.add(120);
        return hzChoices;
    }

    private void refreshVisibleCardInPlace(int pos) {
        if (gameCarousel == null || pos < 0 || pos >= installedGames.size()) return;
        RecyclerView.ViewHolder vh = gameCarousel.findViewHolderForAdapterPosition(pos);
        if (vh instanceof GameCardHolder) {
            ApplicationInfo ai = installedGames.get(pos);
            String pkg = ai.packageName;
            String cachedLabel = gameLabelCache.get(pkg);
            bindGameCardControls((GameCardHolder) vh, ai, pkg, cachedLabel != null ? cachedLabel : pkg);
        } else if (carouselAdapter != null) {
            carouselAdapter.notifyItemChanged(pos);
        }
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

    private void bindGameCardControls(final GameCardHolder h, final ApplicationInfo ai, final String pkg, final String label) {
        int savedMode = ShizukuBridge.getSavedGameMode(GameSpaceActivity.this, pkg);
        int modeSlot = savedMode == 1 ? ProfileState.SLOT_COOL
            : (savedMode == 2 ? ProfileState.SLOT_BALANCED
            : (savedMode == 3 ? ProfileState.SLOT_TURBO : ProfileState.SLOT_SMART));
        String modeLabel = savedMode == 1 ? Lang.t(GameSpaceActivity.this, "Cooling", "Cooling")
            : (savedMode == 2 ? Lang.t(GameSpaceActivity.this, "Balanced", "Balanced")
            : (savedMode == 3 ? "Turbo" : "Global"));
        int modeAccent = ProfileState.getModeOverlayAccentColor(modeSlot);

        int savedHz = ShizukuBridge.getSavedGameTargetHz(GameSpaceActivity.this, pkg);
        String hzLabel = savedHz > 0 ? (savedHz + " Hz") : "Auto Hz";

        boolean hasPriv = RootHandler.isRooted() || ShizukuBridge.isReady();
        boolean supRes = ShizukuBridge.supportsPerGameResolution();
        int curDispMode = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
        boolean dispActive = hasPriv && curDispMode != ShizukuBridge.DISPLAY_MODE_NORMAL;
        float curRes = supRes ? ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg) : 1.0f;
        boolean boostOn = ShizukuBridge.getSavedGameAutoBoost(GameSpaceActivity.this, pkg);

        String extraLabel;
        if (dispActive) extraLabel = "iPad View";
        else if (supRes && curRes < 0.99f) extraLabel = String.format(Locale.US, "%.2fx", curRes);
        else extraLabel = boostOn ? "Auto Boost" : "Normal";

        h.summaryRow.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(GameSpaceActivity.this, true);
            int pos = h.getBindingAdapterPosition();
            openGamePresetSheet(pkg, label, gameIconCache.get(pkg), getGameAccentColor(ai), pos);
        });

        h.summaryChips[0].setText(modeLabel);
        h.summaryChips[0].setTextColor(modeAccent);
        styleBox(h.summaryBgs[0], (modeAccent & 0x00FFFFFF) | 0x22000000, (modeAccent & 0x00FFFFFF) | 0x55000000);

        h.summaryChips[1].setText(hzLabel);
        h.summaryChips[1].setTextColor(savedHz > 0 ? COL_TEXT : COL_MUTED);
        styleBox(h.summaryBgs[1], COL_ELEVATED, savedHz > 0 ? COL_TITANIUM : COL_BORDER);

        boolean extraHi = dispActive || boostOn || (supRes && curRes < 0.99f);
        h.summaryChips[2].setText(extraLabel);
        h.summaryChips[2].setTextColor(extraHi ? COL_TEXT : COL_MUTED);
        styleBox(h.summaryBgs[2], COL_ELEVATED, extraHi ? COL_TITANIUM : COL_BORDER);

        int[] mVals = {-1, 1, 2, 3};
        int[] mSlots = {ProfileState.SLOT_SMART, ProfileState.SLOT_COOL, ProfileState.SLOT_BALANCED, ProfileState.SLOT_TURBO};
        for (int i = 0; i < 4; i++) {
            final int mv = mVals[i];
            boolean act = (savedMode == mv);
            int mAcc = ProfileState.getModeOverlayAccentColor(mSlots[i]);
            int mFill = (mAcc & 0x00FFFFFF) | 0x2E000000;
            h.modePills[i].setTextColor(act ? mAcc : COL_MUTED);
            styleBox(h.modeBgs[i], act ? mFill : COL_ELEVATED, act ? mAcc : COL_BORDER);
            h.modePills[i].setOnClickListener(v -> {
                HapticFeedback.tap(v);
                GameSpaceAudio.playUiClick(GameSpaceActivity.this, true);
                ShizukuBridge.setSavedGameMode(GameSpaceActivity.this, pkg, mv);
                bindGameCardControls(h, ai, pkg, label);
            });
        }

        updateIconButtonHolder(
            h.boostBtn,
            boostOn ? Lang.t(GameSpaceActivity.this, "Boost: ON", "Boost: Aktif") : Lang.t(GameSpaceActivity.this, "Boost: OFF", "Boost: Mati"),
            boostOn ? COL_TEXT : COL_MUTED,
            boostOn ? COL_ACCENT_SURFACE : COL_ELEVATED,
            boostOn ? COL_TITANIUM : COL_BORDER,
            1f
        );
        h.boostBtn.root.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            boolean next = !ShizukuBridge.getSavedGameAutoBoost(GameSpaceActivity.this, pkg);
            GameSpaceAudio.playUiClick(GameSpaceActivity.this, next);
            ShizukuBridge.setSavedGameAutoBoost(GameSpaceActivity.this, pkg, next);
            bindGameCardControls(h, ai, pkg, label);
        });

        final List<Integer> hzChoices = buildGameHzChoices();
        updateIconButtonHolder(
            h.hzBtn,
            hzLabel,
            savedHz > 0 ? COL_TEXT : COL_MUTED,
            savedHz > 0 ? COL_ACCENT_SURFACE : COL_ELEVATED,
            savedHz > 0 ? COL_TITANIUM : COL_BORDER,
            hasPriv ? 1f : 0.45f
        );
        h.hzBtn.root.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            int curHzSaved = ShizukuBridge.getSavedGameTargetHz(GameSpaceActivity.this, pkg);
            int curIdx = hzChoices.indexOf(curHzSaved);
            int nextHz = hzChoices.get((curIdx + 1) % hzChoices.size());
            if (nextHz > 0 && !RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                Toast.makeText(GameSpaceActivity.this, Lang.t(GameSpaceActivity.this, "Enable Shizuku or Root to lock Refresh Rate", "Aktifkan Shizuku atau Root untuk kunci Refresh Rate"), Toast.LENGTH_SHORT).show();
                return;
            }
            GameSpaceAudio.playUiClick(GameSpaceActivity.this, nextHz > 0);
            ShizukuBridge.setSavedGameTargetHz(GameSpaceActivity.this, pkg, nextHz);
            bindGameCardControls(h, ai, pkg, label);
        });

        updateIconButtonHolder(
            h.dispBtn,
            dispActive ? "iPad: ON" : (hasPriv ? "iPad View" : "iPad (Root/Shz)"),
            dispActive ? COL_TEXT : COL_MUTED,
            dispActive ? COL_ACCENT_SURFACE : COL_ELEVATED,
            dispActive ? COL_TITANIUM : COL_BORDER,
            hasPriv ? 1f : 0.45f
        );
        h.dispBtn.root.setOnClickListener(v -> {
            if (!RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                HapticFeedback.tap(v);
                Toast.makeText(GameSpaceActivity.this, Lang.t(GameSpaceActivity.this, "Enable Shizuku or Root for iPad View", "Aktifkan Shizuku atau Root untuk iPad View"), Toast.LENGTH_SHORT).show();
                return;
            }
            HapticFeedback.tap(v);
            final float prevRes = ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg);
            final int prevDisp = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
            committedResMap.putIfAbsent(pkg, prevRes);
            committedDispMap.putIfAbsent(pkg, prevDisp);
            boolean curDispOn = prevDisp != ShizukuBridge.DISPLAY_MODE_NORMAL;
            final int nextDisp = curDispOn ? ShizukuBridge.DISPLAY_MODE_NORMAL : ShizukuBridge.DISPLAY_MODE_TABLET;
            boolean turningOn = nextDisp != ShizukuBridge.DISPLAY_MODE_NORMAL;
            GameSpaceAudio.playUiClick(GameSpaceActivity.this, turningOn);
            ShizukuBridge.setSavedGameDisplayMode(GameSpaceActivity.this, pkg, nextDisp);
            boolean hadDownscale = supRes && prevRes < 0.99f;
            if (turningOn && hadDownscale) {
                getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
            }
            bindGameCardControls(h, ai, pkg, label);
            if (turningOn && hadDownscale) {
                final long gen = nextResGen(pkg);
                if (!actionExecutor.isShutdown()) {
                    actionExecutor.execute(() -> {
                        if (destroyed || currentResGen(pkg) != gen) return;
                        String err = ShizukuBridge.setPerGameResolutionWithVerify(GameSpaceActivity.this, pkg, 1.0f);
                        handler.post(() -> {
                            if (destroyed || isFinishing() || isDestroyed() || currentResGen(pkg) != gen) return;
                            if (err != null && !err.isEmpty()) {
                                Float cResObj = committedResMap.get(pkg);
                                float rbRes = cResObj != null ? cResObj : prevRes;
                                Integer cDispObj = committedDispMap.get(pkg);
                                int rbDisp = cDispObj != null ? cDispObj : prevDisp;
                                if (rbRes >= 0.99f) {
                                    getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                                } else {
                                    getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, rbRes).apply();
                                }
                                ShizukuBridge.setSavedGameDisplayMode(GameSpaceActivity.this, pkg, rbDisp);
                                if (pkg.equals(h.ivIcon.getTag())) {
                                    bindGameCardControls(h, ai, pkg, label);
                                }
                                Toast.makeText(GameSpaceActivity.this, err, Toast.LENGTH_SHORT).show();
                            } else {
                                committedResMap.put(pkg, 1.0f);
                                committedDispMap.put(pkg, nextDisp);
                            }
                        });
                    });
                }
            } else {
                committedDispMap.put(pkg, nextDisp);
            }
            Toast.makeText(GameSpaceActivity.this, turningOn ? Lang.t(GameSpaceActivity.this, "iPad View active · Tap PLAY now", "iPad View aktif · Langsung tap MAINKAN") : Lang.t(GameSpaceActivity.this, "iPad View turned off", "iPad View dimatikan"), Toast.LENGTH_SHORT).show();
        });

        if (supRes) {
            h.resRow.setVisibility(View.VISIBLE);
            float[] rVals = {1.0f, 0.75f, 0.65f, 0.50f};
            String[] rNames = {"100%", "0.75x", "0.65x", "0.50x"};
            for (int i = 0; i < rVals.length; i++) {
                final float val = rVals[i];
                final String rName = rNames[i];
                boolean act = (i == 0 && curRes >= 0.99f) || (i > 0 && Math.abs(curRes - val) < 0.04f);
                h.resPills[i].setTextColor(act ? COL_TEXT : COL_MUTED);
                styleBox(h.resBgs[i], act ? COL_ACCENT_SURFACE : COL_ELEVATED, act ? COL_TITANIUM : COL_BORDER);
                h.resPills[i].setAlpha(hasPriv ? 1f : 0.45f);
                h.resPills[i].setOnClickListener(v -> {
                    if (!RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                        HapticFeedback.tap(v);
                        Toast.makeText(GameSpaceActivity.this, Lang.t(GameSpaceActivity.this, "Enable Shizuku or Root to change game resolution", "Aktifkan Shizuku atau Root untuk ubah resolusi game"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(GameSpaceActivity.this, true);
                    final float prevRes = ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg);
                    final int prevDisp = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
                    committedResMap.putIfAbsent(pkg, prevRes);
                    committedDispMap.putIfAbsent(pkg, prevDisp);
                    if (val < 0.99f && prevDisp != ShizukuBridge.DISPLAY_MODE_NORMAL) {
                        ShizukuBridge.setSavedGameDisplayMode(GameSpaceActivity.this, pkg, ShizukuBridge.DISPLAY_MODE_NORMAL);
                    }
                    if (val >= 0.99f) {
                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                    } else {
                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, val).apply();
                    }
                    bindGameCardControls(h, ai, pkg, label);
                    final long gen = nextResGen(pkg);
                    if (!actionExecutor.isShutdown()) {
                        actionExecutor.execute(() -> {
                            if (destroyed || currentResGen(pkg) != gen) return;
                            String err = ShizukuBridge.setPerGameResolutionWithVerify(GameSpaceActivity.this, pkg, val);
                            handler.post(() -> {
                                if (destroyed || isFinishing() || isDestroyed() || currentResGen(pkg) != gen) return;
                                if (err != null && !err.isEmpty()) {
                                    Float cResObj = committedResMap.get(pkg);
                                    float rbRes = cResObj != null ? cResObj : prevRes;
                                    Integer cDispObj = committedDispMap.get(pkg);
                                    int rbDisp = cDispObj != null ? cDispObj : prevDisp;
                                    if (rbRes >= 0.99f) {
                                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().remove("res_" + pkg).apply();
                                    } else {
                                        getSharedPreferences("termon_game_res_prefs", MODE_PRIVATE).edit().putFloat("res_" + pkg, rbRes).apply();
                                    }
                                    ShizukuBridge.setSavedGameDisplayMode(GameSpaceActivity.this, pkg, rbDisp);
                                    Toast.makeText(GameSpaceActivity.this, err, Toast.LENGTH_SHORT).show();
                                } else {
                                    committedResMap.put(pkg, val);
                                    committedDispMap.put(pkg, ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg));
                                    String okMsg = val < 0.99f
                                        ? Lang.t(GameSpaceActivity.this, "Resolution " + rName + " applied · Tap PLAY now", "Resolusi " + rName + " diterapkan · Langsung tap MAINKAN")
                                        : Lang.t(GameSpaceActivity.this, "Resolution reset to 100%", "Resolusi dikembalikan ke 100%");
                                    Toast.makeText(GameSpaceActivity.this, okMsg, Toast.LENGTH_SHORT).show();
                                }
                                if (pkg.equals(h.ivIcon.getTag())) {
                                    bindGameCardControls(h, ai, pkg, label);
                                }
                            });
                        });
                    }
                });
            }
        } else {
            h.resRow.setVisibility(View.GONE);
        }
    }

    private class GameCarouselAdapter extends RecyclerView.Adapter<GameCardHolder> {
        @NonNull
        @Override
        public GameCardHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new GameCardHolder(new ChamferedGameCard());
        }

        @Override
        public void onBindViewHolder(@NonNull GameCardHolder h, int position) {
            ViewGroup.LayoutParams clp = h.card.getLayoutParams();
            if (clp != null && clp.width != cardWidthPx) {
                clp.width = cardWidthPx;
                h.card.setLayoutParams(clp);
            }
            final ApplicationInfo ai = installedGames.get(position);
            final String pkg = ai.packageName;
            String cachedLabel = gameLabelCache.get(pkg);
            final String label = cachedLabel != null ? cachedLabel : pkg;
            final int accent = getGameAccentColor(ai);
            Drawable appIcon = gameIconCache.get(pkg);

            h.card.setCardAccent(accent);
            styleBox(h.iconFrameBg, 0xFF1A1E26, (accent & 0x00FFFFFF) | 0x44000000);
            h.tvIndex.setText(String.format(Locale.US, "%02d / %02d", position + 1, installedGames.size()));
            h.tvIndex.setTextColor(accent);
            h.tvName.setText(label);
            h.ivIcon.setTag(pkg);
            if (appIcon != null) {
                h.ivIcon.setImageDrawable(appIcon);
            } else {
                h.ivIcon.setImageDrawable(null);
                if (!teleExecutor.isShutdown()) {
                    teleExecutor.execute(() -> {
                        try {
                            Drawable loaded = getPackageManager().getApplicationIcon(ai);
                            if (loaded != null) {
                                gameIconCache.put(pkg, loaded);
                                int acc = computeGameAccentColor(pkg, loaded);
                                handler.post(() -> {
                                    if (!destroyed && !isFinishing() && !isDestroyed() && pkg.equals(h.ivIcon.getTag())) {
                                        h.ivIcon.setImageDrawable(loaded);
                                        h.card.setCardAccent(acc);
                                        styleBox(h.iconFrameBg, 0xFF1A1E26, (acc & 0x00FFFFFF) | 0x44000000);
                                        h.tvIndex.setTextColor(acc);
                                    }
                                });
                            }
                        } catch (Throwable ignored) {}
                    });
                }
            }

            bindGameCardControls(h, ai, pkg, label);

            h.playTv.setText(Lang.t(GameSpaceActivity.this, "PLAY", "MAINKAN"));
            h.btnPlay.setAlpha(1f);
            h.btnPlay.setOnClickListener(v -> {
                long now = SystemClock.uptimeMillis();
                if (isLaunchingGame && (now - lastLaunchClickMs) < 1600L) return;
                isLaunchingGame = true;
                lastLaunchClickMs = now;

                HapticFeedback.success(v);
                GameSpaceAudio.playGameLaunchSound(GameSpaceActivity.this);
                h.playTv.setText(Lang.t(GameSpaceActivity.this, "LAUNCHING...", "MEMULAI..."));
                h.btnPlay.setAlpha(0.80f);

                final int gameMode = ShizukuBridge.getSavedGameMode(GameSpaceActivity.this, pkg);
                if (gameMode >= 0) applyModeSlot(gameMode, pkg);

                final int dispMode = ShizukuBridge.getSavedGameDisplayMode(GameSpaceActivity.this, pkg);
                final float savedRes = ShizukuBridge.getSavedGameResolution(GameSpaceActivity.this, pkg);
                final boolean doBoost = ShizukuBridge.getSavedGameAutoBoost(GameSpaceActivity.this, pkg);
                final int targetHz = ShizukuBridge.getSavedGameTargetHz(GameSpaceActivity.this, pkg);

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
                    if (doBoost) {
                        AntiFpsDropEngine.runQuickMemoryAndTrim(GameSpaceActivity.this);
                    }
                    if (targetHz > 0 && (RootHandler.isRooted() || ShizukuBridge.isReady())) {
                        ShizukuBridge.setAndVerifyRefreshRate(targetHz);
                        ShizukuBridge.applyGameFpsCap(pkg, targetHz);
                    }
                    if (dispMode != ShizukuBridge.DISPLAY_MODE_NORMAL && (RootHandler.isRooted() || ShizukuBridge.isReady())) {
                        boolean dispOk = ShizukuBridge.applyDisplayMode(GameSpaceActivity.this, ShizukuBridge.DISPLAY_MODE_TABLET);
                        if (!dispOk) {
                            handler.post(() -> {
                                if (!destroyed && !isFinishing() && !isDestroyed()) Toast.makeText(GameSpaceActivity.this, Lang.t(GameSpaceActivity.this, "Failed to apply iPad View", "Gagal menerapkan iPad View"), Toast.LENGTH_SHORT).show();
                            });
                        } else {
                            try { Thread.sleep(220L); } catch (Throwable ignored) {}
                        }
                    } else {
                        if (getSharedPreferences("termon_sidebar_prefs", MODE_PRIVATE).getBoolean("ratio43_active", false)) {
                            ShizukuBridge.applyDisplayMode(GameSpaceActivity.this, ShizukuBridge.DISPLAY_MODE_NORMAL);
                        }
                        if (savedRes < 0.99f && ShizukuBridge.supportsPerGameResolution() && (RootHandler.isRooted() || ShizukuBridge.isReady())) {
                            ShizukuBridge.applyGameDownscale(pkg, savedRes);
                            try { Thread.sleep(120L); } catch (Throwable ignored) {}
                        }
                    }
                    handler.post(() -> {
                        if (!destroyed && !isFinishing() && !isDestroyed()) {
                            AntiFpsDropEngine.launchFullscreenApp(GameSpaceActivity.this, pkg);
                            if (pkg.equals(h.ivIcon.getTag())) {
                                h.playTv.setText(Lang.t(GameSpaceActivity.this, "PLAY", "MAINKAN"));
                                h.btnPlay.setAlpha(1f);
                            }
                        }
                    });
                }).start();
                handler.postDelayed(() -> {
                    isLaunchingGame = false;
                    if (!destroyed && !isFinishing() && !isDestroyed() && pkg.equals(h.ivIcon.getTag())) {
                        h.playTv.setText(Lang.t(GameSpaceActivity.this, "PLAY", "MAINKAN"));
                        h.btnPlay.setAlpha(1f);
                    }
                }, 1500L);
            });
        }

        @Override
        public int getItemCount() {
            return installedGames.size();
        }
    }

    private void applyModeSlot(int slot, String targetPkg) {
        ProfileState.setSmartModeEnabled(this, slot == 0);
        int m = slot == 1 ? ProfileState.MODE_COOL : (slot == 3 ? ProfileState.MODE_TURBO : ProfileState.MODE_BALANCED);
        ProfileState.setMode(this, m);
        ProfileState.syncAllSurfaces(this);
        final String safePkg = targetPkg != null ? targetPkg : "";
        new Thread(() -> {
            if (RootHandler.isRooted()) {
                if (slot == 3) { GovernorEngine.gaming(); GPUManager.gaming(); }
                else if (slot == 1) { GovernorEngine.cool(); GPUManager.cool(); }
                else { GovernorEngine.balanced(); GPUManager.balanced(); }
            } else if (ShizukuBridge.isReady()) {
                ShizukuBridge.applyTurboShizuku(slot == 3, safePkg);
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
        GameSpaceAudio.cancelStartupChime(this);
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
        try { actionExecutor.shutdownNow(); } catch (Throwable ignored) {}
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

            final boolean sparkIsCpu = cpuPct >= 0;
            final float sparkVal = sparkIsCpu ? (cpuPct / 100f) : ramFrac;
            final int sparkAlert = sparkIsCpu ? cpuAlert : ramAlert;
            final String sparkLabel = sparkIsCpu ? "CPU" : "RAM";

            handler.post(() -> {
                if (destroyed || isFinishing() || isDestroyed()) return;
                if (gaugeCpu != null) gaugeCpu.update(cpuFrac, cpuVal, cpuSub, cpuAlert);
                if (gaugeGpu != null) gaugeGpu.update(gpuFrac, gpuVal, gpuSub, gpuAlert);
                if (gaugeRam != null) gaugeRam.update(ramFrac, ramVal, "RAM", ramAlert);
                if (gaugeBat != null) gaugeBat.update(batFrac, batVal, batSub, batAlert);
                if (teleSparkline != null) teleSparkline.pushSample(sparkVal, sparkAlert, sparkLabel);
            });
        });
    }

    private static final class DockChipHolder {
        final IconButtonHolder btn;
        Runnable action;

        DockChipHolder(IconButtonHolder btn) {
            this.btn = btn;
        }
    }

    private DockChipHolder createDockChip(int iconRes, String initialLabel) {
        IconButtonHolder btn = createIconButtonHolder(iconRes, initialLabel, COL_MUTED, COL_ELEVATED, COL_BORDER, 13, 11, 7);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        btn.root.setLayoutParams(lp);
        final DockChipHolder holder = new DockChipHolder(btn);
        btn.root.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (holder.action != null) holder.action.run();
        });
        controlsStrip.addView(btn.root);
        return holder;
    }

    private void updateDockChip(DockChipHolder holder, String label, boolean active, boolean available, Runnable onClick) {
        if (holder == null) return;
        updateIconButtonHolder(
            holder.btn,
            label,
            active ? COL_TEXT : COL_MUTED,
            active ? 0xFF242A34 : COL_ELEVATED,
            active ? 0xFFD0D7E2 : COL_BORDER,
            available ? 1f : 0.45f
        );
        holder.action = onClick;
    }

    private void ensureDockChipsBuilt() {
        if (controlsStrip == null || chipFps != null) return;
        chipFps = createDockChip(R.drawable.ic_gs_fps, "FPS Lock");
        chipHz = createDockChip(R.drawable.ic_gs_hz, "60 Hz");
        chipSidebar = createDockChip(R.drawable.ic_game_deck, "Sidebar");
        chipDnd = createDockChip(R.drawable.ic_gs_dnd, "DND");
        chipRam = createDockChip(R.drawable.ic_gs_ram, Lang.t(this, "Free RAM", "Lega RAM"));
        chipDesk = createDockChip(R.drawable.ic_game_res, "AOSP Desk");
    }

    private List<Integer> buildDockHzSteps() {
        List<Integer> steps = new ArrayList<>();
        steps.add(60);
        if (panelSupports90Hz || (panelMaxHz >= 85 && panelMaxHz < 115)) {
            steps.add(90);
        }
        if (panelMaxHz >= 115) {
            steps.add(120);
        } else if (panelMaxHz > 65 && !steps.contains(panelMaxHz)) {
            steps.add(panelMaxHz);
        }
        return steps;
    }

    private void renderGamingControls() {
        if (controlsStrip == null) return;
        ensureDockChipsBuilt();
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

        updateDockChip(chipFps, "FPS Lock", fpsOn, privOk, () -> {
            if (!rooted && !shz) { Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root", "Aktifkan Shizuku atau Root"), Toast.LENGTH_SHORT).show(); return; }
            boolean next = !fpsOn;
            GameSpaceAudio.playUiClick(this, next);
            ProfileState.setAllCoresEnabled(this, next);
            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", next).apply();
            ProfileState.syncAllSurfaces(this);
            new Thread(() -> AntiFpsDropEngine.applyGameStability(this, next)).start();
            renderGamingControls();
        });

        final List<Integer> dockHzSteps = buildDockHzSteps();
        boolean hzCapable = privOk && panelMaxHz > 65;
        updateDockChip(chipHz, hzCapable ? (curHz + " Hz") : "60 Hz", hzCapable && curHz > 60, hzCapable, () -> {
            if (!rooted && !shz) { Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root", "Aktifkan Shizuku atau Root"), Toast.LENGTH_SHORT).show(); return; }
            if (panelMaxHz <= 65) { Toast.makeText(this, Lang.t(this, "Screen max is 60 Hz", "Layar maksimal 60 Hz"), Toast.LENGTH_SHORT).show(); return; }
            final int prevHz = getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).getInt("refresh_hz", 60);
            if (committedHz < 0) committedHz = prevHz;
            int idx = dockHzSteps.indexOf(prevHz);
            final int nextHz = dockHzSteps.get((idx + 1) % dockHzSteps.size());
            GameSpaceAudio.playUiClick(this, nextHz > 60);
            getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).edit().putInt("refresh_hz", nextHz).apply();
            ProfileState.syncAllSurfaces(this);
            renderGamingControls();
            final long gen = hzChangeGen.incrementAndGet();
            if (!actionExecutor.isShutdown()) {
                actionExecutor.execute(() -> {
                    if (destroyed || hzChangeGen.get() != gen) return;
                    boolean verified = ShizukuBridge.setAndVerifyRefreshRate(nextHz);
                    if (verified) {
                        committedHz = nextHz;
                    } else {
                        handler.post(() -> {
                            if (destroyed || isFinishing() || isDestroyed() || hzChangeGen.get() != gen) return;
                            int rbHz = committedHz > 0 ? committedHz : prevHz;
                            getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).edit().putInt("refresh_hz", rbHz).apply();
                            ProfileState.syncAllSurfaces(this);
                            renderGamingControls();
                            Toast.makeText(this, Lang.t(this, "ROM rejected Refresh Rate change to " + nextHz + " Hz", "ROM menolak perubahan Refresh Rate ke " + nextHz + " Hz"), Toast.LENGTH_SHORT).show();
                        });
                    }
                });
            }
        });

        updateDockChip(chipSidebar, "Sidebar", sidebarOn, canOverlay, () -> {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, Lang.t(this, "Allow Display Over Other Apps", "Izinkan Tampil di Atas Aplikasi Lain"), Toast.LENGTH_SHORT).show();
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
            try {
                if (next || FloatingMonitorService.hudRunning) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc); else startService(svc);
                } else {
                    stopService(svc);
                }
            } catch (Exception ignored) {}
            ProfileState.syncAllSurfaces(this);
            renderGamingControls();
        });

        updateDockChip(chipDnd, "DND", dndOn, canDnd, () -> {
            if (!canDnd) {
                Toast.makeText(this, Lang.t(this, "Enable Do Not Disturb permission, Shizuku, or Root", "Aktifkan izin Jangan Ganggu, Shizuku, atau Root"), Toast.LENGTH_SHORT).show();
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

        updateDockChip(chipRam, Lang.t(this, "Free RAM", "Lega RAM"), false, true, () -> {
            if (!ramFreeInFlight.compareAndSet(false, true)) return;
            GameSpaceAudio.playUiClick(this, true);
            new Thread(() -> {
                try {
                    String res = DailyPerfEngine.runPanicFreezeForFrozenList(this, getPackageName());
                    handler.post(() -> {
                        if (!destroyed && !isFinishing() && !isDestroyed() && res != null && !res.isEmpty()) Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
                    });
                } finally {
                    ramFreeInFlight.set(false);
                }
            }).start();
        });

        boolean storedDesk = liveAospDeskState != null
            ? liveAospDeskState
            : AntiFpsDropEngine.isAospDesktopFlagsEnabled(this);
        boolean deskActive = privOk && storedDesk;
        updateDockChip(chipDesk, deskActive ? "AOSP Desk ON" : "AOSP Desk", deskActive, privOk, () -> {
            if (!rooted && !shz) {
                Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root to toggle AOSP Desktop", "Aktifkan Shizuku atau Root untuk toggle AOSP Desktop"), Toast.LENGTH_SHORT).show();
                return;
            }
            boolean curState = liveAospDeskState != null
                ? liveAospDeskState
                : AntiFpsDropEngine.isAospDesktopFlagsEnabled(this);
            if (committedDesk == null) committedDesk = curState;
            boolean nextState = !curState;
            liveAospDeskState = nextState;
            GameSpaceAudio.playUiClick(this, nextState);
            renderGamingControls();
            final long gen = deskChangeGen.incrementAndGet();
            if (!actionExecutor.isShutdown()) {
                actionExecutor.execute(() -> {
                    if (destroyed || deskChangeGen.get() != gen) return;
                    boolean ok = AntiFpsDropEngine.toggleAospDesktopFlags(this, nextState);
                    Boolean verified = ok ? ShizukuBridge.readDesktopSystemFlagsState() : null;
                    handler.post(() -> {
                        if (destroyed || isFinishing() || isDestroyed() || deskChangeGen.get() != gen) return;
                        if (ok) {
                            boolean finalDesk = verified != null ? verified : nextState;
                            liveAospDeskState = finalDesk;
                            committedDesk = finalDesk;
                            Toast.makeText(this, nextState
                                ? Lang.t(this, "AOSP Desktop & Freeform flags enabled (some ROMs require a reboot)", "Flag AOSP Desktop & Freeform aktif (beberapa ROM perlu restart perangkat)")
                                : Lang.t(this, "AOSP Desktop & Freeform flags disabled (some ROMs require a reboot)", "Flag AOSP Desktop & Freeform dinonaktifkan (beberapa ROM perlu restart perangkat)"), Toast.LENGTH_SHORT).show();
                            renderGamingControls();
                        } else {
                            liveAospDeskState = committedDesk != null ? committedDesk : curState;
                            renderGamingControls();
                            Toast.makeText(this, Lang.t(this, "Failed to change AOSP Desktop flags on this ROM", "Gagal mengubah flag AOSP Desktop pada ROM ini"), Toast.LENGTH_SHORT).show();
                        }
                    });
                });
            }
        });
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
        private final TextPaint valP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint lblP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF segRect = new RectF();
        private float displayProgress = 0f;
        private int displayColor = 0xFF38BDF8;
        private String valueText = "--";
        private String subText;
        private int alertLevel = 0;
        private float alertPulse = 0f;
        private ValueAnimator valueAnim;
        private ValueAnimator pulseAnim;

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
            segFillP.setColor(displayColor);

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
            final float targetProg = Math.max(0f, Math.min(1f, frac));
            final int targetColor = alert >= 2 ? 0xFFF43F5E : (alert == 1 ? 0xFFF59E0B : 0xFF38BDF8);
            this.valueText = val != null ? val : "--";
            this.subText = sub != null ? sub : "";
            this.alertLevel = alert;

            if (valueAnim != null) {
                valueAnim.cancel();
                valueAnim = null;
            }
            final float startProg = displayProgress;
            final int startColor = displayColor;
            valueAnim = ValueAnimator.ofFloat(0f, 1f);
            valueAnim.setDuration(260L);
            valueAnim.setInterpolator(SMOOTH_OUT);
            valueAnim.addUpdateListener(va -> {
                float f = (Float) va.getAnimatedValue();
                displayProgress = startProg + (targetProg - startProg) * f;
                displayColor = mixColorHsv(startColor, targetColor, f);
                segFillP.setColor(displayColor);
                invalidate();
            });
            valueAnim.start();

            if (alertLevel >= 1) {
                if (pulseAnim == null) {
                    pulseAnim = ValueAnimator.ofFloat(0f, 1f);
                    pulseAnim.setDuration(720L);
                    pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
                    pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
                    pulseAnim.setInterpolator(SMOOTH_OUT);
                    pulseAnim.addUpdateListener(va -> {
                        alertPulse = (Float) va.getAnimatedValue();
                        invalidate();
                    });
                    pulseAnim.start();
                }
            } else {
                if (pulseAnim != null) {
                    pulseAnim.cancel();
                    pulseAnim = null;
                }
                alertPulse = 0f;
            }
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (valueAnim != null) {
                valueAnim.cancel();
                valueAnim = null;
            }
            if (pulseAnim != null) {
                pulseAnim.cancel();
                pulseAnim = null;
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float ins = strokeP.getStrokeWidth() * 0.5f + dp(0.2f);
            cardRect.set(ins, ins, w - ins, h - ins);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (cardRect.width() <= 8f) return;
            float r = dp(8f);
            canvas.drawRoundRect(cardRect, r, r, cardP);
            if (alertLevel >= 1) {
                int alertBase = alertLevel >= 2 ? 0xFFF43F5E : 0xFFF59E0B;
                strokeP.setColor(mixColor(0xFF262B35, alertBase, 0.35f + 0.50f * alertPulse));
            } else {
                strokeP.setColor(0xFF262B35);
            }
            canvas.drawRoundRect(cardRect, r, r, strokeP);

            float padH = dp(6f);
            float barLeft = cardRect.left + padH;
            float barRight = cardRect.right - padH;
            float barW = Math.max(8f, barRight - barLeft);

            Paint.FontMetrics valFm = valP.getFontMetrics();
            float topBandBottom = cardRect.bottom - dp(12f);
            float topBandCenter = (cardRect.top + dp(3f) + topBandBottom) * 0.5f;
            float valBaseY = topBandCenter - (valFm.ascent + valFm.descent) * 0.5f;
            float valW = valP.measureText(valueText);
            canvas.drawText(valueText, barLeft, valBaseY, valP);

            float availSubW = barW - valW - dp(3f);
            if (availSubW > dp(8f) && !subText.isEmpty()) {
                CharSequence fitSub = TextUtils.ellipsize(subText, lblP, availSubW, TextUtils.TruncateAt.END);
                Paint.FontMetrics lblFm = lblP.getFontMetrics();
                float lblBaseY = topBandCenter - (lblFm.ascent + lblFm.descent) * 0.5f;
                canvas.drawText(fitSub, 0, fitSub.length(), barRight, lblBaseY, lblP);
            }

            int segs = 8;
            float gap = dp(2f);
            float segW = (barW - gap * (segs - 1)) / segs;
            float barTop = cardRect.bottom - dp(9.5f);
            float barBot = cardRect.bottom - dp(5f);
            int active = Math.round(displayProgress * segs);
            if (displayProgress > 0.01f && active == 0) active = 1;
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
        private final Paint haloP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint metricLblP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final Path fillPath = new Path();
        private String metricLabel = "CPU";
        private int activeColor = 0xFF38BDF8;
        private float pulseFrac = 0f;
        private ValueAnimator dotPulseAnim;

        TeleSparklineView(Context ctx) {
            super(ctx);
            gridP.setColor(0x22D0D7E2);
            gridP.setStrokeWidth(dp(0.7f));
            lineP.setStyle(Paint.Style.STROKE);
            lineP.setStrokeWidth(dp(1.6f));
            lineP.setStrokeCap(Paint.Cap.ROUND);
            lineP.setStrokeJoin(Paint.Join.ROUND);
            fillP.setStyle(Paint.Style.FILL);
            dotP.setStyle(Paint.Style.FILL);
            dotP.setColor(0xFFFFFFFF);
            haloP.setStyle(Paint.Style.FILL);
            metricLblP.setColor(COL_MUTED);
            metricLblP.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 6.8f, getResources().getDisplayMetrics()));
            metricLblP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            metricLblP.setLetterSpacing(0.06f);
            applyMetricColor(activeColor);
        }

        private void applyMetricColor(int color) {
            activeColor = color;
            lineP.setColor(color);
            fillP.setColorFilter(new PorterDuffColorFilter((color & 0x00FFFFFF) | 0xFF000000, PorterDuff.Mode.SRC_IN));
            haloP.setColor(color);
        }

        void pushSample(float v, int alert, String label) {
            float clamped = Math.max(0.05f, Math.min(1f, v));
            if (count < samples.length) {
                samples[count++] = clamped;
            } else {
                System.arraycopy(samples, 1, samples, 0, samples.length - 1);
                samples[samples.length - 1] = clamped;
            }
            if (label != null && !label.isEmpty()) {
                metricLabel = label;
            }
            int nextColor = alert >= 2 ? 0xFFF43F5E : (alert == 1 ? 0xFFF59E0B : 0xFF38BDF8);
            if (nextColor != activeColor) {
                applyMetricColor(nextColor);
            }
            if (dotPulseAnim != null) {
                dotPulseAnim.cancel();
            }
            dotPulseAnim = ValueAnimator.ofFloat(0f, 1f);
            dotPulseAnim.setDuration(550L);
            dotPulseAnim.setInterpolator(SMOOTH_OUT);
            dotPulseAnim.addUpdateListener(va -> {
                pulseFrac = (Float) va.getAnimatedValue();
                invalidate();
            });
            dotPulseAnim.start();
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float padY = dp(4f);
            fillP.setShader(new LinearGradient(
                0f, padY, 0f, h - padY,
                new int[]{0x42FFFFFF, 0x00FFFFFF},
                null, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (dotPulseAnim != null) {
                dotPulseAnim.cancel();
                dotPulseAnim = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 4 || h <= 4) return;
            float padY = dp(4f);
            float padR = dp(3f);
            float usableH = h - padY * 2f;
            canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, gridP);
            canvas.drawLine(0f, h - padY, w, h - padY, gridP);

            Paint.FontMetrics lfm = metricLblP.getFontMetrics();
            canvas.drawText(metricLabel, dp(1f), -lfm.ascent + dp(0.5f), metricLblP);

            if (count < 2) return;
            linePath.reset();
            fillPath.reset();
            float usableW = Math.max(4f, w - padR);
            float stepX = usableW / (float) (samples.length - 1);
            float startX = usableW - (count - 1) * stepX;
            float prevX = startX;
            float prevY = (h - padY) - samples[0] * usableH;
            linePath.moveTo(prevX, prevY);
            fillPath.moveTo(prevX, h - padY);
            fillPath.lineTo(prevX, prevY);

            for (int i = 1; i < count; i++) {
                float x = startX + i * stepX;
                float y = (h - padY) - samples[i] * usableH;
                float cx = (prevX + x) * 0.5f;
                linePath.cubicTo(cx, prevY, cx, y, x, y);
                fillPath.cubicTo(cx, prevY, cx, y, x, y);
                prevX = x;
                prevY = y;
            }
            fillPath.lineTo(prevX, h - padY);
            fillPath.close();
            canvas.drawPath(fillPath, fillP);
            canvas.drawPath(linePath, lineP);

            float haloR = dp(2.2f) + dp(3.4f) * pulseFrac;
            haloP.setAlpha(Math.round(130f * (1f - pulseFrac)));
            canvas.drawCircle(prevX, prevY, haloR, haloP);
            canvas.drawCircle(prevX, prevY, dp(2.0f), dotP);
        }
    }
}
