package com.ilmi.termon.monitor;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.widget.EditText;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.utils.Lang;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.BatteryDrainTracker;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.TermonModuleManager;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.NodeCapability;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.tile.GamingTile;
import com.ilmi.termon.security.SecurityToolkit;
import com.ilmi.termon.service.TermonAccessibilityService;
import com.ilmi.termon.ui.widget.MiniTermonLogoView;
import com.ilmi.termon.utils.HapticFeedback;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class FloatingMonitorService extends Service {
    public static final String EXTRA_SHOW_HUD = "show_hud";
    public static final String EXTRA_SHOW_SIDEBAR = "show_sidebar";
    public static volatile boolean sSidebarActive = false;
    public static volatile boolean sidebarRunning = false;
    public static volatile boolean hudRunning = false;
    private static volatile FloatingMonitorService activeInstance;

    public static boolean isServiceAlive() {
        return activeInstance != null;
    }

    public static void dismissWindowBar() {
        FloatingMonitorService inst = activeInstance;
        if (inst != null) inst.handler.post(inst::removeMacWindowBar);
    }

    private static final String CHANNEL_ID = "float_mon";
    private static final String THERMAL_ALERT_CHANNEL_ID = "termon_thermal_alert";
    private static final String SIDEBAR_PREFS = "termon_sidebar_prefs";
    private static final String KEY_PINNED_APPS = "pinned_popup_apps";
    private static final int NOTIF_ID = 9003;
    private static final int THERMAL_ALERT_NOTIF_ID = 9005;
    private static final PathInterpolator MAC_SPRING = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final PathInterpolator MAC_CLOSE_EASE = new PathInterpolator(0.16f, 1.0f, 0.30f, 1.0f);

    private static final int COL_BLADE_BG = 0xFA090B0E;
    private static final int COL_SURFACE = 0xFF12161D;
    private static final int COL_TEXT_PRI = 0xFFFAFAFA;
    private static final int COL_TEXT_SEC = 0xFFA1A1AA;
    private static final int COL_TEXT_DIM = 0xFF71717A;

    private static final int COL_ACCENT_SMART = ProfileState.getModeOverlayAccentColor(ProfileState.SLOT_SMART);
    private static final int COL_ACCENT_ECO = ProfileState.getModeOverlayAccentColor(ProfileState.SLOT_COOL);
    private static final int COL_ACCENT_BAL = ProfileState.getModeOverlayAccentColor(ProfileState.SLOT_BALANCED);
    private static final int COL_ACCENT_TURBO = ProfileState.getModeOverlayAccentColor(ProfileState.SLOT_TURBO);
    private static final int COL_WARN_AMBER = 0xFFF59E0B;
    private static final int COL_RING_CORAL = 0xFFF43F5E;
    private static final int COL_RING_CYAN = 0xFF38BDF8;

    private WindowManager windowManager;
    private WindowManager.LayoutParams hudParams, handleParams, panelParams, afkParams, winBarParams;

    private LinearLayout hudView, metricsExtra;
    private TextView tvFps, tvCpu, tvGpu, tvBat;
    private ChevronIconView hudChevron;
    private ImageView ivFps, ivCpu, ivGpu, ivBat;
    private boolean collapsed = false;

    private FrameLayout edgeHandleView;
    private View edgeHandlePill;
    private FrameLayout sidebarScrimView;
    private BeveledBladeContainer bladeRoot;
    private TelemetryStripView telemetryView;
    private MedallionWheelView rotaryWheel;
    private TextView sbBatPill;
    private TextView sbPingPill;
    private FrameLayout modeTrack;
    private View modeIndicator;
    private ObjectAnimator modeIndicatorAnim;
    private ValueAnimator accentTransitionAnim;
    private GradientDrawable modeIndicatorBg;
    private TextView sbModeSmart, sbModeEco, sbModeBal, sbModeTurbo;
    private LinearLayout brightnessPopup;
    private ImageView sbBrightAutoBtn;
    private ImageView sbBrightLockIcon;
    private boolean sliderLocked = false;
    private boolean userDraggingBrightness = false;
    private long lastSidebarBrightWriteMs = 0L;
    private android.database.ContentObserver brightnessObserver;
    private long lastSmartRamTrimMs = 0L;
    private volatile boolean smartThermalActive = false;
    private ChamferedRailContainer floatingAppRail;
    private int maxDeviceBrightness = 255;
    private Runnable afkDimBackRunnable;
    private Runnable afkPixelShiftRunnable;
    private Runnable searchDebounceRunnable;
    private long lastThermalAlertMs = 0L;
    private final LruCache<String, Bitmap> iconCache = new LruCache<String, Bitmap>(2560) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private volatile List<AppEntry> cachedAllApps = null;
    private volatile boolean appsLoading = false;
    private volatile boolean fpsIsKernelReal = false;
    private volatile int displayRefreshHz = 60;
    private ChamferedPopupContainer appTrayPopup;
    private ChamferedPopupContainer activeAudioPicker;
    private View crosshairOverlayView;
    private WindowManager.LayoutParams crosshairLp;
    private int crosshairMode = 0;
    private int crosshairColorIdx = 0;
    private int crosshairSizeIdx = 1;
    private int crosshairOffX = 0;
    private int crosshairOffY = 0;
    private static final int[] CROSSHAIR_COLORS = {0xFF00FF66, 0xFFFFFFFF, 0xFFFF2A4A, 0xFFFFD600, 0xFF00E5FF};
    private static final String[] CROSSHAIR_STYLE_NAMES = {"Mati", "Dot", "Plus", "T-Post", "Cross-Dot", "Hipfire"};
    private static final float[] CROSSHAIR_SCALES = {0.82f, 1.00f, 1.28f};

    private android.media.audiofx.Equalizer gameEqualizer;
    private android.media.audiofx.LoudnessEnhancer gameLoudness;
    private int audioEqMode = 0;
    private static final String[] AUDIO_EQ_NAMES = {"Normal", "Footstep", "Bass", "Vokal"};

    private View visualFilterView;
    private int visualFilterMode = 0;
    private static final String[] VISUAL_FILTER_NAMES = {"Mati", "Hangat", "Redup", "Gelap"};
    private static final int[] VISUAL_FILTER_COLORS = {0x00000000, 0x12FF8A2B, 0x24000000, 0x42000000};

    private View pingOverlayView;
    private TextView tvPingOverlayText;
    private volatile boolean pingActive = false;
    private volatile int lastPingMs = -1;
    private volatile int pingGen = 0;
    private volatile java.net.Socket activePingSocket;
    private Thread pingWorkerThread;

    private View edgeGuardLeft;
    private View edgeGuardRight;
    private int edgeGuardMode = 0;
    private static final String[] EDGE_GUARD_NAMES = {"Mati", "Tipis", "Sedang", "Tebal"};
    private static final int[] EDGE_GUARD_DP = {0, 12, 20, 28};
    private LinearLayout appSearchBar;
    private TextView appTrayTitle, appTrayAddBtn;
    private EditText appSearchInput;
    private String appSearchQuery = "";
    private TextView sbBrightLockBtn;
    private SeekBar sbBrightSeek;
    private volatile int pendingShzBright = -1;
    private volatile boolean shzBrightRunning = false;
    private volatile boolean writeSettingsAutoGrantTried = false;
    private final Runnable shzBrightTask = new Runnable() {
        @Override
        public void run() {
            if (shzBrightRunning) return;
            final int target = pendingShzBright;
            if (target < 0) return;
            pendingShzBright = -1;
            shzBrightRunning = true;
            try {
                AntiFpsDropEngine.setBrightnessRoot(target);
            } catch (Throwable ignored) {
            } finally {
                shzBrightRunning = false;
                if (pendingShzBright >= 0 && bgHandler != null) {
                    bgHandler.removeCallbacks(this);
                    bgHandler.postDelayed(this, 40L);
                }
            }
        }
    };
    private FrameLayout afkOverlayView;
    private View closingAfkOverlayView;
    private View closingSidebarScrimView;
    private View closingSidebarBladeView;
    private final java.util.concurrent.atomic.AtomicLong modeSwitchGen = new java.util.concurrent.atomic.AtomicLong(0L);
    private final java.util.concurrent.atomic.AtomicBoolean resToggleInFlight = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final AtomicBoolean bypassToggleInFlight = new AtomicBoolean(false);
    private Runnable sidebarReopenRunnable;
    private View screenshotFlashView;
    private TextView afkClockView, afkBatView;

    private LinearLayout winBarView;
    private boolean winBarMini = false;
    private volatile String activeFloatingPkg = "";
    private volatile String lastGameBannerPkg = "";
    private volatile int bannerNonGameTicks = 0;
    private volatile long lastGameBannerShownMs = 0L;
    private volatile String lastGameBannerShownPkg = "";
    private volatile String lastShieldedFgPkg = "";
    private GameLaunchBannerOverlay gameLaunchBanner;
    private GameSessionSummaryOverlay gameSessionSummary;
    private volatile long sessionStartMs = 0L;
    private volatile int sessionStartBatPct = -1;
    private volatile int sessionLastBatPct = -1;
    private volatile long sessionFpsSum = 0L;
    private volatile int sessionFpsCount = 0;
    private volatile int sessionMinLow1 = 0;
    private volatile int sessionPeakCpu = 0;
    private volatile int sessionPeakBat = 0;
    private boolean handleDraggedByUser = false;
    private volatile boolean resDownscaled = false;
    private volatile boolean bgFrozen = false;

    private volatile boolean wantHud = false;
    private volatile boolean wantSidebar = false;
    private volatile boolean sidebarOpen = false;
    private boolean dockRight = false;
    private volatile boolean dndBlocked = false;
    private volatile boolean brightLocked = false;
    private volatile boolean fpsStabilityOn = false;
    private boolean brightnessOpen = false;
    private boolean appTrayOpen = false;
    private boolean appPickerMode = false;
    private volatile boolean fpsTrackingActive = false;
    private volatile boolean fgStarted = false;
    private volatile boolean isRooted = false;
    private volatile boolean rootProbeSettled = false;
    private int currentAccentColor = COL_ACCENT_BAL;

    private final List<WheelAction> wheelActions = new ArrayList<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private HandlerThread workerThread;
    private volatile Handler bgHandler;
    private volatile boolean serviceDestroyed = false;

    private void postBg(Runnable r) {
        Handler h = bgHandler;
        if (h != null && r != null && !serviceDestroyed) {
            h.post(r);
        }
    }

    private final Runnable fadeHandleTask = () -> {
        if (edgeHandlePill != null && !sidebarOpen) {
            edgeHandlePill.animate().alpha(0.68f).setDuration(320L).start();
        }
    };

    private volatile int currentFps = 0;
    private volatile int currentFpsLow1 = 0;
    private volatile int fpsMissCount = 0;
    private volatile long winBarShownAtMs = 0L;

    private int readKernelFpsIfRoot(String knownFg) {
        boolean shz = com.ilmi.termon.core.ShizukuBridge.isReady();
        if (!isRooted && !shz) {
            fpsIsKernelReal = false;
            currentFps = 0;
            return -1;
        }
        if (!isRooted) {
            String fg = (knownFg != null && !knownFg.isEmpty()) ? knownFg : com.ilmi.termon.core.GameDetector.getForegroundPackage(this);
            int[] sfStats = AntiFpsDropEngine.readRealForegroundFpsStats(this, fg);
            if (sfStats[0] > 0) {
                int cap = Math.max(30, displayRefreshHz);
                int clampedFps = Math.min(cap, sfStats[0]);
                int clampedLow = Math.min(clampedFps, sfStats[1] > 0 ? sfStats[1] : clampedFps);
                fpsIsKernelReal = true;
                fpsMissCount = 0;
                currentFpsLow1 = clampedLow;
                return clampedFps;
            }
            fpsMissCount++;
            if (fpsMissCount >= 3) {
                fpsIsKernelReal = false;
                currentFpsLow1 = 0;
                currentFps = 0;
            }
            return -1;
        }
        String[] paths = new String[]{
            "/sys/class/drm/sde-crtc-0/measured_fps",
            "/sys/class/graphics/fb0/measured_fps",
            "/sys/module/ged/parameters/gpu_fps",
            "/sys/kernel/fpsgo/common/fpsgo_status"
        };
        for (String p : paths) {
            try {
                java.io.File f = new java.io.File(p);
                if (f.canRead()) {
                    try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f))) {
                        String line = br.readLine();
                        if (line != null) {
                            int parsed = parseFpsNumber(line);
                            if (parsed >= 5 && parsed <= 165) {
                                fpsIsKernelReal = true;
                                return parsed;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            String out = RootHandler.executeCommand("cat /sys/class/drm/sde-crtc-0/measured_fps /sys/class/graphics/fb0/measured_fps /sys/module/ged/parameters/gpu_fps 2>/dev/null | head -n 1");
            if (out != null && !out.trim().isEmpty()) {
                int parsed = parseFpsNumber(out);
                if (parsed >= 5 && parsed <= 165) {
                    fpsIsKernelReal = true;
                    return parsed;
                }
            }
        } catch (Throwable ignored) {}
        String fgRoot = com.ilmi.termon.core.GameDetector.getForegroundPackage(this);
        int[] sfRootStats = AntiFpsDropEngine.readRealForegroundFpsStats(this, fgRoot);
        if (sfRootStats[0] > 0) {
            int cap = Math.max(30, displayRefreshHz);
            int clampedFps = Math.min(cap, sfRootStats[0]);
            int clampedLow = Math.min(clampedFps, sfRootStats[1] > 0 ? sfRootStats[1] : clampedFps);
            fpsIsKernelReal = true;
            fpsMissCount = 0;
            currentFpsLow1 = clampedLow;
            return clampedFps;
        }
        fpsMissCount++;
        if (fpsMissCount >= 3) {
            fpsIsKernelReal = false;
            currentFpsLow1 = 0;
            currentFps = 0;
        }
        return -1;
    }

    private int parseFpsNumber(String raw) {
        if (raw == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,3})(?:\\.\\d+)?").matcher(raw);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (Throwable ignored) {}
        }
        return -1;
    }

    private void loadIconAsync(final String pkg, final ImageView target, final int sizeDp) {
        if (pkg == null || target == null) return;
        target.setTag(pkg);
        Bitmap cached = iconCache.get(pkg);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        if (bgHandler == null) return;
        postBg(() -> {
            Bitmap bmp = iconCache.get(pkg);
            if (bmp == null || bmp.isRecycled()) {
                try {
                    Drawable d = getPackageManager().getApplicationIcon(pkg);
                    int px = Math.max(24, dp(sizeDp));
                    Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, px, px);
                    d.draw(c);
                    iconCache.put(pkg, b);
                    bmp = b;
                } catch (Throwable ignored) {}
            }
            final Bitmap finalBmp = bmp;
            if (finalBmp != null) {
                handler.post(() -> {
                    if (pkg.equals(target.getTag())) {
                        target.setImageBitmap(finalBmp);
                    }
                });
            }
        });
    }

    private static class WheelAction {
        final String id;
        final String title;
        final int iconRes;
        final int ringColor;
        Drawable cachedDrawable;
        String subtitle;
        boolean active;
        boolean needRoot;
        boolean partialMode;
        float tapPop = 0f;
        float ripple = 0f;
        final Runnable onClick;
        Runnable onLongClick;

        WheelAction(String id, String title, int iconRes, int ringColor, String subtitle, Runnable onClick) {
            this.id = id;
            this.title = title;
            this.iconRes = iconRes;
            this.ringColor = ringColor;
            this.subtitle = subtitle;
            this.onClick = onClick;
        }
    }

    private static class AppEntry {
        final String pkg;
        final String label;
        AppEntry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
            fgStarted = true;
        } catch (Throwable t) {
            fgStarted = false;
            stopSelf();
            return;
        }
        activeInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        workerThread = new HandlerThread("termon-telemetry");
        workerThread.start();
        bgHandler = new Handler(workerThread.getLooper());

        SharedPreferences sp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        dockRight = sp.getBoolean("dock_right", false);
        dndBlocked = sp.getBoolean("dnd_blocked", false);
        brightLocked = sp.getBoolean("bright_locked", false);
        bgFrozen = sp.getBoolean("bg_frozen", false);
        crosshairMode = Math.max(0, Math.min(5, sp.getInt("crosshair_mode", 0)));
        crosshairColorIdx = Math.max(0, Math.min(CROSSHAIR_COLORS.length - 1, sp.getInt("crosshair_color", 0)));
        crosshairSizeIdx = Math.max(0, Math.min(CROSSHAIR_SCALES.length - 1, sp.getInt("crosshair_size", 1)));
        crosshairOffX = Math.max(-20, Math.min(20, sp.getInt("crosshair_off_x", 0)));
        crosshairOffY = Math.max(-20, Math.min(20, sp.getInt("crosshair_off_y", 0)));
        if (crosshairMode > 0) handler.post(this::ensureCrosshairOverlay);
        audioEqMode = Math.max(0, Math.min(AUDIO_EQ_NAMES.length - 1, sp.getInt("audio_eq_mode", 0)));
        visualFilterMode = Math.max(0, Math.min(VISUAL_FILTER_COLORS.length - 1, sp.getInt("visual_filter_mode", 0)));
        edgeGuardMode = Math.max(0, Math.min(EDGE_GUARD_DP.length - 1, sp.getInt("edge_guard_mode", 0)));
        if (audioEqMode > 0) {
            final int savedEq = audioEqMode;
            handler.post(() -> { if (!serviceDestroyed) applyAudioEqMode(savedEq); });
        }
        if (visualFilterMode > 0) {
            final int savedFilter = visualFilterMode;
            handler.post(() -> { if (!serviceDestroyed) applyVisualFilterMode(savedFilter); });
        }
        if (edgeGuardMode > 0) {
            final int savedEdge = edgeGuardMode;
            handler.post(() -> { if (!serviceDestroyed) applyEdgeGuardMode(savedEdge); });
        }
        fpsStabilityOn = ProfileState.isAllCoresEnabled(this);
        try {
            int maxPanel = com.ilmi.termon.core.ShizukuBridge.getPanelMaxRefreshHz(this);
            if (maxPanel >= 30 && maxPanel <= 165) displayRefreshHz = maxPanel;
            SharedPreferences hspInit = getSharedPreferences("termon_hz_prefs", MODE_PRIVATE);
            if (hspInit.getInt("refresh_hz", 60) > displayRefreshHz) {
                hspInit.edit().putInt("refresh_hz", displayRefreshHz).apply();
            }
        } catch (Throwable ignored) {}
        postBg(() -> {
            boolean rooted = false;
            try {
                rooted = SecurityToolkit.isRootAvailable();
            } catch (Throwable ignored) {}
            isRooted = rooted;
            rootProbeSettled = true;
            if (rooted) {
                try {
                    int myPid = android.os.Process.myPid();
                    new Thread(() -> RootHandler.executeCommand("echo -900 > /proc/" + myPid + "/oom_score_adj 2>/dev/null")).start();
                } catch (Throwable ignored) {}
            }
            handler.post(() -> {
                if (serviceDestroyed) return;
                updateFpsTrackingState();
                syncWheelStates();
            });
        });
        try {
            android.content.IntentFilter sf = new android.content.IntentFilter("com.ilmi.termon.ACTION_SYNC_SURFACES");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(surfaceSyncReceiver, sf, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(surfaceSyncReceiver, sf);
            }
        } catch (Throwable ignored) {}
        try {
            android.content.IntentFilter scrFilter = new android.content.IntentFilter(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenOnReceiver, scrFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOnReceiver, scrFilter);
            }
        } catch (Throwable ignored) {}
        if (bgHandler != null) {
            postBg(() -> {
                if (RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    com.ilmi.termon.core.ShizukuBridge.whitelistBatteryAndBackground(FloatingMonitorService.this);
                }
            });
        }
        scheduleTelemetryTick();
    }

    private final android.content.BroadcastReceiver surfaceSyncReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            handler.post(() -> {
                if (serviceDestroyed) return;
                int slot = activeModeSlot();
                positionModeIndicator(slot, true);
                animateAccentTransition(accentForSlot(slot));
                syncWheelStates();
            });
        }
    };

    private volatile Runnable telemetryTickRunnable;
    private final android.content.BroadcastReceiver screenOnReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (serviceDestroyed) return;
            Handler h = bgHandler;
            Runnable r = telemetryTickRunnable;
            if (h != null && r != null) {
                h.removeCallbacks(r);
                h.post(r);
            }
        }
    };

    private void updateFpsTrackingState() {
        if (wantHud && rootProbeSettled && !isRooted && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
            wantHud = false;
            hudRunning = false;
            ProfileState.setMonitorOverlayEnabled(this, false);
            removeHud();
        }
        boolean needFps = wantHud || sidebarOpen;
        fpsTrackingActive = needFps;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!fgStarted) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            if (intent.hasExtra(EXTRA_SHOW_HUD)) wantHud = intent.getBooleanExtra(EXTRA_SHOW_HUD, false);
            if (intent.hasExtra(EXTRA_SHOW_SIDEBAR)) {
                wantSidebar = intent.getBooleanExtra(EXTRA_SHOW_SIDEBAR, false);
                getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putBoolean("sidebar_enabled", wantSidebar).apply();
            }
            if (!intent.hasExtra(EXTRA_SHOW_HUD) && !intent.hasExtra(EXTRA_SHOW_SIDEBAR)) {
                wantHud = true;
            }
        } else {
            wantHud = ProfileState.isMonitorOverlayEnabled(this);
            wantSidebar = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("sidebar_enabled", false);
        }

        hudRunning = wantHud;
        sidebarRunning = wantSidebar;
        GamingTile.requestSync(this);

        if (wantHud) ensureHudShown(); else removeHud();
        if (wantSidebar) ensureEdgeHandleShown(); else removeSidebarAll();
        updateFpsTrackingState();
        ProfileState.syncAllSurfaces(this);

        bgFrozen = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("bg_frozen", false);
        boolean keepBgGuard = com.ilmi.termon.core.DailyPerfEngine.isChargeAlarmEnabled(this)
            || com.ilmi.termon.core.DailyPerfEngine.isThermalGuardEnabled(this)
            || com.ilmi.termon.core.DailyPerfEngine.isAntiFcEnabled(this)
            || getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("ratio43_active", false)
            || bgFrozen;
        if (!wantHud && !wantSidebar && !keepBgGuard) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (bgHandler != null) {
            postBg(() -> {
                try {
                    if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        com.ilmi.termon.core.ShizukuBridge.whitelistBatteryAndBackground(FloatingMonitorService.this);
                    }
                } catch (Throwable ignored) {}
            });
        }
        return START_STICKY;
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            iconCache.evictAll();
            cachedAllApps = null;
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (wantSidebar || wantHud) {
            try {
                Intent restart = new Intent(getApplicationContext(), FloatingMonitorService.class);
                restart.putExtra(EXTRA_SHOW_HUD, wantHud);
                restart.putExtra(EXTRA_SHOW_SIDEBAR, wantSidebar);
                int pFlags = PendingIntent.FLAG_ONE_SHOT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
                boolean canBgFgs = Build.VERSION.SDK_INT < Build.VERSION_CODES.S;
                if (!canBgFgs) {
                    android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                    canBgFgs = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
                }
                if (!canBgFgs) return;
                PendingIntent pi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? PendingIntent.getForegroundService(getApplicationContext(), 8401, restart, pFlags)
                    : PendingIntent.getService(getApplicationContext(), 8401, restart, pFlags);
                AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                if (am != null) {
                    am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1200L, pi);
                }
            } catch (Throwable ignored) {}
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Termon Overlay", NotificationManager.IMPORTANCE_LOW);
            NotificationChannel alertCh = new NotificationChannel(THERMAL_ALERT_CHANNEL_ID, Lang.t(this, "Termon Thermal Alerts", "Peringatan Suhu Termon"), NotificationManager.IMPORTANCE_HIGH);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(ch);
                nm.createNotificationChannel(alertCh);
            }
        }
    }

    private void maybeNotifyThermalAlert(int cpuTemp) {
        if (cpuTemp <= 0 || serviceDestroyed) return;
        int limit = ProfileState.getThermalAlertLimit(this);
        if (limit <= 0 || cpuTemp < limit) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastThermalAlertMs < 120_000L) return;
        if (Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        lastThermalAlertMs = now;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                Notification n = new NotificationCompat.Builder(this, THERMAL_ALERT_CHANNEL_ID)
                    .setContentTitle(Lang.t(this, "CPU Thermal Alert " + cpuTemp + "°C", "Peringatan Suhu CPU " + cpuTemp + "°C"))
                    .setContentText(Lang.t(this, "Temperature exceeded " + limit + "°C limit. Consider reducing load or enabling Cooling Mode.", "Suhu melebihi batas " + limit + "°C. Pertimbangkan turunkan beban atau aktifkan Mode Cooling."))
                    .setSmallIcon(R.drawable.ic_notif_termon)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build();
                nm.notify(THERMAL_ALERT_NOTIF_ID, n);
            }
        } catch (Throwable ignored) {}
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(Lang.t(this, "Game Sidebar active", "Panel Pintasan Game aktif"))
            .setContentText(Lang.t(this, "FPS HUD and screen shortcuts are running in the background", "HUD FPS dan pintasan layar berjalan di latar belakang"))
            .setSmallIcon(R.drawable.ic_notif_termon)
            .setOngoing(true)
            .build();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private boolean canDrawOverlayNow() {
        return windowManager != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this));
    }

    private int[] getSafeOverlayInsets() {
        int left = 0;
        int top = 0;
        int right = 0;
        int bottom = 0;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
                android.view.WindowInsets wi = windowManager.getCurrentWindowMetrics().getWindowInsets();
                android.graphics.Insets ins = wi.getInsetsIgnoringVisibility(
                    android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.systemBars()
                );
                left = Math.max(0, ins.left);
                top = Math.max(0, ins.top);
                right = Math.max(0, ins.right);
                bottom = Math.max(0, ins.bottom);
            }
        } catch (Throwable ignored) {}
        return new int[]{left, top, right, bottom};
    }

    private int[] getDisplayCutoutInsets() {
        int left = 0, top = 0, right = 0, bottom = 0;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
                android.view.WindowInsets wi = windowManager.getMaximumWindowMetrics().getWindowInsets();
                android.graphics.Insets ins = wi.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.displayCutout());
                left = Math.max(0, ins.left);
                top = Math.max(0, ins.top);
                right = Math.max(0, ins.right);
                bottom = Math.max(0, ins.bottom);
            }
        } catch (Throwable ignored) {}
        return new int[]{left, top, right, bottom};
    }

    private int[] getRealScreenSize() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
                android.graphics.Rect b = windowManager.getMaximumWindowMetrics().getBounds();
                if (b.width() > 0 && b.height() > 0) {
                    return new int[]{b.width(), b.height()};
                }
            }
            if (windowManager != null && windowManager.getDefaultDisplay() != null) {
                android.graphics.Point p = new android.graphics.Point();
                windowManager.getDefaultDisplay().getRealSize(p);
                if (p.x > 0 && p.y > 0) {
                    return new int[]{p.x, p.y};
                }
            }
        } catch (Throwable ignored) {}
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    private void applyCutoutEdge(WindowManager.LayoutParams lp) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
    }

    private GradientDrawable roundedBox(int fill, int stroke, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    private int withAlpha(int color, int alpha0to255) {
        return (color & 0x00FFFFFF) | ((Math.max(0, Math.min(255, alpha0to255))) << 24);
    }

    private int activeModeSlot() {
        if (ProfileState.isSmartModeEnabled(this)) return 0;
        int m = ProfileState.getMode(this);
        if (m == ProfileState.MODE_COOL) return 1;
        if (m == ProfileState.MODE_TURBO) return 3;
        return 2;
    }

    private int accentForSlot(int slot) {
        if (slot == 0) return COL_ACCENT_SMART;
        if (slot == 1) return COL_ACCENT_ECO;
        if (slot == 3) return COL_ACCENT_TURBO;
        return COL_ACCENT_BAL;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachBounce(View v) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90L).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(170L).setInterpolator(MAC_SPRING).start();
            }
            return false;
        });
    }

    private LinearLayout buildMetricSlot(int iconRes, boolean first) {
        LinearLayout slot = new LinearLayout(this);
        slot.setOrientation(LinearLayout.HORIZONTAL);
        slot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        if (!first) slp.leftMargin = dp(8);
        slot.setLayoutParams(slp);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(12), dp(12));
        ilp.rightMargin = dp(3);
        iv.setLayoutParams(ilp);
        slot.addView(iv);

        TextView tv = new TextView(this);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            tv.setFontFeatureSettings("tnum");
        }
        tv.setIncludeFontPadding(false);
        tv.setText("--");
        slot.addView(tv);
        return slot;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void ensureHudShown() {
        if (hudView != null || !canDrawOverlayNow()) return;

        hudView = new LinearLayout(this);
        hudView.setOrientation(LinearLayout.HORIZONTAL);
        hudView.setGravity(Gravity.CENTER_VERTICAL);
        hudView.setPadding(dp(10), dp(6), dp(9), dp(6));
        hudView.setBackground(roundedBox(0xE80A0E15, 0x33FFFFFF, 22f));

        LinearLayout fpsSlot = buildMetricSlot(R.drawable.ic_hud_fps, true);
        ivFps = (ImageView) fpsSlot.getChildAt(0);
        tvFps = (TextView) fpsSlot.getChildAt(1);
        tvFps.setText("--");
        tvFps.setTextColor(COL_ACCENT_ECO);
        ivFps.setColorFilter(0xD8FFFFFF);
        hudView.addView(fpsSlot);

        metricsExtra = new LinearLayout(this);
        metricsExtra.setOrientation(LinearLayout.HORIZONTAL);
        metricsExtra.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout cpuSlot = buildMetricSlot(R.drawable.ic_hud_cpu, false);
        ivCpu = (ImageView) cpuSlot.getChildAt(0);
        tvCpu = (TextView) cpuSlot.getChildAt(1);
        metricsExtra.addView(cpuSlot);

        LinearLayout gpuSlot = buildMetricSlot(R.drawable.ic_hud_gpu, false);
        ivGpu = (ImageView) gpuSlot.getChildAt(0);
        tvGpu = (TextView) gpuSlot.getChildAt(1);
        metricsExtra.addView(gpuSlot);

        LinearLayout batSlot = buildMetricSlot(R.drawable.ic_hud_bat, false);
        ivBat = (ImageView) batSlot.getChildAt(0);
        tvBat = (TextView) batSlot.getChildAt(1);
        metricsExtra.addView(batSlot);
        hudView.addView(metricsExtra);

        hudChevron = new ChevronIconView(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(12), dp(14));
        clp.leftMargin = dp(5);
        hudChevron.setLayoutParams(clp);
        hudChevron.setPointRight(collapsed);
        hudView.addView(hudChevron);

        hudParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        applyCutoutEdge(hudParams);
        int[] safeIns = getSafeOverlayInsets();
        hudParams.gravity = Gravity.TOP | Gravity.START;
        hudParams.x = Math.max(dp(12), safeIns[0] + dp(8));
        hudParams.y = Math.max(dp(48), safeIns[1] + dp(8));

        hudView.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;
            private boolean dragged;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        ix = hudParams.x;
                        iy = hudParams.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - tx);
                        int dy = Math.round(e.getRawY() - ty);
                        if (Math.abs(dx) > dp(12) || Math.abs(dy) > dp(12)) dragged = true;
                        hudParams.x = ix + dx;
                        hudParams.y = iy + dy;
                        clampHudCoords();
                        try { if (hudView != null && hudView.isAttachedToWindow()) windowManager.updateViewLayout(hudView, hudParams); } catch (Throwable ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) toggleHudCollapse();
                        else {
                            clampHudCoords();
                            try { if (hudView != null && hudView.isAttachedToWindow()) windowManager.updateViewLayout(hudView, hudParams); } catch (Throwable ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        dragged = false;
                        clampHudCoords();
                        try { if (hudView != null && hudView.isAttachedToWindow()) windowManager.updateViewLayout(hudView, hudParams); } catch (Throwable ignored) {}
                        return true;
                }
                return false;
            }
        });

        try {
            windowManager.addView(hudView, hudParams);
        } catch (Throwable ignored) {
            clearHudViewRefs();
        }
    }

    private void clearHudViewRefs() {
        hudView = null;
        metricsExtra = null;
        tvFps = null;
        tvCpu = null;
        tvGpu = null;
        tvBat = null;
        ivFps = null;
        ivCpu = null;
        ivGpu = null;
        ivBat = null;
        hudChevron = null;
    }

    private void removeHud() {
        View hv = hudView;
        clearHudViewRefs();
        if (hv != null) {
            try { hv.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && hv.isAttachedToWindow()) windowManager.removeView(hv); } catch (Throwable ignored) {}
        }
    }

    private void clampHudCoords() {
        if (hudParams == null) return;
        int[] realSz = getRealScreenSize();
        int[] safeIns = getSafeOverlayInsets();
        int w = (hudView != null && hudView.getWidth() > 0) ? hudView.getWidth() : dp(120);
        int h = (hudView != null && hudView.getHeight() > 0) ? hudView.getHeight() : dp(30);
        int minX = Math.max(dp(6), safeIns[0] + dp(4));
        int maxX = Math.max(minX, realSz[0] - safeIns[2] - w - dp(6));
        int minY = Math.max(dp(6), safeIns[1] + dp(4));
        int maxY = Math.max(minY, realSz[1] - safeIns[3] - h - dp(6));
        hudParams.x = Math.max(minX, Math.min(maxX, hudParams.x));
        hudParams.y = Math.max(minY, Math.min(maxY, hudParams.y));
    }

    private void toggleHudCollapse() {
        collapsed = !collapsed;
        if (hudChevron != null) hudChevron.setPointRight(collapsed);
        if (metricsExtra != null) {
            metricsExtra.animate().cancel();
            if (collapsed) {
                metricsExtra.setPivotX(0f);
                metricsExtra.animate()
                    .alpha(0f)
                    .scaleX(0.86f)
                    .scaleY(0.92f)
                    .setDuration(140L)
                    .setInterpolator(MAC_CLOSE_EASE)
                    .withEndAction(() -> {
                        if (collapsed && metricsExtra != null) {
                            metricsExtra.setVisibility(View.GONE);
                        }
                    })
                    .start();
            } else {
                metricsExtra.setVisibility(View.VISIBLE);
                metricsExtra.setPivotX(0f);
                metricsExtra.setAlpha(0f);
                metricsExtra.setScaleX(0.86f);
                metricsExtra.setScaleY(0.92f);
                metricsExtra.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(MAC_SPRING)
                    .start();
            }
        }
    }

    private void styleEdgeHandlePill() {
        if (edgeHandlePill == null) return;
        float r = dp(8);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0xF0E4E4E7);
        pillBg.setStroke(dp(1.2f), withAlpha(currentAccentColor, 235));
        if (dockRight) {
            pillBg.setCornerRadii(new float[]{r, r, 0f, 0f, 0f, 0f, r, r});
        } else {
            pillBg.setCornerRadii(new float[]{0f, 0f, r, r, r, r, 0f, 0f});
        }
        edgeHandlePill.setBackground(pillBg);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) edgeHandlePill.getLayoutParams();
        if (lp != null) {
            lp.gravity = Gravity.CENTER_VERTICAL | (dockRight ? Gravity.END : Gravity.START);
            edgeHandlePill.setLayoutParams(lp);
        }
    }

    private void scheduleHandleIdleFade() {
        handler.removeCallbacks(fadeHandleTask);
        if (edgeHandlePill != null) {
            edgeHandlePill.animate().alpha(0.92f).setDuration(140L).start();
        }
        handler.postDelayed(fadeHandleTask, 3200L);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void ensureEdgeHandleShown() {
        if (!canDrawOverlayNow()) return;
        if (edgeHandleView != null) {
            updateHandleGravity();
            return;
        }
        currentAccentColor = accentForSlot(activeModeSlot());
        edgeHandleView = new FrameLayout(this);

        edgeHandlePill = new View(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(5.5f), dp(56));
        plp.gravity = Gravity.CENTER_VERTICAL | (dockRight ? Gravity.END : Gravity.START);
        edgeHandlePill.setLayoutParams(plp);
        edgeHandleView.addView(edgeHandlePill);
        styleEdgeHandlePill();

        handleParams = new WindowManager.LayoutParams(
            dp(26),
            dp(80),
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handleParams.setFitInsetsTypes(0);
        }
        applyCutoutEdge(handleParams);
        handleParams.gravity = Gravity.TOP | (dockRight ? Gravity.END : Gravity.START);
        handleParams.x = 0;
        handleParams.y = computeHandleYForCurrentOrientation();

        edgeHandleView.setOnTouchListener(new View.OnTouchListener() {
            private int iy;
            private float tx, ty;
            private boolean draggedVert;
            private boolean swipedOpen;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        iy = handleParams.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        draggedVert = false;
                        swipedOpen = false;
                        handler.removeCallbacks(fadeHandleTask);
                        if (edgeHandlePill != null) {
                            edgeHandlePill.animate().alpha(1f).scaleY(1.12f).scaleX(1.25f).setDuration(110L).start();
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        float inward = dockRight ? -dx : dx;
                        if (inward > 0 && edgeHandlePill != null && !swipedOpen) {
                            float pull = Math.min(dp(8), inward * 0.35f);
                            edgeHandlePill.setTranslationX(dockRight ? -pull : pull);
                        }
                        if (inward > dp(12) && Math.abs(inward) > Math.abs(dy) && !swipedOpen) {
                            swipedOpen = true;
                            if (edgeHandlePill != null) edgeHandlePill.setTranslationX(0f);
                            HapticFeedback.tap(v);
                            openGameSidebarPanel();
                            return true;
                        }
                        if (Math.abs(dy) > dp(10) && !swipedOpen) {
                            draggedVert = true;
                            handleDraggedByUser = true;
                            int screenH = getResources().getDisplayMetrics().heightPixels;
                            int minY = isLandscapeNow() ? dp(12) : dp(56);
                            int maxY = Math.max(minY + dp(20), screenH - dp(96));
                            handleParams.y = Math.max(minY, Math.min(maxY, iy + Math.round(dy)));
                            saveHandleYForCurrentOrientation(handleParams.y);
                            try { if (edgeHandleView != null && edgeHandleView.isAttachedToWindow()) windowManager.updateViewLayout(edgeHandleView, handleParams); } catch (Throwable ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (edgeHandlePill != null) {
                            edgeHandlePill.animate().scaleY(1f).scaleX(1f).translationX(0f).setDuration(150L).setInterpolator(MAC_SPRING).start();
                        }
                        if (!draggedVert && !swipedOpen && e.getAction() == MotionEvent.ACTION_UP) {
                            HapticFeedback.tap(v);
                            openGameSidebarPanel();
                        } else {
                            scheduleHandleIdleFade();
                        }
                        return true;
                }
                return false;
            }
        });

        try {
            windowManager.addView(edgeHandleView, handleParams);
            sSidebarActive = true;
            scheduleHandleIdleFade();
            ProfileState.syncAllSurfaces(this);
        } catch (Throwable ignored) {
            edgeHandleView = null;
            edgeHandlePill = null;
        }
    }

    private boolean isLandscapeNow() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        if (cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) return true;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels > dm.heightPixels;
    }

    private int computeHandleYForCurrentOrientation() {
        boolean land = isLandscapeNow();
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int minY = land ? dp(12) : dp(56);
        int maxY = Math.max(minY + dp(20), screenH - dp(96));
        int defY = land ? dp(16) : Math.round(screenH * 0.34f);
        SharedPreferences sp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        int saved = sp.getInt(land ? "handle_y_land" : "handle_y_port", -1);
        int target = saved >= 0 ? saved : defY;
        return Math.max(minY, Math.min(maxY, target));
    }

    private void saveHandleYForCurrentOrientation(int yPx) {
        boolean land = isLandscapeNow();
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt(land ? "handle_y_land" : "handle_y_port", yPx).apply();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (fgStarted && !serviceDestroyed) {
            try {
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) nm.notify(NOTIF_ID, buildNotification());
            } catch (Throwable ignored) {}
        }
        handler.post(() -> {
            if (edgeGuardMode > 0) {
                removeEdgeGuardOverlays();
                ensureEdgeGuardOverlays();
            }
            if (hudView != null && hudParams != null && hudView.isAttachedToWindow()) {
                clampHudCoords();
                try { windowManager.updateViewLayout(hudView, hudParams); } catch (Throwable ignored) {}
            }
            updateHandleGravity();
            if (sidebarOpen) {
                closeGameSidebarPanel();
                if (sidebarReopenRunnable != null) {
                    handler.removeCallbacks(sidebarReopenRunnable);
                }
                sidebarReopenRunnable = () -> {
                    sidebarReopenRunnable = null;
                    if (!serviceDestroyed) openGameSidebarPanel();
                };
                handler.postDelayed(sidebarReopenRunnable, 120L);
            } else if (edgeHandlePill != null) {
                edgeHandlePill.setAlpha(0.68f);
            }
        });
    }

    private void updateHandleGravity() {
        if (edgeHandleView == null || handleParams == null) return;
        handleParams.gravity = Gravity.TOP | (dockRight ? Gravity.END : Gravity.START);
        handleParams.x = 0;
        handleParams.y = computeHandleYForCurrentOrientation();
        styleEdgeHandlePill();
        try {
            if (edgeHandleView.isAttachedToWindow()) {
                windowManager.updateViewLayout(edgeHandleView, handleParams);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showMacWindowBar(String pkg, String appLabel, Rect bounds) {
        if (!canDrawOverlayNow()) return;
        winBarShownAtMs = System.currentTimeMillis();
        removeMacWindowBar();
        activeFloatingPkg = pkg;
        winBarMini = false;

        int barW = Math.max(dp(220), bounds != null ? bounds.width() : dp(260));
        int barH = dp(36);

        winBarView = new LinearLayout(this);
        winBarView.setOrientation(LinearLayout.HORIZONTAL);
        winBarView.setGravity(Gravity.CENTER_VERTICAL);
        winBarView.setPadding(dp(11), 0, dp(10), 0);
        winBarView.setBackground(roundedBox(0xF210151F, 0x33FFFFFF, 14f));

        View btnClose = buildTrafficDot(0xFFFF5F56);
        btnClose.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            final String target = activeFloatingPkg;
            removeMacWindowBar();
            if (!target.isEmpty() && target.matches("^[a-zA-Z0-9._]+$") && (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady())) {
                postBg(() -> {
                    if (isRooted) SecurityToolkit.runRootCmd("am force-stop " + target + " 2>/dev/null; true");
                    else com.ilmi.termon.core.ShizukuBridge.exec("am force-stop " + target + " 2>/dev/null; true");
                });
            } else {
                try {
                    Intent home = new Intent(Intent.ACTION_MAIN);
                    home.addCategory(Intent.CATEGORY_HOME);
                    home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(home);
                } catch (Throwable ignored) {}
            }
        });

        View btnMin = buildTrafficDot(0xFFFFBD2E);
        btnMin.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            toggleMacBarCompact();
        });

        View btnMax = buildTrafficDot(0xFF27C93F);
        btnMax.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            final String target = activeFloatingPkg;
            removeMacWindowBar();
            if (!target.isEmpty()) {
                AntiFpsDropEngine.launchFullscreenApp(this, target);
            }
        });

        winBarView.addView(btnClose);
        winBarView.addView(btnMin);
        winBarView.addView(btnMax);

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.HORIZONTAL);
        titleWrap.setGravity(Gravity.CENTER);
        titleWrap.setTag("win_bar_title_wrap");
        LinearLayout.LayoutParams twlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        twlp.leftMargin = dp(4);
        twlp.rightMargin = dp(4);
        titleWrap.setLayoutParams(twlp);

        try {
            Drawable ic = getPackageManager().getApplicationIcon(pkg);
            ImageView appIv = new ImageView(this);
            appIv.setImageDrawable(ic);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(15), dp(15));
            ilp.rightMargin = dp(6);
            appIv.setLayoutParams(ilp);
            titleWrap.addView(appIv);
        } catch (Throwable ignored) {}

        TextView tvTitle = new TextView(this);
        tvTitle.setText(appLabel);
        tvTitle.setTextColor(COL_TEXT_PRI);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleWrap.addView(tvTitle);
        winBarView.addView(titleWrap);

        TextView grip = new TextView(this);
        grip.setText("⠿");
        grip.setTextColor(0x8094A3B8);
        grip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        grip.setTag("win_bar_grip");
        winBarView.addView(grip);

        winBarParams = new WindowManager.LayoutParams(
            barW,
            barH,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        applyCutoutEdge(winBarParams);
        int[] wbSafe = getSafeOverlayInsets();
        android.util.DisplayMetrics wbDm = getResources().getDisplayMetrics();
        int initMinX = Math.max(dp(4), wbSafe[0] + dp(4));
        int initMaxX = Math.max(initMinX, wbDm.widthPixels - wbSafe[2] - barW - dp(4));
        int initMinY = Math.max(dp(10), wbSafe[1] + dp(4));
        int initMaxY = Math.max(initMinY, wbDm.heightPixels - wbSafe[3] - barH - dp(4));
        winBarParams.gravity = Gravity.TOP | Gravity.START;
        winBarParams.x = Math.max(initMinX, Math.min(initMaxX, bounds != null ? bounds.left : dp(28)));
        winBarParams.y = Math.max(initMinY, Math.min(initMaxY, bounds != null ? (bounds.top - barH - dp(6)) : dp(42)));

        winBarView.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy, minX, maxX, minY, maxY;
            private float tx, ty;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        int[] ins = getSafeOverlayInsets();
                        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                        int curW = winBarView != null && winBarView.getWidth() > 0 ? winBarView.getWidth() : barW;
                        int curH = winBarView != null && winBarView.getHeight() > 0 ? winBarView.getHeight() : barH;
                        minX = Math.max(dp(4), ins[0] + dp(4));
                        maxX = Math.max(minX, dm.widthPixels - ins[2] - curW - dp(4));
                        minY = Math.max(dp(8), ins[1] + dp(4));
                        maxY = Math.max(minY, dm.heightPixels - ins[3] - curH - dp(4));
                        ix = winBarParams.x;
                        iy = winBarParams.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE:
                        winBarParams.x = Math.max(minX, Math.min(maxX, ix + Math.round(e.getRawX() - tx)));
                        winBarParams.y = Math.max(minY, Math.min(maxY, iy + Math.round(e.getRawY() - ty)));
                        try { if (winBarView != null && winBarView.isAttachedToWindow()) windowManager.updateViewLayout(winBarView, winBarParams); } catch (Throwable ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                }
                return false;
            }
        });

        try {
            windowManager.addView(winBarView, winBarParams);
            winBarView.setAlpha(0f);
            winBarView.setScaleX(0.94f);
            winBarView.setScaleY(0.94f);
            winBarView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(MAC_SPRING).start();
        } catch (Throwable ignored) {
            winBarView = null;
        }
    }

    private View buildTrafficDot(int color) {
        FrameLayout hit = new FrameLayout(this);
        hit.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
        View dot = new View(this);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(10.5f), dp(10.5f));
        dlp.gravity = Gravity.CENTER;
        dot.setLayoutParams(dlp);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        dot.setBackground(bg);
        hit.addView(dot);
        attachBounce(hit);
        return hit;
    }

    private void toggleMacBarCompact() {
        if (winBarView == null || winBarParams == null) return;
        winBarMini = !winBarMini;
        View titleWrap = winBarView.findViewWithTag("win_bar_title_wrap");
        View grip = winBarView.findViewWithTag("win_bar_grip");
        if (titleWrap != null) titleWrap.setVisibility(winBarMini ? View.GONE : View.VISIBLE);
        if (grip != null) grip.setVisibility(winBarMini ? View.GONE : View.VISIBLE);
        winBarParams.width = winBarMini ? WindowManager.LayoutParams.WRAP_CONTENT : Math.max(dp(210), AntiFpsDropEngine.computeFreeformBounds(this).width());
        try { windowManager.updateViewLayout(winBarView, winBarParams); } catch (Throwable ignored) {}
    }

    private void removeGameLaunchBanner() {
        if (gameLaunchBanner != null) gameLaunchBanner.dismiss();
    }

    private void showCyberGameLaunchBanner(final String pkg, final int cpuPctNow, final int ramPctNow) {
        if (serviceDestroyed || windowManager == null) return;
        if (gameLaunchBanner == null) {
            gameLaunchBanner = new GameLaunchBannerOverlay(this, windowManager, handler);
        }
        gameLaunchBanner.show(pkg, activeModeSlot(), isRooted, cpuPctNow, ramPctNow, overlayType());
    }

    private void removeMacWindowBar() {
        View wb = winBarView;
        winBarView = null;
        if (wb != null) {
            try { wb.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && wb.isAttachedToWindow()) windowManager.removeView(wb); } catch (Throwable ignored) {}
        }
        activeFloatingPkg = "";
        winBarMini = false;
    }

    private int resolveDeviceMaxBrightness() {
        int maxB = 255;
        try {
            int resId = android.content.res.Resources.getSystem().getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android");
            if (resId != 0) {
                int v = android.content.res.Resources.getSystem().getInteger(resId);
                if (v >= 255 && v <= 16383) maxB = v;
            }
        } catch (Throwable ignored) {}
        try {
            int cur = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            if (cur > maxB) {
                if (cur <= 1023) maxB = 1023;
                else if (cur <= 2047) maxB = 2047;
                else if (cur <= 4095) maxB = 4095;
                else maxB = Math.max(maxB, cur);
            }
        } catch (Throwable ignored) {}
        return maxB;
    }

    private int sliderToBrightness(int progress) {
        int minB = Math.max(4, Math.round(maxDeviceBrightness * 0.02f));
        double norm = Math.max(0.0, Math.min(1.0, progress / 1000.0));
        double curved = Math.pow(norm, 1.8);
        return Math.max(minB, Math.min(maxDeviceBrightness, minB + (int) Math.round(curved * (maxDeviceBrightness - minB))));
    }

    private int brightnessToSlider(int bri) {
        int minB = Math.max(4, Math.round(maxDeviceBrightness * 0.02f));
        double norm = Math.max(0.0, Math.min(1.0, (bri - minB) / (double) Math.max(1, maxDeviceBrightness - minB)));
        return Math.max(0, Math.min(1000, (int) Math.round(Math.pow(norm, 1.0 / 1.8) * 1000.0)));
    }

    private void syncBrightnessFromSystem(boolean animate) {
        if (sbBrightSeek == null || userDraggingBrightness) return;
        if ((SystemClock.uptimeMillis() - lastSidebarBrightWriteMs) < 350L) return;
        try {
            int liveB = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
            if (liveB < 0) return;
            if (liveB > maxDeviceBrightness) {
                if (liveB <= 1023) maxDeviceBrightness = 1023;
                else if (liveB <= 2047) maxDeviceBrightness = 2047;
                else if (liveB <= 4095) maxDeviceBrightness = 4095;
                else maxDeviceBrightness = liveB;
            }
            boolean autoNow = isAutoBrightnessEnabled();
            if (brightLocked == autoNow) {
                brightLocked = !autoNow;
                boolean autoOn = !brightLocked && !sliderLocked;
                if (sbBrightAutoBtn != null) {
                    sbBrightAutoBtn.setColorFilter(autoOn ? currentAccentColor : COL_TEXT_SEC);
                    sbBrightAutoBtn.setBackground(autoOn
                        ? roundedBox(withAlpha(currentAccentColor, 42), withAlpha(currentAccentColor, 160), 6f)
                        : roundedBox(0x12FFFFFF, 0x1AFFFFFF, 6f));
                }
            }
            int targetProg = brightnessToSlider(liveB);
            int curProg = sbBrightSeek.getProgress();
            if (Math.abs(curProg - targetProg) >= 4) {
                if (animate) {
                    ObjectAnimator.ofInt(sbBrightSeek, "progress", curProg, targetProg).setDuration(180L).start();
                } else {
                    sbBrightSeek.setProgress(targetProg);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void registerBrightnessObserver() {
        unregisterBrightnessObserver();
        try {
            brightnessObserver = new android.database.ContentObserver(handler) {
                @Override
                public void onChange(boolean selfChange) {
                    if (sidebarOpen) syncBrightnessFromSystem(true);
                }
            };
            getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver);
            getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, brightnessObserver);
            getContentResolver().registerContentObserver(
                Settings.System.getUriFor("screen_brightness_float"), false, brightnessObserver);
        } catch (Throwable ignored) {}
    }

    private void unregisterBrightnessObserver() {
        if (brightnessObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(brightnessObserver);
            } catch (Throwable ignored) {}
            brightnessObserver = null;
        }
    }

    private void setSystemLowPowerMode(boolean enable) {
        final String val = enable ? "1" : "0";
        if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
            Runnable task = () -> {
                try {
                    if (isRooted) {
                        RootHandler.executeCommand("settings put global low_power " + val);
                    } else if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        com.ilmi.termon.core.ShizukuBridge.exec("settings put global low_power " + val);
                    }
                } catch (Throwable ignored) {}
            };
            if (bgHandler != null) postBg(task);
            else new Thread(task).start();
            return;
        }
        try {
            if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                Settings.Global.putInt(getContentResolver(), "low_power", enable ? 1 : 0);
            }
        } catch (Throwable ignored) {}
    }

    private void prewarmAppListAsync() {
        if (cachedAllApps != null || appsLoading || bgHandler == null) return;
        appsLoading = true;
        postBg(() -> {
            List<AppEntry> loaded = new ArrayList<>();
            try {
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(main, 0);
                Set<String> seen = new LinkedHashSet<>();
                seen.add(getPackageName());
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || seen.contains(pkg)) continue;
                    seen.add(pkg);
                    CharSequence cs = ri.loadLabel(getPackageManager());
                    String lbl = cs != null ? cs.toString() : pkg;
                    loaded.add(new AppEntry(pkg, lbl));
                }
            } catch (Throwable ignored) {}
            cachedAllApps = loaded;
            appsLoading = false;
            handler.post(() -> {
                if (appTrayOpen && appPickerMode) renderAppTray();
            });
        });
    }

    private void launchScreenRecordWithAudio(int audioMode) {
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("rec_audio_mode", audioMode).apply();
        closeGameSidebarPanel();
        if (ScreenRecordService.hasCachedProjectionToken()) {
            handler.postDelayed(() -> ScreenRecordService.startWithCachedToken(this, audioMode), 180L);
            return;
        }
        handler.postDelayed(() -> {
            try {
                Intent i = new Intent(this, ScreenRecordPermissionActivity.class);
                i.putExtra(ScreenRecordService.EXTRA_AUDIO_MODE, audioMode);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(i);
            } catch (Throwable ignored) {}
        }, 200L);
    }

    private void saveCrosshairPrefs() {
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit()
            .putInt("crosshair_mode", crosshairMode)
            .putInt("crosshair_color", crosshairColorIdx)
            .putInt("crosshair_size", crosshairSizeIdx)
            .putInt("crosshair_off_x", crosshairOffX)
            .putInt("crosshair_off_y", crosshairOffY)
            .apply();
    }

    private void applyCrosshairState() {
        saveCrosshairPrefs();
        if (crosshairMode == 0) {
            removeCrosshairOverlay();
        } else {
            ensureCrosshairOverlay();
        }
        syncWheelStates();
    }

    private void ensureCrosshairOverlay() {
        if (windowManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;
        int col = CROSSHAIR_COLORS[Math.max(0, Math.min(CROSSHAIR_COLORS.length - 1, crosshairColorIdx))];
        float sc = CROSSHAIR_SCALES[Math.max(0, Math.min(CROSSHAIR_SCALES.length - 1, crosshairSizeIdx))];
        if (crosshairOverlayView == null) {
            CrosshairView cv = new CrosshairView(this);
            cv.configure(crosshairMode, col, sc);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(48), dp(48),
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.CENTER;
            lp.x = dp(crosshairOffX);
            lp.y = dp(crosshairOffY);
            applyCutoutEdge(lp);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lp.setFitInsetsTypes(0);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lp.alpha = 0.78f;
            }
            try {
                windowManager.addView(cv, lp);
                crosshairOverlayView = cv;
                crosshairLp = lp;
            } catch (Throwable ignored) {}
        } else if (crosshairOverlayView instanceof CrosshairView) {
            ((CrosshairView) crosshairOverlayView).configure(crosshairMode, col, sc);
            if (crosshairLp != null) {
                crosshairLp.x = dp(crosshairOffX);
                crosshairLp.y = dp(crosshairOffY);
                try { windowManager.updateViewLayout(crosshairOverlayView, crosshairLp); } catch (Throwable ignored) {}
            }
        }
    }

    private void removeCrosshairOverlay() {
        if (crosshairOverlayView != null && windowManager != null) {
            try { windowManager.removeView(crosshairOverlayView); } catch (Throwable ignored) {}
            crosshairOverlayView = null;
            crosshairLp = null;
        }
    }

    private void openCrosshairPicker() {
        if (sidebarScrimView == null) {
            crosshairMode = (crosshairMode + 1) % CROSSHAIR_STYLE_NAMES.length;
            applyCrosshairState();
            return;
        }
        if (activeAudioPicker != null) {
            dismissAudioPicker(true);
            return;
        }
        setSidebarShellVisible(false);

        final FrameLayout scrim = (FrameLayout) sidebarScrimView;
        final ChamferedPopupContainer pop = new ChamferedPopupContainer(this);
        pop.setAccentColor(CROSSHAIR_COLORS[crosshairColorIdx]);
        pop.setOrientation(LinearLayout.VERTICAL);
        pop.setPadding(dp(15), dp(13), dp(15), dp(14));
        pop.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(286), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        pop.setLayoutParams(lp);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(10);
        hdr.setLayoutParams(hlp);

        TextView title = new TextView(this);
        title.setText("Crosshair Pro");
        title.setTextColor(0xFFF4F7FB);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(title);

        FrameLayout btnClose = new FrameLayout(this);
        btnClose.setBackground(roundedBox(0x18FFFFFF, 0x30FFFFFF, 8f));
        btnClose.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        ImageView xIc = new ImageView(this);
        xIc.setImageResource(R.drawable.ic_close_small);
        xIc.setColorFilter(0xFFD8E4F0);
        FrameLayout.LayoutParams xilp = new FrameLayout.LayoutParams(dp(14), dp(14));
        xilp.gravity = Gravity.CENTER;
        xIc.setLayoutParams(xilp);
        btnClose.addView(xIc);
        attachBounce(btnClose);
        btnClose.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            dismissAudioPicker(true);
        });
        hdr.addView(btnClose);
        pop.addView(hdr);

        final TextView[] styleBtns = new TextView[CROSSHAIR_STYLE_NAMES.length];
        LinearLayout styleRow1 = new LinearLayout(this);
        styleRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp1.bottomMargin = dp(6);
        styleRow1.setLayoutParams(srlp1);
        LinearLayout styleRow2 = new LinearLayout(this);
        styleRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp2.bottomMargin = dp(10);
        styleRow2.setLayoutParams(srlp2);

        final Runnable[] refreshUiRef = new Runnable[1];
        for (int i = 0; i < CROSSHAIR_STYLE_NAMES.length; i++) {
            final int idx = i;
            TextView b = new TextView(this);
            b.setText(i == 0 ? Lang.t(this, "Off", "Mati") : CROSSHAIR_STYLE_NAMES[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(4), dp(8), dp(4), dp(8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 3 != 2) blp.rightMargin = dp(6);
            b.setLayoutParams(blp);
            attachBounce(b);
            b.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                crosshairMode = idx;
                applyCrosshairState();
                if (refreshUiRef[0] != null) refreshUiRef[0].run();
            });
            styleBtns[i] = b;
            if (i < 3) styleRow1.addView(b); else styleRow2.addView(b);
        }
        pop.addView(styleRow1);
        pop.addView(styleRow2);

        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crlp.bottomMargin = dp(10);
        colorRow.setLayoutParams(crlp);
        final View[] colorDots = new View[CROSSHAIR_COLORS.length];
        for (int i = 0; i < CROSSHAIR_COLORS.length; i++) {
            final int ci = i;
            FrameLayout wrap = new FrameLayout(this);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            wrap.setLayoutParams(wlp);
            View dot = new View(this);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(24), dp(24));
            dlp.gravity = Gravity.CENTER;
            dot.setLayoutParams(dlp);
            wrap.addView(dot);
            attachBounce(wrap);
            wrap.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                crosshairColorIdx = ci;
                if (crosshairMode == 0) crosshairMode = 1;
                pop.setAccentColor(CROSSHAIR_COLORS[ci]);
                applyCrosshairState();
                if (refreshUiRef[0] != null) refreshUiRef[0].run();
            });
            colorDots[i] = dot;
            colorRow.addView(wrap);
        }
        pop.addView(colorRow);

        String[] sizeLabels = {Lang.t(this, "Small", "Kecil"), Lang.t(this, "Medium", "Sedang"), Lang.t(this, "Large", "Besar")};
        final TextView[] sizeBtns = new TextView[3];
        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams szlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        szlp.bottomMargin = dp(10);
        sizeRow.setLayoutParams(szlp);
        for (int i = 0; i < 3; i++) {
            final int si = i;
            TextView b = new TextView(this);
            b.setText(sizeLabels[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(4), dp(7), dp(4), dp(7));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) blp.rightMargin = dp(6);
            b.setLayoutParams(blp);
            attachBounce(b);
            b.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                crosshairSizeIdx = si;
                if (crosshairMode == 0) crosshairMode = 1;
                applyCrosshairState();
                if (refreshUiRef[0] != null) refreshUiRef[0].run();
            });
            sizeBtns[i] = b;
            sizeRow.addView(b);
        }
        pop.addView(sizeRow);

        LinearLayout calRow = new LinearLayout(this);
        calRow.setOrientation(LinearLayout.HORIZONTAL);
        calRow.setGravity(Gravity.CENTER_VERTICAL);
        String[] calLabels = {"←", "↑", "↓", "→", "0,0"};
        int[][] calDelta = {{-1, 0}, {0, -1}, {0, 1}, {1, 0}, {0, 0}};
        for (int i = 0; i < calLabels.length; i++) {
            final int idx = i;
            TextView b = new TextView(this);
            b.setText(calLabels[i]);
            b.setTextColor(0xFFD8E4F0);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(2), dp(7), dp(2), dp(7));
            b.setBackground(roundedBox(0x16FFFFFF, 0x30FFFFFF, 7f));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < calLabels.length - 1) blp.rightMargin = dp(5);
            b.setLayoutParams(blp);
            attachBounce(b);
            b.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (idx == 4) {
                    crosshairOffX = 0;
                    crosshairOffY = 0;
                } else {
                    crosshairOffX = Math.max(-20, Math.min(20, crosshairOffX + calDelta[idx][0]));
                    crosshairOffY = Math.max(-20, Math.min(20, crosshairOffY + calDelta[idx][1]));
                }
                if (crosshairMode == 0) crosshairMode = 1;
                applyCrosshairState();
            });
            calRow.addView(b);
        }
        pop.addView(calRow);

        refreshUiRef[0] = () -> {
            int ac = CROSSHAIR_COLORS[crosshairColorIdx];
            for (int i = 0; i < styleBtns.length; i++) {
                boolean sel = (i == crosshairMode);
                styleBtns[i].setBackground(roundedBox(sel ? (0x28000000 | (ac & 0x00FFFFFF)) : 0x14FFFFFF, sel ? ac : 0x26FFFFFF, 8f));
                styleBtns[i].setTextColor(sel ? ac : 0xFFC8D4E3);
            }
            for (int i = 0; i < colorDots.length; i++) {
                boolean sel = (i == crosshairColorIdx);
                colorDots[i].setBackground(roundedBox(CROSSHAIR_COLORS[i], sel ? 0xFFFFFFFF : 0x44000000, 12f));
                colorDots[i].setScaleX(sel ? 1.16f : 0.92f);
                colorDots[i].setScaleY(sel ? 1.16f : 0.92f);
            }
            for (int i = 0; i < sizeBtns.length; i++) {
                boolean sel = (i == crosshairSizeIdx);
                sizeBtns[i].setBackground(roundedBox(sel ? 0x2800E5FF : 0x14FFFFFF, sel ? 0xFF00E5FF : 0x26FFFFFF, 8f));
                sizeBtns[i].setTextColor(sel ? 0xFF00E5FF : 0xFFC8D4E3);
            }
        };
        refreshUiRef[0].run();

        scrim.addView(pop);
        activeAudioPicker = pop;
        pop.setAlpha(0f);
        pop.setScaleX(0.92f);
        pop.setScaleY(0.92f);
        pop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150L).start();
    }

    private void releaseAudioEq() {
        android.media.audiofx.Equalizer eq = gameEqualizer;
        gameEqualizer = null;
        if (eq != null) {
            try { eq.setEnabled(false); } catch (Throwable ignored) {}
            try { eq.release(); } catch (Throwable ignored) {}
        }
        android.media.audiofx.LoudnessEnhancer le = gameLoudness;
        gameLoudness = null;
        if (le != null) {
            try { le.setEnabled(false); } catch (Throwable ignored) {}
            try { le.release(); } catch (Throwable ignored) {}
        }
    }

    private void applyAudioEqMode(int mode) {
        audioEqMode = Math.max(0, Math.min(AUDIO_EQ_NAMES.length - 1, mode));
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("audio_eq_mode", audioEqMode).apply();
        releaseAudioEq();
        if (audioEqMode == 0) {
            syncWheelStates();
            return;
        }
        boolean applied = false;
        try {
            gameEqualizer = new android.media.audiofx.Equalizer(0, 0);
            short bands = gameEqualizer.getNumberOfBands();
            short[] range = gameEqualizer.getBandLevelRange();
            if (bands <= 0 || range == null || range.length < 2) {
                throw new IllegalStateException("eq_unsupported");
            }
            short minLv = range[0];
            short maxLv = range[1];
            for (short b = 0; b < bands; b++) {
                int freqHz = gameEqualizer.getCenterFreq(b) / 1000;
                int target = 0;
                if (audioEqMode == 1) {
                    if (freqHz < 250) target = (int) (minLv * 0.28f);
                    else if (freqHz >= 1500 && freqHz <= 9000) target = (int) (maxLv * 0.72f);
                    else if (freqHz > 9000) target = (int) (maxLv * 0.45f);
                } else if (audioEqMode == 2) {
                    if (freqHz <= 250) target = (int) (maxLv * 0.75f);
                    else if (freqHz <= 600) target = (int) (maxLv * 0.35f);
                } else if (audioEqMode == 3) {
                    if (freqHz < 200) target = (int) (minLv * 0.20f);
                    else if (freqHz >= 800 && freqHz <= 4200) target = (int) (maxLv * 0.68f);
                }
                short clamped = (short) Math.max(minLv, Math.min(maxLv, target));
                gameEqualizer.setBandLevel(b, clamped);
            }
            gameEqualizer.setEnabled(true);
            applied = true;
        } catch (Throwable ignored) {
            releaseAudioEq();
        }
        if (audioEqMode == 1) {
            try {
                gameLoudness = new android.media.audiofx.LoudnessEnhancer(0);
                gameLoudness.setTargetGain(320);
                gameLoudness.setEnabled(true);
                applied = true;
            } catch (Throwable ignored) {
                try {
                    if (gameLoudness != null) {
                        gameLoudness.release();
                        gameLoudness = null;
                    }
                } catch (Throwable ignored2) {}
            }
        }
        if (!applied) {
            audioEqMode = 0;
            getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("audio_eq_mode", 0).apply();
            android.widget.Toast.makeText(this, Lang.t(this, "Global Audio Equalizer is not supported on this ROM", "Audio Equalizer global tidak didukung ROM ini"), android.widget.Toast.LENGTH_SHORT).show();
        }
        syncWheelStates();
    }

    private void openAudioEqPicker() {
        if (sidebarScrimView == null) return;
        dismissAudioPicker(false);
        final FrameLayout scrim = (FrameLayout) sidebarScrimView;
        setSidebarShellVisible(false);

        final ChamferedPopupContainer pop = new ChamferedPopupContainer(this);
        pop.setAccentColor(currentAccentColor);
        pop.setOrientation(LinearLayout.VERTICAL);
        pop.setPadding(dp(16), dp(14), dp(16), dp(14));
        pop.setClickable(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        pop.setLayoutParams(plp);

        TextView title = new TextView(this);
        title.setText("Audio EQ · Footstep");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        pop.addView(title);

        TextView sub = new TextView(this);
        sub.setText(Lang.t(this, "Enhance footsteps, gunshots, or team voice clarity", "Perjelas suara langkah kaki, tembakan, atau komunikasi tim"));
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        slp.bottomMargin = dp(10);
        sub.setLayoutParams(slp);
        pop.addView(sub);

        final String[][] items = {
            {Lang.t(this, "Normal (Off)", "Normal (Mati)"), Lang.t(this, "Original audio without boost", "Audio asli tanpa boost")},
            {"Footstep FPS", Lang.t(this, "Boost 2-8 kHz for footsteps & gunshots", "Naikkan 2-8 kHz untuk langkah & tembakan")},
            {"Bass Boost", Lang.t(this, "Fuller explosions & punchy effects", "Suara ledakan & efek lebih tebal")},
            {Lang.t(this, "Vocal & Team", "Vokal & Tim"), Lang.t(this, "Clearer mic & team voice chat", "Suara mic & obrolan tim lebih jernih")}
        };
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean sel = audioEqMode == idx;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackground(roundedBox(sel ? withAlpha(currentAccentColor, 46) : 0x16FFFFFF, sel ? currentAccentColor : 0x30FFFFFF, 9f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(7);
            row.setLayoutParams(rlp);

            TextView t1 = new TextView(this);
            t1.setText(items[i][0]);
            t1.setTextColor(sel ? currentAccentColor : 0xFFF1F5F9);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText(items[i][1]);
            t2.setTextColor(0xFF94A3B8);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            row.addView(t2);

            attachBounce(row);
            row.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                applyAudioEqMode(idx);
                dismissAudioPicker(true);
            });
            pop.addView(row);
        }

        scrim.addView(pop);
        activeAudioPicker = pop;
        pop.setAlpha(0f);
        pop.setScaleX(0.92f);
        pop.setScaleY(0.92f);
        pop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(MAC_SPRING).start();
    }

    private void applyVisualFilterMode(int mode) {
        visualFilterMode = Math.max(0, Math.min(VISUAL_FILTER_COLORS.length - 1, mode));
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("visual_filter_mode", visualFilterMode).apply();
        if (visualFilterMode == 0) {
            removeVisualFilterOverlay();
        } else if (!ensureVisualFilterOverlay()) {
            visualFilterMode = 0;
            getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("visual_filter_mode", 0).apply();
        }
        syncWheelStates();
    }

    private boolean ensureVisualFilterOverlay() {
        if (windowManager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return false;
        int col = VISUAL_FILTER_COLORS[Math.max(0, Math.min(VISUAL_FILTER_COLORS.length - 1, visualFilterMode))];
        if (visualFilterView == null) {
            View v = new View(this);
            v.setBackgroundColor(col);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            );
            applyCutoutEdge(lp);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lp.setFitInsetsTypes(0);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lp.alpha = 0.78f;
            }
            try {
                windowManager.addView(v, lp);
                visualFilterView = v;
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        } else {
            visualFilterView.setBackgroundColor(col);
            return true;
        }
    }

    private void removeVisualFilterOverlay() {
        if (visualFilterView != null) {
            try { windowManager.removeView(visualFilterView); } catch (Throwable ignored) {}
            visualFilterView = null;
        }
    }

    private void openVisualFilterPicker() {
        if (sidebarScrimView == null) return;
        dismissAudioPicker(false);
        final FrameLayout scrim = (FrameLayout) sidebarScrimView;
        setSidebarShellVisible(false);

        final ChamferedPopupContainer pop = new ChamferedPopupContainer(this);
        pop.setAccentColor(currentAccentColor);
        pop.setOrientation(LinearLayout.VERTICAL);
        pop.setPadding(dp(16), dp(14), dp(16), dp(14));
        pop.setClickable(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        pop.setLayoutParams(plp);

        TextView title = new TextView(this);
        title.setText(Lang.t(this, "Screen Filter", "Filter Layar"));
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        pop.addView(title);

        TextView sub = new TextView(this);
        sub.setText(Lang.t(this, "Reduce screen glare without color washout", "Kurangi silau layar tanpa kabut warna"));
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        slp.bottomMargin = dp(10);
        sub.setLayoutParams(slp);
        pop.addView(sub);

        final String[][] items = {
            {Lang.t(this, "Off", "Mati"), Lang.t(this, "Default screen without overlay", "Tampilan layar bawaan tanpa lapisan")},
            {Lang.t(this, "Subtle Warm", "Hangat Tipis"), Lang.t(this, "Softly reduce blue light for long sessions", "Redam cahaya biru secara halus saat main lama")},
            {Lang.t(this, "Light Dim", "Redup Ringan"), Lang.t(this, "Lower screen glare by 15% in dim rooms", "Turunkan silau layar 15% di ruang redup")},
            {Lang.t(this, "Night Dim", "Redup Malam"), Lang.t(this, "Extra dimming for dark rooms", "Peredup ekstra untuk main di ruangan gelap")}
        };
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean sel = visualFilterMode == idx;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            row.setBackground(roundedBox(sel ? withAlpha(currentAccentColor, 46) : 0x16FFFFFF, sel ? currentAccentColor : 0x30FFFFFF, 9f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);

            TextView t1 = new TextView(this);
            t1.setText(items[i][0]);
            t1.setTextColor(sel ? currentAccentColor : 0xFFF1F5F9);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText(items[i][1]);
            t2.setTextColor(0xFF94A3B8);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            row.addView(t2);

            attachBounce(row);
            row.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                applyVisualFilterMode(idx);
                dismissAudioPicker(true);
            });
            pop.addView(row);
        }

        scrim.addView(pop);
        activeAudioPicker = pop;
        pop.setAlpha(0f);
        pop.setScaleX(0.92f);
        pop.setScaleY(0.92f);
        pop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(MAC_SPRING).start();
    }

    private void togglePingOverlay() {
        if (pingActive) {
            stopPingOverlay();
        } else {
            startPingOverlay();
        }
    }

    private void startSidebarPing() {
        final int myGen = ++pingGen;
        pingActive = true;
        if (pingWorkerThread != null) {
            pingWorkerThread.interrupt();
        }
        pingWorkerThread = new Thread(() -> {
            while (pingActive && sidebarOpen && !serviceDestroyed && myGen == pingGen) {
                int ms = probeTcpLatencyMs("1.1.1.1", 443, 1200);
                if (ms < 0 && pingActive && sidebarOpen && myGen == pingGen) ms = probeTcpLatencyMs("8.8.8.8", 53, 1200);
                if (!pingActive || !sidebarOpen || serviceDestroyed || myGen != pingGen) break;
                lastPingMs = ms;
                final int showMs = ms;
                handler.post(() -> {
                    if (sidebarOpen && myGen == pingGen) updateSidebarPingUi(showMs);
                });
                try { Thread.sleep(2500L); } catch (InterruptedException e) { break; }
            }
        }, "termon-sb-ping");
        pingWorkerThread.setDaemon(true);
        pingWorkerThread.start();
    }

    private void updateSidebarPingUi(int ms) {
        if (sbPingPill == null) return;
        if (ms < 0) {
            sbPingPill.setText("--ms");
            sbPingPill.setTextColor(COL_TEXT_DIM);
        } else {
            sbPingPill.setText(ms + "ms");
            if (ms < 60) sbPingPill.setTextColor(0xFF22C55E);
            else if (ms < 120) sbPingPill.setTextColor(COL_WARN_AMBER);
            else sbPingPill.setTextColor(0xFFEF4444);
        }
    }

    private void startPingOverlay() {
        startSidebarPing();
    }

    private int probeTcpLatencyMs(String host, int port, int timeoutMs) {
        long t0 = SystemClock.elapsedRealtime();
        java.net.Socket s = null;
        try {
            s = new java.net.Socket();
            activePingSocket = s;
            s.connect(new java.net.InetSocketAddress(host, port), timeoutMs);
            return (int) Math.max(1L, SystemClock.elapsedRealtime() - t0);
        } catch (Throwable ignored) {
            return -1;
        } finally {
            if (activePingSocket == s) activePingSocket = null;
            if (s != null) {
                try { s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void updatePingOverlayUi(int ms) {
        if (tvPingOverlayText == null) return;
        if (ms < 0) {
            tvPingOverlayText.setText("PING --");
            tvPingOverlayText.setTextColor(0xFFEF4444);
        } else {
            tvPingOverlayText.setText(ms + " ms");
            if (ms < 60) tvPingOverlayText.setTextColor(0xFF22C55E);
            else if (ms < 120) tvPingOverlayText.setTextColor(0xFFF59E0B);
            else tvPingOverlayText.setTextColor(0xFFEF4444);
        }
        if (sidebarOpen) syncWheelStates();
    }

    private void stopPingOverlay() {
        pingGen++;
        pingActive = false;
        lastPingMs = -1;
        java.net.Socket s = activePingSocket;
        activePingSocket = null;
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
        if (pingWorkerThread != null) {
            pingWorkerThread.interrupt();
            pingWorkerThread = null;
        }
        if (pingOverlayView != null) {
            try { windowManager.removeView(pingOverlayView); } catch (Throwable ignored) {}
            pingOverlayView = null;
            tvPingOverlayText = null;
        }
        syncWheelStates();
    }

    @SuppressLint("ClickableViewAccessibility")
    private boolean ensurePingOverlay() {
        if (pingOverlayView != null) return true;
        if (!canDrawOverlayNow()) return false;
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(10), dp(5), dp(10), dp(5));
        pill.setBackground(roundedBox(0xD80D1219, 0x5594A3B8, 14f));

        TextView tv = new TextView(this);
        tv.setText("... ms");
        tv.setTextColor(0xFF94A3B8);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setFontFeatureSettings("tnum");
        pill.addView(tv);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = dp(18);
        lp.y = dp(38);
        applyCutoutEdge(lp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.setFitInsetsTypes(0);
        }

        final int[] startPos = new int[2];
        final float[] startTouch = new float[2];
        pill.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                startPos[0] = lp.x;
                startPos[1] = lp.y;
                startTouch[0] = ev.getRawX();
                startTouch[1] = ev.getRawY();
                return true;
            } else if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                int maxW = Math.max(dp(120), getResources().getDisplayMetrics().widthPixels - dp(80));
                int maxH = Math.max(dp(120), getResources().getDisplayMetrics().heightPixels - dp(40));
                lp.x = Math.max(0, Math.min(maxW, startPos[0] - Math.round(ev.getRawX() - startTouch[0])));
                lp.y = Math.max(0, Math.min(maxH, startPos[1] + Math.round(ev.getRawY() - startTouch[1])));
                if (pill.isAttachedToWindow()) {
                    try { windowManager.updateViewLayout(pill, lp); } catch (Throwable ignored) {}
                }
                return true;
            }
            return false;
        });

        try {
            windowManager.addView(pill, lp);
            pingOverlayView = pill;
            tvPingOverlayText = tv;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void toggleEdgeGuard() {
        applyEdgeGuardMode(edgeGuardMode > 0 ? 0 : 1);
    }

    private void applyEdgeGuardMode(int mode) {
        edgeGuardMode = Math.max(0, Math.min(EDGE_GUARD_DP.length - 1, mode));
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putInt("edge_guard_mode", edgeGuardMode).apply();
        removeEdgeGuardOverlays();
        if (edgeGuardMode > 0) {
            ensureEdgeGuardOverlays();
        }
        syncWheelStates();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void ensureEdgeGuardOverlays() {
        if (windowManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;
        int wPx = dp(EDGE_GUARD_DP[edgeGuardMode]);
        int hPx = Math.round(getResources().getDisplayMetrics().heightPixels * 0.62f);

        edgeGuardLeft = createEdgeStripView(wPx, hPx, Gravity.START | Gravity.BOTTOM);
        edgeGuardRight = createEdgeStripView(wPx, hPx, Gravity.END | Gravity.BOTTOM);
        if (edgeHandleView != null && handleParams != null && edgeHandleView.isAttachedToWindow()) {
            try {
                windowManager.removeView(edgeHandleView);
                windowManager.addView(edgeHandleView, handleParams);
            } catch (Throwable ignored) {}
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private View createEdgeStripView(int wPx, int hPx, int gravity) {
        View strip = new View(this);
        strip.setBackgroundColor(0x2238BDF8);
        strip.setOnTouchListener((v, ev) -> true);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            wPx,
            hPx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        );
        lp.gravity = gravity;
        applyCutoutEdge(lp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.setFitInsetsTypes(0);
        }
        try {
            windowManager.addView(strip, lp);
            strip.postDelayed(() -> {
                if (strip.isAttachedToWindow()) {
                    strip.animate().alpha(0.04f).setDuration(450L).start();
                }
            }, 1400L);
            return strip;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void removeEdgeGuardOverlays() {
        if (edgeGuardLeft != null) {
            try { windowManager.removeView(edgeGuardLeft); } catch (Throwable ignored) {}
            edgeGuardLeft = null;
        }
        if (edgeGuardRight != null) {
            try { windowManager.removeView(edgeGuardRight); } catch (Throwable ignored) {}
            edgeGuardRight = null;
        }
    }

    private void openEdgeGuardPicker() {
        if (sidebarScrimView == null) return;
        dismissAudioPicker(false);
        final FrameLayout scrim = (FrameLayout) sidebarScrimView;
        setSidebarShellVisible(false);

        final ChamferedPopupContainer pop = new ChamferedPopupContainer(this);
        pop.setAccentColor(currentAccentColor);
        pop.setOrientation(LinearLayout.VERTICAL);
        pop.setPadding(dp(16), dp(14), dp(16), dp(14));
        pop.setClickable(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        pop.setLayoutParams(plp);

        TextView title = new TextView(this);
        title.setText(Lang.t(this, "Edge Guard · Anti-Mistouch", "Edge Guard · Anti-Mistouch"));
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        pop.addView(title);

        TextView sub = new TextView(this);
        sub.setText(Lang.t(this, "Block accidental palm touches & back swipes at screen edges", "Blokir sentuhan telapak tangan & geser back tak sengaja di tepi layar"));
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        slp.bottomMargin = dp(10);
        sub.setLayoutParams(slp);
        pop.addView(sub);

        final String[][] items = {
            {Lang.t(this, "Off", "Mati"), Lang.t(this, "Normal screen edges without protection", "Tepi layar normal tanpa proteksi")},
            {Lang.t(this, "Thin (12dp)", "Tipis (12dp)"), Lang.t(this, "Light protection for thin bezels", "Perlindungan ringan untuk bezel tipis")},
            {Lang.t(this, "Medium (20dp)", "Sedang (20dp)"), Lang.t(this, "Balanced for landscape grip", "Seimbang untuk pegangan landscape")},
            {Lang.t(this, "Thick (28dp)", "Tebal (28dp)"), Lang.t(this, "Maximum palm-touch protection", "Proteksi maksimal dari telapak tangan")}
        };
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean sel = edgeGuardMode == idx;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackground(roundedBox(sel ? withAlpha(currentAccentColor, 46) : 0x16FFFFFF, sel ? currentAccentColor : 0x30FFFFFF, 9f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(7);
            row.setLayoutParams(rlp);

            TextView t1 = new TextView(this);
            t1.setText(items[i][0]);
            t1.setTextColor(sel ? currentAccentColor : 0xFFF1F5F9);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText(items[i][1]);
            t2.setTextColor(0xFF94A3B8);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            row.addView(t2);

            attachBounce(row);
            row.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                applyEdgeGuardMode(idx);
                dismissAudioPicker(true);
            });
            pop.addView(row);
        }

        scrim.addView(pop);
        activeAudioPicker = pop;
        pop.setAlpha(0f);
        pop.setScaleX(0.92f);
        pop.setScaleY(0.92f);
        pop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(MAC_SPRING).start();
    }

    private void toggleScreenRecord() {
        if (ScreenRecordService.isRecording) {
            ScreenRecordService.stopRecording(this);
            handler.postDelayed(this::syncWheelStates, 250L);
            return;
        }
        int savedMode = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getInt("rec_audio_mode", ScreenRecordService.AUDIO_INTERNAL);
        launchScreenRecordWithAudio(savedMode);
    }

    private void openAudioSourcePicker() {
        if (ScreenRecordService.isRecording) return;
        if (sidebarScrimView == null) {
            launchScreenRecordWithAudio(ScreenRecordService.AUDIO_INTERNAL);
            return;
        }
        if (activeAudioPicker != null) {
            dismissAudioPicker(true);
            return;
        }
        setSidebarShellVisible(false);

        final FrameLayout scrim = (FrameLayout) sidebarScrimView;
        final ChamferedPopupContainer audioPick = new ChamferedPopupContainer(this);
        audioPick.setAccentColor(0xFFEF4444);
        audioPick.setOrientation(LinearLayout.VERTICAL);
        audioPick.setPadding(dp(15), dp(13), dp(15), dp(14));
        audioPick.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(278), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        audioPick.setLayoutParams(lp);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(11);
        hdr.setLayoutParams(hlp);

        FrameLayout hBadge = new FrameLayout(this);
        hBadge.setBackground(roundedBox(0x28EF4444, 0x88EF4444, 7f));
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(dp(28), dp(28));
        hblp.rightMargin = dp(9);
        hBadge.setLayoutParams(hblp);
        ImageView hIc = new ImageView(this);
        hIc.setImageResource(R.drawable.ic_gs_rec);
        hIc.setColorFilter(0xFFEF4444);
        FrameLayout.LayoutParams hilp = new FrameLayout.LayoutParams(dp(15), dp(15));
        hilp.gravity = Gravity.CENTER;
        hIc.setLayoutParams(hilp);
        hBadge.addView(hIc);
        hdr.addView(hBadge);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ttl = new TextView(this);
        ttl.setText(Lang.t(this, "Screen Record", "Rekam Layar"));
        ttl.setTextColor(COL_TEXT_PRI);
        ttl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        ttl.setTypeface(null, Typeface.BOLD);
        titleCol.addView(ttl);
        TextView subTtl = new TextView(this);
        subTtl.setText(Lang.t(this, "Choose audio source", "Pilih sumber audio"));
        subTtl.setTextColor(COL_TEXT_SEC);
        subTtl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        titleCol.addView(subTtl);
        hdr.addView(titleCol);

        FrameLayout btnClose = new FrameLayout(this);
        btnClose.setBackground(roundedBox(0x18FFFFFF, 0x2FFFFFFF, 8f));
        btnClose.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        ImageView xIc = new ImageView(this);
        xIc.setImageResource(R.drawable.ic_close_small);
        xIc.setColorFilter(COL_TEXT_PRI);
        FrameLayout.LayoutParams xilp = new FrameLayout.LayoutParams(dp(14), dp(14));
        xilp.gravity = Gravity.CENTER;
        xIc.setLayoutParams(xilp);
        btnClose.addView(xIc);
        attachBounce(btnClose);
        btnClose.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            dismissAudioPicker(true);
        });
        hdr.addView(btnClose);
        audioPick.addView(hdr);

        View div = new View(this);
        div.setBackgroundColor(0x1EFFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.bottomMargin = dp(10);
        div.setLayoutParams(dlp);
        audioPick.addView(div);

        String[] labels = {Lang.t(this, "Internal Audio", "Audio Internal"), Lang.t(this, "Microphone", "Mikrofon"), Lang.t(this, "Muted", "Bisu")};
        String[] descs = {Lang.t(this, "Game and system audio", "Suara game dan sistem"), Lang.t(this, "Mic audio & Voice Changer", "Suara mic & Voice Changer"), Lang.t(this, "Record video without audio", "Rekam video tanpa suara")};
        int[] icons = {R.drawable.ic_gs_speaker, R.drawable.ic_gs_voice, R.drawable.ic_gs_dnd};
        int[] cols = {0xFF38BDF8, 0xFF2DD4BF, 0xFF94A3B8};
        int[] modes = {ScreenRecordService.AUDIO_INTERNAL, ScreenRecordService.AUDIO_MIC, ScreenRecordService.AUDIO_OFF};

        for (int idx = 0; idx < labels.length; idx++) {
            final int m = modes[idx];
            final int col = cols[idx];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(9), dp(11), dp(9));
            card.setBackground(roundedBox(COL_SURFACE, withAlpha(col, 85), 9f));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (idx < labels.length - 1) clp.bottomMargin = dp(7);
            card.setLayoutParams(clp);

            FrameLayout ib = new FrameLayout(this);
            ib.setBackground(roundedBox(withAlpha(col, 32), withAlpha(col, 110), 8f));
            LinearLayout.LayoutParams iblp = new LinearLayout.LayoutParams(dp(34), dp(34));
            iblp.rightMargin = dp(10);
            ib.setLayoutParams(iblp);
            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[idx]);
            iv.setColorFilter(col);
            FrameLayout.LayoutParams ivlp = new FrameLayout.LayoutParams(dp(17), dp(17));
            ivlp.gravity = Gravity.CENTER;
            iv.setLayoutParams(ivlp);
            ib.addView(iv);
            card.addView(ib);

            LinearLayout txtCol = new LinearLayout(this);
            txtCol.setOrientation(LinearLayout.VERTICAL);
            txtCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tvT = new TextView(this);
            tvT.setText(labels[idx]);
            tvT.setTextColor(COL_TEXT_PRI);
            tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tvT.setTypeface(null, Typeface.BOLD);
            txtCol.addView(tvT);
            TextView tvD = new TextView(this);
            tvD.setText(descs[idx]);
            tvD.setTextColor(COL_TEXT_SEC);
            tvD.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            txtCol.addView(tvD);
            card.addView(txtCol);

            TextView arr = new TextView(this);
            arr.setText("›");
            arr.setTextColor(col);
            arr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            arr.setTypeface(null, Typeface.BOLD);
            card.addView(arr);

            attachBounce(card);
            card.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                activeAudioPicker = null;
                scrim.removeView(audioPick);
                launchScreenRecordWithAudio(m);
            });
            audioPick.addView(card);
        }

        activeAudioPicker = audioPick;
        audioPick.setAlpha(0f);
        audioPick.setScaleX(0.92f);
        audioPick.setScaleY(0.92f);
        scrim.addView(audioPick);
        audioPick.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(MAC_SPRING).start();
    }

    private boolean isAutoBrightnessEnabled() {
        try {
            int mode = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            return mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean applyBrightnessNonRootOrPrompt(int val, boolean allowPrompt) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this)) {
            try {
                if (isAutoBrightnessEnabled()) {
                    Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    brightLocked = true;
                    getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putBoolean("bright_locked", true).apply();
                    syncModeAndBrightUi(false);
                }
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, val);
                return true;
            } catch (Throwable ignored) {}
        }
        if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
            if (!writeSettingsAutoGrantTried && bgHandler != null) {
                writeSettingsAutoGrantTried = true;
                final String pkg = getPackageName();
                postBg(() -> com.ilmi.termon.core.ShizukuBridge.runPriv("appops set " + pkg + " WRITE_SETTINGS allow 2>/dev/null; true"));
            }
            int scaled = maxDeviceBrightness > 255 ? Math.max(10, Math.min(255, Math.round(val * 255f / maxDeviceBrightness))) : val;
            pendingShzBright = scaled;
            if (bgHandler != null) {
                bgHandler.removeCallbacks(shzBrightTask);
                bgHandler.postDelayed(shzBrightTask, 45L);
            }
            return true;
        }
        if (allowPrompt) openWriteSettingsPermission();
        return false;
    }

    private void openWriteSettingsPermission() {
        closeGameSidebarPanel();
        try { HapticFeedback.tap(bladeRoot != null ? bladeRoot : edgeHandleView); } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void toggleDndMode() {
        boolean next = !dndBlocked;
        if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
            dndBlocked = next;
            getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putBoolean("dnd_blocked", next).apply();
            ProfileState.syncAllSurfaces(this);
            syncWheelStates();
            ProfileState.syncAllSurfaces(this);
            postBg(() -> {
                AntiFpsDropEngine.setHeadsUpBlocked(next);
                handler.post(this::syncWheelStates);
            });
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.isNotificationPolicyAccessGranted()) {
            try {
                nm.setInterruptionFilter(next
                    ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
                dndBlocked = next;
                getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putBoolean("dnd_blocked", next).apply();
                syncWheelStates();
                return;
            } catch (Throwable ignored) {}
        }
        closeGameSidebarPanel();
        try { HapticFeedback.tap(bladeRoot != null ? bladeRoot : edgeHandleView); } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void showScreenshotFeedback(final String savedPath) {
        try {
            if (savedPath != null && !savedPath.isEmpty()) {
                android.media.MediaScannerConnection.scanFile(
                    this, new String[]{savedPath}, new String[]{"image/png"}, null);
            }
        } catch (Throwable ignored) {}
        handler.post(() -> {
            if (savedPath == null || savedPath.isEmpty()) {
                android.widget.Toast.makeText(this, Lang.t(this, "Failed to take Screenshot", "Gagal mengambil Screenshot"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                if (am == null || am.getRingerMode() == android.media.AudioManager.RINGER_MODE_NORMAL) {
                    final android.media.MediaActionSound sound = new android.media.MediaActionSound();
                    sound.play(android.media.MediaActionSound.SHUTTER_CLICK);
                    handler.postDelayed(() -> {
                        try { sound.release(); } catch (Throwable ignored) {}
                    }, 600L);
                }
            } catch (Throwable ignored) {}
            try {
                android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vib != null && vib.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vib.vibrate(android.os.VibrationEffect.createOneShot(25L, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                    } else {
                        vib.vibrate(25L);
                    }
                }
            } catch (Throwable ignored) {}
            try {
                if (canDrawOverlayNow() && !serviceDestroyed) {
                    removeScreenshotFlashOverlay();
                    final View flash = new View(this);
                    flash.setBackgroundColor(0xD8FFFFFF);
                    int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                    applyCutoutEdge(lp);
                    screenshotFlashView = flash;
                    try {
                        windowManager.addView(flash, lp);
                    } catch (Throwable addErr) {
                        if (screenshotFlashView == flash) screenshotFlashView = null;
                        throw addErr;
                    }
                    flash.animate().alpha(0f).setDuration(200L).withEndAction(() -> {
                        if (screenshotFlashView == flash) screenshotFlashView = null;
                        try { if (windowManager != null && flash.isAttachedToWindow()) windowManager.removeView(flash); } catch (Throwable ignored) {}
                    }).start();
                }
            } catch (Throwable ignored) {}
            android.widget.Toast.makeText(this, Lang.t(this, "Screenshot saved to Gallery", "Screenshot tersimpan di Galeri"), android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    private void triggerScreenshot() {
        if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
            closeGameSidebarPanel();
            handler.postDelayed(() -> postBg(() -> {
                String saved = AntiFpsDropEngine.takeScreenshotRoot();
                showScreenshotFeedback(saved);
            }), 260L);
            return;
        }
        if (TermonAccessibilityService.isReady()) {
            closeGameSidebarPanel();
            handler.postDelayed(() -> {
                boolean ok = TermonAccessibilityService.takeScreenshot();
                if (!ok) {
                    android.widget.Toast.makeText(this, Lang.t(this, "Failed to take Screenshot", "Gagal mengambil Screenshot"), android.widget.Toast.LENGTH_SHORT).show();
                }
            }, 260L);
            return;
        }
        closeGameSidebarPanel();
            try { HapticFeedback.tap(bladeRoot != null ? bladeRoot : edgeHandleView); } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void buildWheelActions() {
        wheelActions.clear();
        wheelActions.add(new WheelAction("ram", Lang.t(this, "Clean RAM", "Bersihkan RAM"), R.drawable.ic_gs_ram, 0, Lang.t(this, "Ready", "Siap"), () -> {
            setActionSubtitle("ram", Lang.t(this, "Working...", "Proses..."));
            postBg(() -> {
                String res = AntiFpsDropEngine.runQuickMemoryAndTrim(this);
                int ramPct = AntiFpsDropEngine.readRamUsedPercent(this);
                String ramSub = Lang.t(this, "Already optimal", "Sudah optimal");
                if (res != null) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\+(\\d+)\\s*MB").matcher(res);
                    if (m.find()) {
                        ramSub = "+" + m.group(1) + " MB";
                    }
                }
                final String finalSub = ramSub;
                handler.post(() -> {
                    setActionSubtitle("ram", finalSub);
                    if (telemetryView != null) telemetryView.setRamImmediate(ramPct);
                });
            });
        }));
        wheelActions.add(new WheelAction("dnd", Lang.t(this, "Block Notifs", "Blokir Notif"), R.drawable.ic_gs_dnd, 0, Lang.t(this, "Off", "Mati"), this::toggleDndMode));
        wheelActions.add(new WheelAction("shot", "Screenshot", R.drawable.ic_gs_shot, 0, "", this::triggerScreenshot));
        WheelAction recAct = new WheelAction("rec", Lang.t(this, "Screen Record", "Rekam Layar"), R.drawable.ic_gs_rec, 0xFFEF4444, Lang.t(this, "Ready", "Siap"), this::toggleScreenRecord);
        recAct.onLongClick = this::openAudioSourcePicker;
        wheelActions.add(recAct);
        wheelActions.add(new WheelAction("crosshair", "Crosshair", R.drawable.ic_gs_crosshair, 0, Lang.t(this, "Off", "Mati"), this::openCrosshairPicker));
        wheelActions.add(new WheelAction("afk", Lang.t(this, "AFK Mode", "Mode AFK"), R.drawable.ic_gs_afk, 0, Lang.t(this, "Screen Lock", "Kunci Layar"), () -> {
            closeGameSidebarPanel();
            handler.postDelayed(this::openAfkOverlay, 170L);
        }));
        wheelActions.add(new WheelAction("fps", Lang.t(this, "FPS Stability", "Stabilitas FPS"), R.drawable.ic_gs_fps, 0, Lang.t(this, "Off", "Mati"), () -> {
            boolean canPriv = isRooted || com.ilmi.termon.core.ShizukuBridge.isReady();
            if (!canPriv) {
                android.widget.Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for FPS Stability", "Aktifkan Shizuku atau Root untuk Stabilitas FPS"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            boolean next = !ProfileState.isAllCoresEnabled(this);
            fpsStabilityOn = next;
            ProfileState.setAllCoresEnabled(this, next);
            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", next).apply();
            syncWheelStates();
            ProfileState.syncAllSurfaces(this);
            postBg(() -> {
                boolean ok = AntiFpsDropEngine.applyGameStability(this, next);
                String fgPkg = (activeFloatingPkg != null && !activeFloatingPkg.isEmpty())
                    ? activeFloatingPkg
                    : com.ilmi.termon.core.GameDetector.getForegroundPackage(this);
                if (fgPkg != null && com.ilmi.termon.core.GameDetector.isGamePackage(this, fgPkg)) {
                    AntiFpsDropEngine.applyForegroundGamePriority(fgPkg, next);
                }
                if (!ok) {
                    fpsStabilityOn = !next;
                    ProfileState.setAllCoresEnabled(this, !next);
                    getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", !next).apply();
                    ProfileState.syncAllSurfaces(this);
                }
                handler.post(this::syncWheelStates);
            });
        }));
        wheelActions.add(new WheelAction("bypass", "Bypass Charging", R.drawable.ic_gs_bypass, 0, Lang.t(this, "Off", "Mati"), () -> {
            if (!isRooted) {
                android.widget.Toast.makeText(this, Lang.t(this, "Bypass Charging requires Root access", "Bypass Charging memerlukan akses Root"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (!bypassToggleInFlight.compareAndSet(false, true)) return;
            postBg(() -> {
                try {
                    boolean next = !ProfileState.isBypassEnabled(this);
                    if (next) {
                        boolean ok = false;
                        try {
                            ok = ChargingManager.isBypassSupported(true) && ChargingManager.bypass(true);
                        } catch (Throwable ignored) {
                            ok = false;
                        }
                        if (!ok) {
                            ProfileState.setBypassEnabled(this, false);
                            ProfileState.syncAllSurfaces(this);
                            handler.post(() -> {
                                android.widget.Toast.makeText(this, Lang.t(this, "This device does not support Bypass Charging", "Perangkat ini tidak mendukung Bypass Charging"), android.widget.Toast.LENGTH_SHORT).show();
                                syncWheelStates();
                            });
                            return;
                        }
                        ProfileState.setBypassEnabled(this, true);
                        ProfileState.syncAllSurfaces(this);
                        handler.post(this::syncWheelStates);
                    } else {
                        try {
                            ChargingManager.bypass(false);
                        } catch (Throwable ignored) {}
                        ProfileState.setBypassEnabled(this, false);
                        ProfileState.syncAllSurfaces(this);
                        handler.post(this::syncWheelStates);
                    }
                } finally {
                    bypassToggleInFlight.set(false);
                }
            });
        }));
        wheelActions.add(new WheelAction("hz", "Refresh Rate", R.drawable.ic_gs_hz, 0, "60 Hz", () -> {
            boolean canPriv = isRooted || com.ilmi.termon.core.ShizukuBridge.isReady();
            if (!canPriv) {
                android.widget.Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for Refresh Rate", "Aktifkan Shizuku atau Root untuk Refresh Rate"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            int maxPanel = com.ilmi.termon.core.ShizukuBridge.getPanelMaxRefreshHz(this);
            SharedPreferences hsp = getSharedPreferences("termon_hz_prefs", MODE_PRIVATE);
            if (maxPanel <= 65) {
                hsp.edit().putInt("refresh_hz", 60).apply();
                android.widget.Toast.makeText(this, Lang.t(this, "This device display maxes out at 60 Hz", "Layar perangkat ini maksimal 60 Hz"), android.widget.Toast.LENGTH_SHORT).show();
                syncWheelStates();
                return;
            }
            String activePkg = AntiFpsDropEngine.getActiveFasGamePkg();
            int perGameCur = (activePkg != null && !activePkg.isEmpty())
                ? com.ilmi.termon.core.ShizukuBridge.getSavedGameTargetHz(this, activePkg)
                : 0;
            int curHz = perGameCur > 0 ? perGameCur : hsp.getInt("refresh_hz", 60);
            int nextHz;
            if (curHz < 85 && maxPanel >= 85) {
                nextHz = 90;
            } else if (curHz < 115 && maxPanel >= 115) {
                nextHz = 120;
            } else if (curHz < maxPanel - 5 && maxPanel > 125) {
                nextHz = maxPanel;
            } else if (curHz < 65 && maxPanel > 65) {
                nextHz = maxPanel;
            } else {
                nextHz = 60;
            }
            hsp.edit().putInt("refresh_hz", nextHz).apply();
            if (activePkg != null && !activePkg.isEmpty()) {
                com.ilmi.termon.core.ShizukuBridge.setSavedGameTargetHz(this, activePkg, nextHz);
            }
            syncWheelStates();
            ProfileState.syncAllSurfaces(this);
            postBg(() -> {
                AntiFpsDropEngine.setRefreshRateRoot(nextHz);
                handler.post(this::syncWheelStates);
            });
        }));
        wheelActions.add(new WheelAction("eq", "Audio EQ", R.drawable.ic_gs_speaker, 0, "Normal", this::openAudioEqPicker));
        wheelActions.add(new WheelAction("vfilter", Lang.t(this, "Screen Filter", "Filter Layar"), R.drawable.ic_gs_sun, 0, Lang.t(this, "Off", "Mati"), this::openVisualFilterPicker));
        WheelAction edgeAct = new WheelAction("edgeguard", "Edge Guard", R.drawable.ic_gs_lock, 0, Lang.t(this, "Off", "Mati"), this::toggleEdgeGuard);
        edgeAct.onLongClick = this::openEdgeGuardPicker;
        wheelActions.add(edgeAct);
        wheelActions.add(new WheelAction("hud", Lang.t(this, "FPS HUD", "HUD FPS"), R.drawable.ic_hud_fps, 0, Lang.t(this, "Off", "Mati"), () -> {
            boolean canFps = isRooted || com.ilmi.termon.core.ShizukuBridge.isReady();
            if (!wantHud && !canFps) {
                android.widget.Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for real display FPS reader", "Aktifkan Shizuku atau Root untuk pembaca FPS layar asli"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            wantHud = !wantHud;
            hudRunning = wantHud;
            ProfileState.setMonitorOverlayEnabled(this, wantHud);
            if (wantHud) ensureHudShown();
            else removeHud();
            updateFpsTrackingState();
            ProfileState.syncAllSurfaces(this);
            syncWheelStates();
        }));
        wheelActions.add(new WheelAction("res", Lang.t(this, "Resolution", "Resolusi"), R.drawable.ic_game_res, 0, Lang.t(this, "Default", "Bawaan"), () -> {
            boolean canPriv = isRooted || com.ilmi.termon.core.ShizukuBridge.isReady();
            if (!canPriv) {
                android.widget.Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for Resolution", "Aktifkan Shizuku atau Root untuk Resolusi"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (!resDownscaled && !com.ilmi.termon.core.ShizukuBridge.isResolutionSafeToDownscale(this)) {
                android.widget.Toast.makeText(this, Lang.t(this, "Resolution is already at minimum safe limit", "Resolusi sudah mentok, tidak bisa diturunkan lagi"), android.widget.Toast.LENGTH_SHORT).show();
                syncWheelStates();
                return;
            }
            if (!resToggleInFlight.compareAndSet(false, true)) return;
            boolean next = !resDownscaled;
            postBg(() -> {
                try {
                    String msg = com.ilmi.termon.core.ShizukuBridge.applySafeResolutionDownscale(this, next);
                    resDownscaled = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("res_downscaled", false);
                    handler.post(() -> {
                        if (msg != null && (msg.startsWith("Gagal") || msg.startsWith("Butuh") || msg.startsWith("Failed") || msg.startsWith("Requires"))) {
                            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
                        }
                        syncWheelStates();
                    });
                } finally {
                    resToggleInFlight.set(false);
                }
            });
        }));


        for (WheelAction a : wheelActions) {
            Drawable d = ContextCompat.getDrawable(this, a.iconRes);
            if (d != null) a.cachedDrawable = d.mutate();
        }
    }

    private void setActionSubtitle(String id, String text) {
        for (WheelAction a : wheelActions) {
            if (a.id.equals(id)) {
                a.subtitle = text;
                break;
            }
        }
        if (rotaryWheel != null) rotaryWheel.invalidate();
    }

    private void syncWheelStates() {
        boolean needRoot = !isRooted;
        boolean bypass = ProfileState.isBypassEnabled(this);
        String activeGameForHz = AntiFpsDropEngine.getActiveFasGamePkg();
        int gameTargetHz = (activeGameForHz != null && !activeGameForHz.isEmpty())
            ? com.ilmi.termon.core.ShizukuBridge.getSavedGameTargetHz(this, activeGameForHz)
            : 0;
        int hz = gameTargetHz > 0
            ? gameTargetHz
            : getSharedPreferences("termon_hz_prefs", MODE_PRIVATE).getInt("refresh_hz", 60);


        boolean shzReady = com.ilmi.termon.core.ShizukuBridge.isReady();
        boolean partialPriv = !isRooted && shzReady;
        SharedPreferences sbSp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        fpsStabilityOn = ProfileState.isAllCoresEnabled(this) || getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).getBoolean("fps_stability_lock", false);
        dndBlocked = sbSp.getBoolean("dnd_blocked", false);
        resDownscaled = sbSp.getBoolean("res_downscaled", false);
        bgFrozen = sbSp.getBoolean("bg_frozen", false);
        wantHud = ProfileState.isMonitorOverlayEnabled(this);

        for (WheelAction a : wheelActions) {
            if ("ram".equals(a.id)) {
                a.needRoot = false;
                a.partialMode = !isRooted;
                a.subtitle = isRooted ? Lang.t(this, "Ready", "Siap") : (shzReady ? "Shizuku" : "Cache");
            } else if ("dnd".equals(a.id)) {
                android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                boolean hasDndPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                    || (nm != null && nm.isNotificationPolicyAccessGranted());
                boolean canDnd = isRooted || shzReady || hasDndPerm;
                a.needRoot = !canDnd;
                a.active = canDnd && dndBlocked;
                a.partialMode = false;
                a.subtitle = !canDnd ? Lang.t(this, "Permission", "Izin") : (dndBlocked ? Lang.t(this, "On", "Aktif") : Lang.t(this, "Off", "Mati"));
            } else if ("shot".equals(a.id)) {
                a.active = false;
                a.needRoot = false;
                a.partialMode = !isRooted;
                a.subtitle = (isRooted || shzReady || TermonAccessibilityService.isReady()) ? Lang.t(this, "Ready", "Siap") : Lang.t(this, "Permission", "Izin");
            } else if ("rec".equals(a.id)) {
                boolean recOn = ScreenRecordService.isRecording;
                a.active = recOn;
                a.needRoot = false;
                a.partialMode = false;
                a.subtitle = recOn ? ScreenRecordService.getElapsedFormatted() : Lang.t(this, "Ready", "Siap");
            } else if ("crosshair".equals(a.id)) {
                a.active = crosshairMode > 0;
                int chIdx = Math.max(0, Math.min(CROSSHAIR_STYLE_NAMES.length - 1, crosshairMode));
                a.subtitle = chIdx == 0 ? Lang.t(this, "Off", "Mati") : CROSSHAIR_STYLE_NAMES[chIdx];
            } else if ("afk".equals(a.id)) {
                a.active = false;
                a.needRoot = false;
                a.partialMode = false;
                a.subtitle = Lang.t(this, "Screen Lock", "Kunci Layar");
            } else if ("fps".equals(a.id)) {
                boolean needPriv = needRoot && !shzReady;
                a.needRoot = needPriv;
                a.active = !needPriv && fpsStabilityOn;
                a.partialMode = partialPriv;
                a.subtitle = needPriv ? Lang.t(this, "Needs Shizuku", "Perlu Shizuku") : (fpsStabilityOn ? Lang.t(this, "On", "Aktif") : Lang.t(this, "Off", "Mati"));
            } else if ("bypass".equals(a.id)) {
                a.needRoot = needRoot;
                a.partialMode = false;
                a.active = !needRoot && bypass;
                a.subtitle = needRoot ? Lang.t(this, "Needs Root", "Perlu Root") : (bypass ? Lang.t(this, "On", "Aktif") : Lang.t(this, "Off", "Mati"));
            } else if ("hz".equals(a.id)) {
                boolean needPriv = needRoot && !shzReady;
                int maxPanel = com.ilmi.termon.core.ShizukuBridge.getPanelMaxRefreshHz(this);
                a.needRoot = needPriv;
                a.partialMode = partialPriv;
                a.active = !needPriv && maxPanel > 65 && hz > 60;
                a.subtitle = needPriv ? Lang.t(this, "Needs Shizuku", "Perlu Shizuku") : (maxPanel <= 65 ? Lang.t(this, "60 Hz · Max", "60 Hz · Maks") : (hz + " Hz"));
            } else if ("eq".equals(a.id)) {
                a.needRoot = false;
                a.partialMode = false;
                a.active = audioEqMode > 0;
                int eqIdx = Math.max(0, Math.min(AUDIO_EQ_NAMES.length - 1, audioEqMode));
                a.subtitle = eqIdx == 3 ? Lang.t(this, "Vocal", "Vokal") : AUDIO_EQ_NAMES[eqIdx];
            } else if ("vfilter".equals(a.id)) {
                a.needRoot = false;
                a.partialMode = false;
                a.active = visualFilterMode > 0;
                int vfIdx = Math.max(0, Math.min(VISUAL_FILTER_NAMES.length - 1, visualFilterMode));
                a.subtitle = vfIdx == 0 ? Lang.t(this, "Off", "Mati") : (vfIdx == 1 ? Lang.t(this, "Warm", "Hangat") : (vfIdx == 2 ? Lang.t(this, "Dim", "Redup") : Lang.t(this, "Dark", "Gelap")));
            } else if ("edgeguard".equals(a.id)) {
                a.needRoot = false;
                a.partialMode = false;
                a.active = edgeGuardMode > 0;
                a.subtitle = edgeGuardMode > 0 ? Lang.t(this, "On", "Aktif") : Lang.t(this, "Off", "Mati");
            } else if ("hud".equals(a.id)) {
                boolean needPriv = !isRooted && !shzReady;
                boolean hudLive = hudRunning;
                a.needRoot = needPriv;
                a.partialMode = partialPriv;
                a.active = !needPriv && hudLive;
                a.subtitle = needPriv ? Lang.t(this, "Needs Permission", "Perlu Izin") : (hudLive ? Lang.t(this, "On", "Aktif") : Lang.t(this, "Off", "Mati"));
            } else if ("res".equals(a.id)) {
                boolean needPriv = needRoot && !shzReady;
                boolean safeRes = com.ilmi.termon.core.ShizukuBridge.isResolutionSafeToDownscale(this);
                a.needRoot = needPriv;
                a.partialMode = partialPriv;
                a.active = !needPriv && resDownscaled;
                a.subtitle = needPriv ? Lang.t(this, "Needs Shizuku", "Perlu Shizuku") : (!safeRes ? Lang.t(this, "720p Max", "720p Mentok") : (resDownscaled ? Lang.t(this, "Down · Safe", "Turun · Aman") : Lang.t(this, "Default", "Bawaan")));

            }
        }
        if (rotaryWheel != null) rotaryWheel.invalidate();
    }

    private List<String> loadPinnedApps() {
        SharedPreferences sp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
        PackageManager pm = getPackageManager();
        String saved = sp.getString(KEY_PINNED_APPS, null);
        List<String> list = new ArrayList<>();
        if (saved != null) {
            for (String p : saved.split(",")) {
                String t = p.trim();
                if (!t.isEmpty() && pm.getLaunchIntentForPackage(t) != null && !list.contains(t)) {
                    list.add(t);
                }
            }
            return list;
        }
        String[] defaults = {
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
            "com.discord", "com.instagram.android", "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill", "com.android.chrome", "com.google.android.youtube"
        };
        for (String p : defaults) {
            if (list.size() >= 6) break;
            if (pm.getLaunchIntentForPackage(p) != null) list.add(p);
        }
        if (!list.isEmpty()) savePinnedApps(list);
        return list;
    }

    private void savePinnedApps(List<String> pkgs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pkgs.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(pkgs.get(i));
        }
        getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putString(KEY_PINNED_APPS, sb.toString()).apply();
    }

    private void setSidebarShellVisible(boolean show) {
        if (bladeRoot != null) {
            bladeRoot.animate().cancel();
            if (show) {
                bladeRoot.setVisibility(View.VISIBLE);
                bladeRoot.animate()
                    .translationX(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(230L)
                    .setInterpolator(MAC_SPRING)
                    .start();
            } else {
                bladeRoot.animate()
                    .translationX(dockRight ? dp(34) : -dp(34))
                    .scaleX(0.94f)
                    .scaleY(0.95f)
                    .alpha(0f)
                    .setDuration(170L)
                    .setInterpolator(MAC_CLOSE_EASE)
                    .withEndAction(() -> {
                        if (bladeRoot != null && (appTrayOpen || activeAudioPicker != null)) {
                            bladeRoot.setVisibility(View.INVISIBLE);
                        }
                    })
                    .start();
            }
        }
        if (floatingAppRail != null) {
            floatingAppRail.animate().cancel();
            if (show) {
                floatingAppRail.setVisibility(View.VISIBLE);
                floatingAppRail.animate()
                    .translationX(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(240L)
                    .setInterpolator(MAC_SPRING)
                    .start();
            } else {
                floatingAppRail.animate()
                    .translationX(dockRight ? dp(30) : -dp(30))
                    .scaleX(0.94f)
                    .scaleY(0.95f)
                    .alpha(0f)
                    .setDuration(160L)
                    .setInterpolator(MAC_CLOSE_EASE)
                    .withEndAction(() -> {
                        if (floatingAppRail != null && (appTrayOpen || activeAudioPicker != null)) {
                            floatingAppRail.setVisibility(View.INVISIBLE);
                        }
                    })
                    .start();
            }
        }
    }

    private void dismissAudioPicker(boolean restoreSidebar) {
        if (activeAudioPicker == null) return;
        final View ap = activeAudioPicker;
        activeAudioPicker = null;
        ap.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(180L)
            .setInterpolator(MAC_CLOSE_EASE)
            .withEndAction(() -> {
                if (ap.getParent() instanceof ViewGroup) {
                    ((ViewGroup) ap.getParent()).removeView(ap);
                }
            })
            .start();
        if (restoreSidebar) setSidebarShellVisible(true);
    }

    private void hideSubPopups() {
        brightnessOpen = false;
        boolean restored = false;
        if (activeAudioPicker != null) {
            dismissAudioPicker(true);
            restored = true;
        }
        if (appTrayOpen && appTrayPopup != null) {
            appTrayOpen = false;
            appPickerMode = false;
            final View pop = appTrayPopup;
            pop.animate()
                .alpha(0f)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(210L)
                .setInterpolator(MAC_CLOSE_EASE)
                .withEndAction(() -> {
                    if (!appTrayOpen) pop.setVisibility(View.GONE);
                })
                .start();
            if (!restored) setSidebarShellVisible(true);
        }
    }

    private void toggleBrightnessPopup() {
        if (brightnessPopup == null) return;
        boolean next = !brightnessOpen;
        hideSubPopups();
        brightnessOpen = next;
        if (brightnessOpen) {
            syncBrightnessFromSystem(false);
            brightnessPopup.setVisibility(View.VISIBLE);
            brightnessPopup.setAlpha(0f);
            brightnessPopup.setScaleX(0.96f);
            brightnessPopup.setScaleY(0.96f);
            brightnessPopup.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(MAC_SPRING).start();
        }
        syncWheelStates();
    }

    private void toggleAppTrayPopup() {
        if (appTrayPopup == null) return;
        boolean next = !appTrayOpen;
        hideSubPopups();
        appTrayOpen = next;
        appPickerMode = false;
        if (appTrayOpen) {
            setSidebarShellVisible(false);
            renderAppTray();
            appTrayPopup.setVisibility(View.VISIBLE);
            appTrayPopup.setAlpha(0f);
            appTrayPopup.setScaleX(0.96f);
            appTrayPopup.setScaleY(0.96f);
            appTrayPopup.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(MAC_SPRING).start();
        }
        syncWheelStates();
    }

    private void attachScrollDepthMotion(final ScrollView sv, final LinearLayout container) {
        if (sv == null || container == null) return;
        final Runnable updateFx = () -> {
            int vh = sv.getHeight();
            if (vh <= 0) return;
            int sy = sv.getScrollY();
            float edgeZone = Math.min(vh * 0.24f, dp(42));
            int count = container.getChildCount();
            for (int i = 0; i < count; i++) {
                View ch = container.getChildAt(i);
                float cy = (ch.getTop() + ch.getBottom()) * 0.5f - sy;
                float distEdge = Math.min(cy, vh - cy);
                float f = Math.max(0f, Math.min(1f, distEdge / Math.max(1f, edgeZone)));
                float smooth = f * f * (3f - 2f * f);
                float sc = 0.85f + 0.15f * smooth;
                float al = 0.38f + 0.62f * smooth;
                ch.setScaleX(sc);
                ch.setScaleY(sc);
                ch.setAlpha(al);
            }
        };
        sv.getViewTreeObserver().addOnScrollChangedListener(updateFx::run);
        sv.post(updateFx);
    }

    private void renderFloatingAppRail() {
        if (floatingAppRail == null) return;
        View rvObj = floatingAppRail.findViewWithTag("rail_rv");
        if (!(rvObj instanceof androidx.recyclerview.widget.RecyclerView)) return;
        final androidx.recyclerview.widget.RecyclerView rv = (androidx.recyclerview.widget.RecyclerView) rvObj;
        final List<String> pinned = loadPinnedApps();
        final PackageManager pm = getPackageManager();

        int maxScrollH = (floatingAppRail.getTag() instanceof Integer) ? (Integer) floatingAppRail.getTag() : dp(220);
        int itemH = dp(42);
        int contentH = Math.max(itemH, pinned.size() * itemH);
        ViewGroup.LayoutParams rlp = rv.getLayoutParams();
        int targetH = Math.min(contentH, maxScrollH);
        if (rlp.height != targetH) {
            rlp.height = targetH;
            rv.setLayoutParams(rlp);
        }

        if (pinned.isEmpty()) {
            rv.setAdapter(null);
            return;
        }
        int visibleSlots = Math.max(1, targetH / itemH);
        final boolean infiniteLoop = pinned.size() > visibleSlots;
        rv.setAdapter(new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override
            public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                FrameLayout slot = new FrameLayout(FloatingMonitorService.this);
                slot.setBackground(roundedBox(COL_SURFACE, 0x24FFFFFF, 8f));
                androidx.recyclerview.widget.RecyclerView.LayoutParams slp = new androidx.recyclerview.widget.RecyclerView.LayoutParams(dp(36), dp(36));
                slp.bottomMargin = dp(6);
                slp.leftMargin = dp(1);
                slot.setLayoutParams(slp);
                ImageView iv = new ImageView(FloatingMonitorService.this);
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(24), dp(24));
                ilp.gravity = Gravity.CENTER;
                iv.setLayoutParams(ilp);
                iv.setTag("ic");
                slot.addView(iv);
                attachBounce(slot);
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(slot) {};
            }

            @Override
            public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder holder, int position) {
                final String pkg = pinned.get(position % pinned.size());
                String label = pkg;
                try {
                    CharSequence l = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
                    if (l != null) label = l.toString();
                } catch (Throwable ignored) {}
                final String finalLabel = label;
                View icObj = (holder.itemView instanceof ViewGroup && ((ViewGroup) holder.itemView).getChildCount() > 0)
                    ? ((ViewGroup) holder.itemView).getChildAt(0) : null;
                if (icObj instanceof ImageView) {
                    ImageView iv = (ImageView) icObj;
                    iv.setImageDrawable(null);
                    loadIconAsync(pkg, iv, 28);
                }
                holder.itemView.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(FloatingMonitorService.this, true);
                    closeGameSidebarPanel();
                    final Rect b = AntiFpsDropEngine.computeFreeformBounds(FloatingMonitorService.this);
                    handler.postDelayed(() -> VirtualPopupWindow.open(
                        FloatingMonitorService.this, windowManager, pkg, finalLabel, b, overlayType()
                    ), 140L);
                });
                holder.itemView.setOnLongClickListener(v -> {
                    HapticFeedback.tap(v);
                    List<String> cur = loadPinnedApps();
                    cur.remove(pkg);
                    savePinnedApps(cur);
                    renderFloatingAppRail();
                    if (appTrayOpen) renderAppTray();
                    return true;
                });
            }

            @Override
            public int getItemCount() {
                return infiniteLoop ? Integer.MAX_VALUE : pinned.size();
            }
        });
        if (infiniteLoop) {
            int mid = (Integer.MAX_VALUE / 2);
            int startPos = mid - (mid % pinned.size());
            rv.scrollToPosition(startPos);
        }
    }

    private void renderAppTray() {
        if (appTrayPopup == null) return;
        View gridHost = appTrayPopup.findViewWithTag("app_grid_host");
        if (!(gridHost instanceof LinearLayout)) return;
        LinearLayout host = (LinearLayout) gridHost;
        host.removeAllViews();

        PackageManager pm = getPackageManager();
        List<String> pinned = loadPinnedApps();

        if (appTrayTitle != null) {
            appTrayTitle.setText(appPickerMode ? Lang.t(this, "Select Apps", "Pilih Aplikasi") : (Lang.t(this, "Floating Apps (", "Aplikasi Ngambang (") + pinned.size() + ")"));
        }
        if (appTrayAddBtn != null) {
            appTrayAddBtn.setText(appPickerMode ? Lang.t(this, "Done", "Selesai") : Lang.t(this, "+ Add", "+ Tambah"));
        }
        if (appSearchBar != null) {
            appSearchBar.setVisibility(appPickerMode ? View.VISIBLE : View.GONE);
        }
        if (appSearchInput != null) {
            appSearchInput.setVisibility(appPickerMode ? View.VISIBLE : View.GONE);
            if (!appPickerMode && !appSearchQuery.isEmpty()) {
                appSearchQuery = "";
                appSearchInput.setText("");
            }
        }

        if (!appPickerMode) {
            if (pinned.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText(Lang.t(this, "No floating apps pinned yet.\nTap + Add to pick WhatsApp, Discord, or other apps.", "Belum ada aplikasi terpasang.\nKetuk + Tambah untuk memilih WhatsApp, Discord, atau aplikasi lain."));
                empty.setTextColor(COL_TEXT_SEC);
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(8), dp(22), dp(8), dp(22));
                host.addView(empty);
                return;
            }
            int cols = 3;
            LinearLayout row = null;
            for (int i = 0; i < pinned.size(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = dp(8);
                    row.setLayoutParams(rlp);
                    host.addView(row);
                }
                final String pkg = pinned.get(i);
                String label = pkg;
                Drawable icon = null;
                try {
                    label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                    icon = pm.getApplicationIcon(pkg);
                } catch (Throwable ignored) {}

                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(6), dp(9), dp(6), dp(8));
                cell.setBackground(roundedBox(COL_SURFACE, 0x22FFFFFF, 14f));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i % cols > 0) clp.leftMargin = dp(7);
                cell.setLayoutParams(clp);

                ImageView iv = new ImageView(this);
                if (icon != null) iv.setImageDrawable(icon);
                iv.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
                cell.addView(iv);

                TextView tv = new TextView(this);
                tv.setText(label);
                tv.setTextColor(COL_TEXT_PRI);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f);
                tv.setTypeface(null, Typeface.BOLD);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = dp(5);
                tv.setLayoutParams(tlp);
                cell.addView(tv);

                attachBounce(cell);
                final String finalLabel = label;
                cell.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    GameSpaceAudio.playUiClick(FloatingMonitorService.this, true);
                    closeGameSidebarPanel();
                    final Rect b = AntiFpsDropEngine.computeFreeformBounds(this);
                    handler.postDelayed(() -> VirtualPopupWindow.open(
                        FloatingMonitorService.this, windowManager, pkg, finalLabel, b, overlayType()
                    ), 140L);
                });
                cell.setOnLongClickListener(v -> {
                    HapticFeedback.tap(v);
                    List<String> cur = loadPinnedApps();
                    cur.remove(pkg);
                    savePinnedApps(cur);
                    
                    renderAppTray();
                    renderFloatingAppRail();
                    return true;
                });
                if (row != null) row.addView(cell);
            }
            int rem = pinned.size() % cols;
            if (rem != 0 && row != null) {
                for (int k = rem; k < cols; k++) {
                    View sp = new View(this);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1, 1f);
                    slp.leftMargin = dp(7);
                    sp.setLayoutParams(slp);
                    row.addView(sp);
                }
            }
            TextView hint = new TextView(this);
            hint.setText(Lang.t(this, "Tap to open · Long-press icon to remove", "Ketuk untuk buka · Tekan lama ikon untuk hapus"));
            hint.setTextColor(COL_TEXT_DIM);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f);
            hint.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = dp(2);
            hint.setLayoutParams(hlp);
            host.addView(hint);
            return;
        }

        if (cachedAllApps == null) {
            TextView loading = new TextView(this);
            loading.setText(Lang.t(this, "Loading app list...", "Memuat daftar aplikasi..."));
            loading.setTextColor(COL_TEXT_SEC);
            loading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(dp(8), dp(22), dp(8), dp(22));
            host.addView(loading);
            if (!appsLoading && bgHandler != null) {
                appsLoading = true;
                postBg(() -> {
                    List<AppEntry> loaded = new ArrayList<>();
                    try {
                        Intent main = new Intent(Intent.ACTION_MAIN, null);
                        main.addCategory(Intent.CATEGORY_LAUNCHER);
                        List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(main, 0);
                        Set<String> seen = new LinkedHashSet<>();
                        seen.add(getPackageName());
                        for (ResolveInfo ri : resolved) {
                            if (ri.activityInfo == null) continue;
                            String pkg = ri.activityInfo.packageName;
                            if (pkg == null || seen.contains(pkg)) continue;
                            seen.add(pkg);
                            CharSequence cs = ri.loadLabel(getPackageManager());
                            String lbl = cs != null ? cs.toString() : pkg;
                            loaded.add(new AppEntry(pkg, lbl));
                        }
                    } catch (Throwable ignored) {}
                    cachedAllApps = loaded;
                    appsLoading = false;
                    handler.post(() -> {
                        if (appTrayOpen && appPickerMode) renderAppTray();
                    });
                });
            }
            return;
        }

        List<AppEntry> allApps = new ArrayList<>();
        String q = appSearchQuery != null ? appSearchQuery.trim().toLowerCase(Locale.US) : "";
        for (AppEntry entry : cachedAllApps) {
            if (!q.isEmpty() && !entry.label.toLowerCase(Locale.US).contains(q) && !entry.pkg.toLowerCase(Locale.US).contains(q)) {
                continue;
            }
            allApps.add(entry);
        }
        Collections.sort(allApps, (a, b) -> {
            boolean pa = pinned.contains(a.pkg);
            boolean pb = pinned.contains(b.pkg);
            if (pa != pb) return pa ? -1 : 1;
            return a.label.compareToIgnoreCase(b.label);
        });

        if (allApps.isEmpty()) {
            TextView none = new TextView(this);
            none.setText(Lang.t(this, "No apps found.", "Aplikasi tidak ditemukan."));
            none.setTextColor(COL_TEXT_SEC);
            none.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            none.setGravity(Gravity.CENTER);
            none.setPadding(dp(8), dp(18), dp(8), dp(18));
            host.addView(none);
            return;
        }

        int rowIdx = 0;
        for (AppEntry entry : allApps) {
            boolean isPinned = pinned.contains(entry.pkg);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(7), dp(10), dp(7));
            row.setBackground(isPinned
                ? roundedBox(withAlpha(currentAccentColor, 34), withAlpha(currentAccentColor, 130), 8f)
                : roundedBox(COL_SURFACE, 0x18FFFFFF, 8f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);
            if (rowIdx < 8) {
                row.setAlpha(0f);
                row.setTranslationY(dp(8));
                row.animate().alpha(1f).translationY(0f).setStartDelay(rowIdx * 18L).setDuration(180L).setInterpolator(MAC_SPRING).start();
            }
            rowIdx++;

            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(26), dp(26));
            ilp.rightMargin = dp(9);
            iv.setLayoutParams(ilp);
            loadIconAsync(entry.pkg, iv, 28);
            row.addView(iv);

            TextView tv = new TextView(this);
            tv.setText(entry.label);
            tv.setTextColor(COL_TEXT_PRI);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tv.setTypeface(null, isPinned ? Typeface.BOLD : Typeface.NORMAL);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);

            TextView badge = new TextView(this);
            badge.setText(isPinned ? "✓" : "+");
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(isPinned ? 0xFF0A0E15 : COL_TEXT_SEC);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setShape(GradientDrawable.OVAL);
            if (isPinned) {
                bbg.setColor(currentAccentColor);
            } else {
                bbg.setColor(Color.TRANSPARENT);
                bbg.setStroke(dp(1.2f), 0x44FFFFFF);
            }
            badge.setBackground(bbg);
            row.addView(badge);

            attachBounce(row);
            row.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                List<String> cur = loadPinnedApps();
                if (cur.contains(entry.pkg)) {
                    cur.remove(entry.pkg);
                } else {
                    cur.add(entry.pkg);
                }
                savePinnedApps(cur);
                renderAppTray();
                renderFloatingAppRail();
            });
            host.addView(row);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void openGameSidebarPanel() {
        if (sidebarOpen || sidebarScrimView != null || !canDrawOverlayNow()) return;
        View lingeringScrim = closingSidebarScrimView;
        View lingeringBlade = closingSidebarBladeView;
        closingSidebarScrimView = null;
        closingSidebarBladeView = null;
        if (lingeringBlade != null) {
            try { lingeringBlade.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (lingeringScrim != null) {
            try { lingeringScrim.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && lingeringScrim.isAttachedToWindow()) windowManager.removeView(lingeringScrim); } catch (Throwable ignored) {}
        }
        removeMacWindowBar();
        sidebarOpen = true;
        brightnessOpen = false;
        appTrayOpen = false;
        appPickerMode = false;
        updateFpsTrackingState();
        if (edgeHandleView != null) edgeHandleView.setVisibility(View.INVISIBLE);

        postBg(() -> {
            boolean r = SecurityToolkit.isRootAvailable();
            if (r != isRooted) {
                isRooted = r;
                handler.post(this::syncWheelStates);
            }
        });

        int[] screenSz = getRealScreenSize();
        int screenW = screenSz[0];
        int screenH = screenSz[1];
        boolean landscape = screenW > screenH;
        currentAccentColor = accentForSlot(activeModeSlot());
        buildWheelActions();

        panelParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            panelParams.setFitInsetsTypes(0);
        }
        applyCutoutEdge(panelParams);

        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(Color.TRANSPARENT);
        scrim.setAlpha(1f);
        scrim.setOnClickListener(v -> {
            if (activeAudioPicker != null || appTrayOpen) {
                hideSubPopups();
            } else {
                closeGameSidebarPanel();
            }
        });

        int[] cutoutIns = getDisplayCutoutInsets();
        int edgeCutout = landscape ? (dockRight ? cutoutIns[2] : cutoutIns[0]) : 0;
        int edgeMargin = edgeCutout > 0 ? Math.max(dp(6), Math.min(edgeCutout, dp(10))) : dp(6);
        boolean tightLand = landscape && screenH < dp(360);
        int vMargin = tightLand ? dp(2) : (landscape ? dp(6) : 0);
        int bladeW = landscape
            ? Math.min(dp(264), Math.max(dp(248), Math.round(screenW * 0.34f)))
            : Math.min(dp(260), Math.max(dp(240), Math.round(screenW * 0.68f)));
        bladeW = Math.min(bladeW, Math.max(dp(180), screenW - dp(16)));
        int bladeH = landscape
            ? ViewGroup.LayoutParams.MATCH_PARENT
            : Math.min(dp(440), Math.max(dp(280), Math.round(screenH * 0.62f)));

        int safeTop = tightLand ? dp(6) : dp(11);
        int safeBottom = tightLand ? dp(6) : dp(11);

        bladeRoot = new BeveledBladeContainer(this, dockRight);
        bladeRoot.setAccentColor(currentAccentColor);
        bladeRoot.setClickable(true);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(bladeW, bladeH);
        blp.gravity = Gravity.CENTER_VERTICAL | (dockRight ? Gravity.END : Gravity.START);
        blp.leftMargin = dockRight ? 0 : edgeMargin;
        blp.rightMargin = dockRight ? edgeMargin : 0;
        blp.topMargin = vMargin;
        blp.bottomMargin = vMargin;
        bladeRoot.setLayoutParams(blp);

        LinearLayout stack = new LinearLayout(this);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setPadding(dp(12), safeTop, dp(12), safeBottom);
        stack.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(9);
        header.setLayoutParams(hlp);

        TextView btnSide = new TextView(this);
        btnSide.setText("⇄");
        btnSide.setTextColor(COL_TEXT_SEC);
        btnSide.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnSide.setGravity(Gravity.CENTER);
        btnSide.setBackground(roundedBox(COL_SURFACE, 0x2AFFFFFF, 6f));
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        if (dockRight) sideLp.rightMargin = dp(5);
        btnSide.setLayoutParams(sideLp);
        attachBounce(btnSide);
        btnSide.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, true);
            dockRight = !dockRight;
            getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit().putBoolean("dock_right", dockRight).apply();
            updateHandleGravity();
            closeGameSidebarPanel();
        });

        MiniTermonLogoView tmLogo = new MiniTermonLogoView(this);
        LinearLayout.LayoutParams tmlp = new LinearLayout.LayoutParams(dp(20), dp(20));
        tmlp.rightMargin = dp(5);
        tmLogo.setLayoutParams(tmlp);

        TextView brandTv = new TextView(this);
        brandTv.setText("TERMON");
        brandTv.setSingleLine(true);
        brandTv.setMaxLines(1);
        brandTv.setEllipsize(TextUtils.TruncateAt.END);
        brandTv.setLetterSpacing(0.05f);
        brandTv.setTextColor(COL_TEXT_PRI);
        brandTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        brandTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        brandTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sbBatPill = new TextView(this);
        sbBatPill.setText("--° · --%");
        sbBatPill.setSingleLine(true);
        sbBatPill.setMaxLines(1);
        sbBatPill.setTextColor(COL_TEXT_SEC);
        sbBatPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        sbBatPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sbBatPill.setPadding(dp(5), dp(3f), dp(5), dp(3f));
        sbBatPill.setBackground(roundedBox(COL_SURFACE, 0x2AFFFFFF, 5f));
        LinearLayout.LayoutParams batLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        batLp.rightMargin = dp(4);
        sbBatPill.setLayoutParams(batLp);

        sbPingPill = new TextView(this);
        sbPingPill.setText(lastPingMs > 0 ? (lastPingMs + "ms") : "--ms");
        sbPingPill.setSingleLine(true);
        sbPingPill.setMaxLines(1);
        sbPingPill.setTextColor(lastPingMs > 0 ? (lastPingMs < 60 ? 0xFF22C55E : (lastPingMs < 120 ? COL_WARN_AMBER : 0xFFEF4444)) : COL_TEXT_DIM);
        sbPingPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        sbPingPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sbPingPill.setPadding(dp(5), dp(3f), dp(5), dp(3f));
        sbPingPill.setBackground(roundedBox(COL_SURFACE, 0x2AFFFFFF, 5f));
        LinearLayout.LayoutParams pingLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!dockRight) pingLp.rightMargin = dp(4);
        sbPingPill.setLayoutParams(pingLp);
        startSidebarPing();

        if (dockRight) {
            header.addView(btnSide);
            header.addView(tmLogo);
            header.addView(brandTv);
            header.addView(sbBatPill);
            header.addView(sbPingPill);
        } else {
            header.addView(tmLogo);
            header.addView(brandTv);
            header.addView(sbBatPill);
            header.addView(sbPingPill);
            header.addView(btnSide);
        }
        stack.addView(header);

        telemetryView = new TelemetryStripView(this);
        telemetryView.setAccentColor(currentAccentColor);
        telemetryView.setClickable(true);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(86));
        tvlp.bottomMargin = dp(9);
        telemetryView.setLayoutParams(tvlp);
        stack.addView(telemetryView);

        modeTrack = new FrameLayout(this);
        modeTrack.setPadding(dp(2.5f), dp(2.5f), dp(2.5f), dp(2.5f));
        modeTrack.setBackground(roundedBox(COL_SURFACE, 0x22FFFFFF, 12f));
        LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        mtlp.bottomMargin = dp(7);
        modeTrack.setLayoutParams(mtlp);

        modeIndicator = new View(this);
        modeIndicatorBg = roundedBox(withAlpha(currentAccentColor, 54), withAlpha(currentAccentColor, 150), 9.5f);
        modeIndicator.setBackground(modeIndicatorBg);
        modeIndicator.setLayoutParams(new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        modeTrack.addView(modeIndicator);

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sbModeSmart = buildModeSegment("Smart", 0);
        sbModeEco = buildModeSegment(Lang.t(this, "Cooling", "Cooling"), 1);
        sbModeBal = buildModeSegment(Lang.t(this, "Balanced", "Balanced"), 2);
        sbModeTurbo = buildModeSegment("Turbo", 3);
        modeRow.addView(sbModeSmart);
        modeRow.addView(sbModeEco);
        modeRow.addView(sbModeBal);
        modeRow.addView(sbModeTurbo);
        modeTrack.addView(modeRow);
        stack.addView(modeTrack);

        maxDeviceBrightness = resolveDeviceMaxBrightness();
        boolean autoBriNow = isAutoBrightnessEnabled();
        brightLocked = !autoBriNow;
        sliderLocked = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("slider_locked", false);

        brightnessPopup = new LinearLayout(this);
        brightnessPopup.setOrientation(LinearLayout.HORIZONTAL);
        brightnessPopup.setGravity(Gravity.CENTER_VERTICAL);
        brightnessPopup.setPadding(dp(6), dp(3), dp(6), dp(3));
        brightnessPopup.setBackground(roundedBox(COL_SURFACE, 0x20FFFFFF, 7f));
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        brlp.bottomMargin = dp(7);
        brightnessPopup.setLayoutParams(brlp);

        sbBrightAutoBtn = new ImageView(this);
        sbBrightAutoBtn.setImageResource(R.drawable.ic_gs_sun);
        sbBrightAutoBtn.setPadding(dp(5), dp(5), dp(5), dp(5));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(26), dp(26));
        slp.rightMargin = dp(2);
        sbBrightAutoBtn.setLayoutParams(slp);
        attachBounce(sbBrightAutoBtn);
        sbBrightAutoBtn.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, !isAutoBrightnessEnabled());
            boolean enableAuto = !isAutoBrightnessEnabled();
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this)) {
                try {
                    Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                        enableAuto ? Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC : Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    brightLocked = !enableAuto;
                    if (enableAuto) sliderLocked = false;
                    getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit()
                        .putBoolean("bright_locked", brightLocked)
                        .putBoolean("slider_locked", sliderLocked)
                        .apply();
                    syncModeAndBrightUi(false);
                    return;
                } catch (Throwable ignored) {}
            }
            if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
                brightLocked = !enableAuto;
                if (enableAuto) sliderLocked = false;
                getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit()
                    .putBoolean("bright_locked", brightLocked)
                    .putBoolean("slider_locked", sliderLocked)
                    .apply();
                postBg(() -> AntiFpsDropEngine.setAutoBrightnessLocked(brightLocked));
                syncModeAndBrightUi(false);
            } else {
                openWriteSettingsPermission();
            }
        });
        brightnessPopup.addView(sbBrightAutoBtn);

        sbBrightSeek = new SeekBar(this);
        sbBrightSeek.setBackground(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            sbBrightSeek.setSplitTrack(false);
        }
        GradientDrawable briThumb = new GradientDrawable();
        briThumb.setShape(GradientDrawable.OVAL);
        briThumb.setSize(dp(13), dp(13));
        briThumb.setColor(currentAccentColor);
        briThumb.setStroke(dp(2), Color.WHITE);
        sbBrightSeek.setThumb(briThumb);
        sbBrightSeek.setMax(1000);
        int curBri = maxDeviceBrightness / 2;
        try {
            curBri = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, curBri);
        } catch (Throwable ignored) {}
        sbBrightSeek.setProgress(brightnessToSlider(curBri));
        sbBrightSeek.setEnabled(!sliderLocked);
        sbBrightSeek.setAlpha(sliderLocked ? 0.45f : 1f);
        sbBrightSeek.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sbBrightSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean prompted = false;
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || sliderLocked) return;
                lastSidebarBrightWriteMs = SystemClock.uptimeMillis();
                int val = sliderToBrightness(progress);
                if (!applyBrightnessNonRootOrPrompt(val, !prompted)) prompted = true;
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { prompted = false; userDraggingBrightness = true; lastSidebarBrightWriteMs = SystemClock.uptimeMillis(); }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                userDraggingBrightness = false;
                lastSidebarBrightWriteMs = SystemClock.uptimeMillis();
                if (pendingShzBright >= 0 && bgHandler != null) {
                    bgHandler.removeCallbacks(shzBrightTask);
                    postBg(shzBrightTask);
                }
            }
        });
        brightnessPopup.addView(sbBrightSeek);

        sbBrightLockBtn = null;
        sbBrightLockIcon = new ImageView(this);
        sbBrightLockIcon.setImageResource(R.drawable.ic_gs_lock);
        sbBrightLockIcon.setPadding(dp(5), dp(5), dp(5), dp(5));
        LinearLayout.LayoutParams lklp = new LinearLayout.LayoutParams(dp(26), dp(26));
        lklp.leftMargin = dp(2);
        sbBrightLockIcon.setLayoutParams(lklp);
        attachBounce(sbBrightLockIcon);
        sbBrightLockIcon.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, !sliderLocked);
            boolean nextLock = !sliderLocked;
            sliderLocked = nextLock;
            if (nextLock) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this)) {
                    try {
                        Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                        brightLocked = true;
                    } catch (Throwable ignored) {}
                } else if (isRooted || com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    brightLocked = true;
                    postBg(() -> AntiFpsDropEngine.setAutoBrightnessLocked(true));
                }
            }
            getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).edit()
                .putBoolean("slider_locked", sliderLocked)
                .putBoolean("bright_locked", brightLocked)
                .apply();
            syncModeAndBrightUi(false);
        });
        brightnessPopup.addView(sbBrightLockIcon);
        stack.addView(brightnessPopup);
        registerBrightnessObserver();

        header.setOnTouchListener(new View.OnTouchListener() {
            private float sx;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = e.getRawX();
                    return true;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - sx;
                    float outward = dockRight ? dx : -dx;
                    if (outward > 0 && bladeRoot != null) {
                        bladeRoot.setTranslationX(dockRight ? outward * 0.55f : -outward * 0.55f);
                    }
                    return true;
                } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    float dx = e.getRawX() - sx;
                    float outward = dockRight ? dx : -dx;
                    if (outward > dp(38)) {
                        closeGameSidebarPanel();
                    } else if (bladeRoot != null) {
                        bladeRoot.animate().translationX(0f).setDuration(180L).setInterpolator(MAC_SPRING).start();
                    }
                    return true;
                }
                return false;
            }
        });

        GameSpaceAudio.preload(this);
        rotaryWheel = new MedallionWheelView(this, dockRight);
        rotaryWheel.setAccentColor(currentAccentColor);
        rotaryWheel.setMinimumHeight(dp(110));
        rotaryWheel.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        stack.addView(rotaryWheel);

        bladeRoot.addView(stack);

        floatingAppRail = new ChamferedRailContainer(this);
        floatingAppRail.setAccentColor(currentAccentColor);
        floatingAppRail.setOrientation(LinearLayout.VERTICAL);
        floatingAppRail.setGravity(Gravity.CENTER_HORIZONTAL);
        floatingAppRail.setPadding(dp(6), dp(9), dp(6), dp(9));
        floatingAppRail.setClickable(true);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.gravity = Gravity.CENTER_VERTICAL | (dockRight ? Gravity.END : Gravity.START);
        if (dockRight) rlp.rightMargin = edgeMargin + bladeW + dp(6);
        else rlp.leftMargin = edgeMargin + bladeW + dp(6);
        floatingAppRail.setLayoutParams(rlp);

        int resolvedBladeH = landscape ? Math.round(screenH * 0.82f) : bladeH;
        int maxScrollH = Math.max(dp(120), resolvedBladeH - dp(62));

        androidx.recyclerview.widget.RecyclerView railRv = new androidx.recyclerview.widget.RecyclerView(this);
        railRv.setTag("rail_rv");
        railRv.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this, androidx.recyclerview.widget.LinearLayoutManager.VERTICAL, false));
        railRv.setVerticalScrollBarEnabled(false);
        railRv.setVerticalFadingEdgeEnabled(true);
        railRv.setFadingEdgeLength(dp(18));
        railRv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        railRv.setItemAnimator(null);
        railRv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        floatingAppRail.addView(railRv);

        TextView railAddBtn = new TextView(this);
        railAddBtn.setText("+");
        railAddBtn.setTextColor(currentAccentColor);
        railAddBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        railAddBtn.setTypeface(null, Typeface.BOLD);
        railAddBtn.setGravity(Gravity.CENTER);
        railAddBtn.setBackground(roundedBox(withAlpha(currentAccentColor, 28), withAlpha(currentAccentColor, 130), 8f));
        LinearLayout.LayoutParams raddLp = new LinearLayout.LayoutParams(dp(36), dp(34));
        raddLp.topMargin = dp(4);
        raddLp.gravity = Gravity.CENTER_HORIZONTAL;
        railAddBtn.setLayoutParams(raddLp);
        attachBounce(railAddBtn);
        railAddBtn.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, true);
            if (appTrayPopup == null) return;
            if (appTrayOpen && appPickerMode) {
                hideSubPopups();
            } else {
                if (activeAudioPicker != null) dismissAudioPicker(false);
                setSidebarShellVisible(false);
                appTrayOpen = true;
                appPickerMode = true;
                renderAppTray();
                appTrayPopup.setVisibility(View.VISIBLE);
                appTrayPopup.setAlpha(0f);
                appTrayPopup.setScaleX(0.92f);
                appTrayPopup.setScaleY(0.92f);
                appTrayPopup.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(MAC_SPRING).start();
            }
        });
        floatingAppRail.addView(railAddBtn);
        floatingAppRail.setTag(maxScrollH);
        renderFloatingAppRail();

        appTrayPopup = new ChamferedPopupContainer(this);
        appTrayPopup.setAccentColor(currentAccentColor);
        appTrayPopup.setOrientation(LinearLayout.VERTICAL);
        appTrayPopup.setPadding(dp(15), dp(13), dp(15), dp(13));
        appTrayPopup.setVisibility(View.GONE);
        appTrayPopup.setClickable(true);
        int trayW = Math.min(dp(landscape ? 280 : 288), Math.round(screenW * (landscape ? 0.56f : 0.86f)));
        FrameLayout.LayoutParams aplp = new FrameLayout.LayoutParams(trayW, ViewGroup.LayoutParams.WRAP_CONTENT);
        aplp.gravity = Gravity.CENTER;
        appTrayPopup.setLayoutParams(aplp);

        LinearLayout trayHeader = new LinearLayout(this);
        trayHeader.setOrientation(LinearLayout.HORIZONTAL);
        trayHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams thp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        thp.bottomMargin = dp(10);
        trayHeader.setLayoutParams(thp);

        FrameLayout appBadge = new FrameLayout(this);
        appBadge.setBackground(roundedBox(withAlpha(currentAccentColor, 34), withAlpha(currentAccentColor, 130), 7f));
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(dp(28), dp(28));
        ablp.rightMargin = dp(9);
        appBadge.setLayoutParams(ablp);
        ImageView appIc = new ImageView(this);
        appIc.setImageResource(R.drawable.ic_gs_apps);
        appIc.setColorFilter(currentAccentColor);
        FrameLayout.LayoutParams ailp = new FrameLayout.LayoutParams(dp(15), dp(15));
        ailp.gravity = Gravity.CENTER;
        appIc.setLayoutParams(ailp);
        appBadge.addView(appIc);
        trayHeader.addView(appBadge);

        appTrayTitle = new TextView(this);
        appTrayTitle.setText(Lang.t(this, "Select Apps", "Pilih Aplikasi"));
        appTrayTitle.setTextColor(COL_TEXT_PRI);
        appTrayTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        appTrayTitle.setTypeface(null, Typeface.BOLD);
        appTrayTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        trayHeader.addView(appTrayTitle);

        appTrayAddBtn = new TextView(this);
        appTrayAddBtn.setText(Lang.t(this, "Done", "Selesai"));
        appTrayAddBtn.setTextColor(currentAccentColor);
        appTrayAddBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        appTrayAddBtn.setTypeface(null, Typeface.BOLD);
        appTrayAddBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        appTrayAddBtn.setBackground(roundedBox(withAlpha(currentAccentColor, 34), withAlpha(currentAccentColor, 125), 8f));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.rightMargin = dp(6);
        appTrayAddBtn.setLayoutParams(addLp);
        attachBounce(appTrayAddBtn);
        appTrayAddBtn.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (appPickerMode) {
                hideSubPopups();
            } else {
                appPickerMode = true;
                renderAppTray();
            }
        });
        trayHeader.addView(appTrayAddBtn);

        FrameLayout btnCloseApps = new FrameLayout(this);
        btnCloseApps.setBackground(roundedBox(0x18FFFFFF, 0x2FFFFFFF, 8f));
        btnCloseApps.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        ImageView xAppIc = new ImageView(this);
        xAppIc.setImageResource(R.drawable.ic_close_small);
        xAppIc.setColorFilter(COL_TEXT_PRI);
        FrameLayout.LayoutParams xailp = new FrameLayout.LayoutParams(dp(14), dp(14));
        xailp.gravity = Gravity.CENTER;
        xAppIc.setLayoutParams(xailp);
        btnCloseApps.addView(xAppIc);
        attachBounce(btnCloseApps);
        btnCloseApps.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            hideSubPopups();
        });
        trayHeader.addView(btnCloseApps);
        appTrayPopup.addView(trayHeader);

        appSearchBar = new LinearLayout(this);
        appSearchBar.setOrientation(LinearLayout.HORIZONTAL);
        appSearchBar.setGravity(Gravity.CENTER_VERTICAL);
        appSearchBar.setPadding(dp(10), dp(4), dp(8), dp(4));
        appSearchBar.setBackground(roundedBox(COL_SURFACE, 0x26FFFFFF, 9f));
        appSearchBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.bottomMargin = dp(9);
        appSearchBar.setLayoutParams(sblp);

        ImageView searchIc = new ImageView(this);
        searchIc.setImageResource(R.drawable.ic_search_small);
        searchIc.setColorFilter(COL_TEXT_DIM);
        LinearLayout.LayoutParams siclp = new LinearLayout.LayoutParams(dp(15), dp(15));
        siclp.rightMargin = dp(7);
        searchIc.setLayoutParams(siclp);
        appSearchBar.addView(searchIc);

        appSearchInput = new EditText(this);
        appSearchInput.setHint(Lang.t(this, "Search apps...", "Cari aplikasi..."));
        appSearchInput.setHintTextColor(COL_TEXT_DIM);
        appSearchInput.setTextColor(COL_TEXT_PRI);
        appSearchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        appSearchInput.setSingleLine(true);
        appSearchInput.setBackground(null);
        appSearchInput.setPadding(0, dp(4), 0, dp(4));
        appSearchInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        appSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                appSearchQuery = s != null ? s.toString() : "";
                if (searchDebounceRunnable != null) handler.removeCallbacks(searchDebounceRunnable);
                searchDebounceRunnable = () -> {
                    if (appPickerMode && appTrayOpen) renderAppTray();
                };
                handler.postDelayed(searchDebounceRunnable, 120L);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        appSearchBar.addView(appSearchInput);

        ImageView clearSearchIc = new ImageView(this);
        clearSearchIc.setImageResource(R.drawable.ic_close_small);
        clearSearchIc.setColorFilter(COL_TEXT_DIM);
        clearSearchIc.setPadding(dp(4), dp(4), dp(4), dp(4));
        clearSearchIc.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
        clearSearchIc.setOnClickListener(v -> {
            if (appSearchInput != null) appSearchInput.setText("");
        });
        appSearchBar.addView(clearSearchIc);
        appTrayPopup.addView(appSearchBar);

        ScrollView trayScroll = new ScrollView(this);
        trayScroll.setVerticalScrollBarEnabled(false);
        trayScroll.setVerticalFadingEdgeEnabled(true);
        trayScroll.setFadingEdgeLength(dp(18));
        int trayScrollH = Math.min(dp(landscape ? 200 : 220), Math.round(screenH * (landscape ? 0.50f : 0.40f)));
        trayScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, trayScrollH));
        LinearLayout gridHost = new LinearLayout(this);
        gridHost.setOrientation(LinearLayout.VERTICAL);
        gridHost.setTag("app_grid_host");
        trayScroll.addView(gridHost);
        trayScroll.setTag("app_tray_scroll");
        appTrayPopup.addView(trayScroll);
        attachScrollDepthMotion(trayScroll, gridHost);

        scrim.addView(bladeRoot);
        scrim.addView(floatingAppRail);
        scrim.addView(appTrayPopup);
        sidebarScrimView = scrim;

        syncWheelStates();
        syncModeAndBrightUi(false);
        try {
            windowManager.addView(sidebarScrimView, panelParams);
        } catch (Throwable ignored) {
            unregisterBrightnessObserver();
            clearSidebarPanelRefs();
            sidebarOpen = false;
            if (edgeHandleView != null) {
                edgeHandleView.setVisibility(View.VISIBLE);
            }
            return;
        }

        bladeRoot.setPivotX(dockRight ? bladeW : 0f);
        bladeRoot.setPivotY(landscape ? (screenH * 0.5f) : (bladeH * 0.5f));
        bladeRoot.setTranslationX(dockRight ? dp(48) : -dp(48));
        bladeRoot.setScaleX(0.96f);
        bladeRoot.setScaleY(0.98f);
        bladeRoot.setAlpha(0f);

        floatingAppRail.setTranslationX(dockRight ? dp(36) : -dp(36));
        floatingAppRail.setAlpha(0f);

        bladeRoot.animate().alpha(1f).setDuration(180L).start();
        SpringAnimation bladeTx = new SpringAnimation(bladeRoot, DynamicAnimation.TRANSLATION_X, 0f);
        bladeTx.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM).setDampingRatio(0.76f);
        bladeTx.start();
        SpringAnimation bladeSx = new SpringAnimation(bladeRoot, DynamicAnimation.SCALE_X, 1f);
        bladeSx.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM).setDampingRatio(0.78f);
        bladeSx.start();
        SpringAnimation bladeSy = new SpringAnimation(bladeRoot, DynamicAnimation.SCALE_Y, 1f);
        bladeSy.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM).setDampingRatio(0.78f);
        bladeSy.start();
        View[] animTargets = {telemetryView, modeTrack, brightnessPopup, rotaryWheel};
        for (int ai = 0; ai < animTargets.length; ai++) {
            View av = animTargets[ai];
            if (av == null) continue;
            av.setAlpha(0f);
            av.setTranslationY(dp(12));
            av.setScaleX(0.96f);
            av.setScaleY(0.96f);
            av.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(35L * (ai + 1))
                .setDuration(240L)
                .setInterpolator(MAC_SPRING)
                .start();
        }

        floatingAppRail.animate().alpha(1f).setStartDelay(30L).setDuration(190L).start();
        SpringAnimation railTx = new SpringAnimation(floatingAppRail, DynamicAnimation.TRANSLATION_X, 0f);
        railTx.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM).setDampingRatio(0.75f);
        railTx.start();

        rotaryWheel.playIntroSpin();
        prewarmAppListAsync();
        modeTrack.post(() -> positionModeIndicator(activeModeSlot(), false));
    }

    private TextView buildModeSegment(String label, int slotIdx) {
        TextView tv = new TextView(this);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tv.setGravity(Gravity.CENTER);
        tv.setText(label);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            GameSpaceAudio.playUiClick(this, true);
            if (slotIdx == 0) {
                ProfileState.setSmartModeEnabled(this, true);
                ProfileState.setMode(this, ProfileState.MODE_BALANCED);
                ProfileState.setGamingBoostEnabled(this, false);
            } else {
                ProfileState.setSmartModeEnabled(this, false);
                int modeVal = slotIdx == 1 ? ProfileState.MODE_COOL
                    : (slotIdx == 3 ? ProfileState.MODE_TURBO : ProfileState.MODE_BALANCED);
                ProfileState.setMode(this, modeVal);
                ProfileState.setGamingBoostEnabled(this, modeVal == ProfileState.MODE_TURBO);
            }
            final long gen = modeSwitchGen.incrementAndGet();
            postBg(() -> {
                if (modeSwitchGen.get() != gen) return;
                SharedPreferences spEco = getSharedPreferences("termon_eco_prefs", MODE_PRIVATE);
                if (slotIdx != 1 && spEco.contains("saved_bri")) {
                    int prevB = spEco.getInt("saved_bri", -1);
                    spEco.edit().remove("saved_bri").apply();
                    if (prevB > 0 && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this))) {
                        try {
                            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, prevB);
                            handler.post(() -> {
                                if (sbBrightSeek != null) sbBrightSeek.setProgress(brightnessToSlider(prevB));
                            });
                        } catch (Throwable ignored) {}
                    }
                }
                setSystemLowPowerMode(slotIdx == 1);
                TermonModuleManager.applyPerformanceMode(this, slotIdx);
                if (isRooted) {
                    try {
                        if (slotIdx == 3) {
                            RootHandler.executeCommand("for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat $p/cpuinfo_max_freq 2>/dev/null); if [ -n \"$m\" ]; then echo $m > $p/scaling_max_freq 2>/dev/null; fi; done");
                            GovernorEngine.gaming();
                            AntiFpsDropEngine.applyGameStability(this, true);
                            fpsStabilityOn = true;
                            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", true).apply();
                        } else if (slotIdx == 1) {
                            GovernorEngine.cool();
                            RootHandler.executeCommand("for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat $p/cpuinfo_max_freq 2>/dev/null); if [ -n \"$m\" ]; then cap=$((m * 65 / 100)); echo $cap > $p/scaling_max_freq 2>/dev/null; fi; done; settings put system min_refresh_rate 60.0; settings put system peak_refresh_rate 60.0");
                            AntiFpsDropEngine.applyGameStability(this, false);
                            fpsStabilityOn = false;
                            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", false).apply();
                        } else {
                            RootHandler.executeCommand("for p in /sys/devices/system/cpu/cpufreq/policy*; do m=$(cat $p/cpuinfo_max_freq 2>/dev/null); if [ -n \"$m\" ]; then echo $m > $p/scaling_max_freq 2>/dev/null; fi; done");
                            GovernorEngine.balanced();
                            AntiFpsDropEngine.applyGameStability(this, false);
                            fpsStabilityOn = false;
                            getSharedPreferences("termon_gaming_prefs", MODE_PRIVATE).edit().putBoolean("fps_stability_lock", false).apply();
                        }
                    } catch (Throwable ignored) {}
                } else if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    try {
                        String fgNow = com.ilmi.termon.core.GameDetector.getForegroundPackage(this);
                        String fgGame = (fgNow != null && com.ilmi.termon.core.GameDetector.isGamePackage(this, fgNow)) ? fgNow : "";
                        com.ilmi.termon.core.ShizukuBridge.applyTurboShizuku(slotIdx == 3, fgGame);
                    } catch (Throwable ignored) {}
                } else if (slotIdx == 1) {
                    AntiFpsDropEngine.runQuickMemoryAndTrim(this);
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this)) {
                        try {
                            int curB = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, maxDeviceBrightness / 2);
                            if (!spEco.contains("saved_bri")) spEco.edit().putInt("saved_bri", curB).apply();
                            int nextB = Math.max(18, Math.round(curB * 0.78f));
                            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, nextB);
                            handler.post(() -> {
                                if (sbBrightSeek != null) sbBrightSeek.setProgress(brightnessToSlider(nextB));
                            });
                        } catch (Throwable ignored) {}
                    }
                } else if (slotIdx == 2) {
                    long[] r = AntiFpsDropEngine.readRamInfo(this);
                    if (r[2] >= 75L) AntiFpsDropEngine.runQuickMemoryAndTrim(this);
                } else if (slotIdx == 3) {
                    AntiFpsDropEngine.runQuickMemoryAndTrim(this);
                } else if (slotIdx == 0) {
                    smartThermalActive = false;
                    long[] r = AntiFpsDropEngine.readRamInfo(this);
                    if (r[2] >= 80L) AntiFpsDropEngine.runQuickMemoryAndTrim(this);
                }
                if (modeSwitchGen.get() != gen) return;
                handler.post(this::syncWheelStates);
            });
            syncModeAndBrightUi(true);
            ProfileState.syncAllSurfaces(this);
        });
        return tv;
    }

    private void positionModeIndicator(int slot, boolean animate) {
        if (modeTrack == null || modeIndicator == null) return;
        int trackW = modeTrack.getWidth() - modeTrack.getPaddingLeft() - modeTrack.getPaddingRight();
        if (trackW <= 0) return;
        int segW = trackW / 4;
        ViewGroup.LayoutParams lp = modeIndicator.getLayoutParams();
        if (lp.width != segW) {
            lp.width = segW;
            modeIndicator.setLayoutParams(lp);
        }
        float targetX = slot * segW;
        if (modeIndicatorAnim != null) {
            modeIndicatorAnim.cancel();
            modeIndicatorAnim = null;
        }
        if (animate) {
            modeIndicatorAnim = ObjectAnimator.ofFloat(modeIndicator, "translationX", modeIndicator.getTranslationX(), targetX);
            modeIndicatorAnim.setDuration(250L);
            modeIndicatorAnim.setInterpolator(MAC_SPRING);
            modeIndicatorAnim.start();
        } else {
            modeIndicator.setTranslationX(targetX);
        }
    }

    private void animateAccentTransition(int newAccent) {
        if (newAccent == currentAccentColor) return;
        int oldAccent = currentAccentColor;
        currentAccentColor = newAccent;
        if (accentTransitionAnim != null) {
            accentTransitionAnim.cancel();
            accentTransitionAnim = null;
        }
        accentTransitionAnim = ValueAnimator.ofObject(new ArgbEvaluator(), oldAccent, newAccent);
        accentTransitionAnim.setDuration(260L);
        accentTransitionAnim.addUpdateListener(anim -> {
            int col = (int) anim.getAnimatedValue();
            if (bladeRoot != null) bladeRoot.setAccentColor(col);
            if (telemetryView != null) telemetryView.setAccentColor(col);
            if (rotaryWheel != null) rotaryWheel.setAccentColor(col);
            if (modeIndicatorBg != null) {
                modeIndicatorBg.setColor(withAlpha(col, 54));
                modeIndicatorBg.setStroke(dp(1), withAlpha(col, 150));
            }
        });
        accentTransitionAnim.start();
        styleEdgeHandlePill();
    }

    private void syncModeAndBrightUi(boolean animateMode) {
        int slot = activeModeSlot();
        int targetAccent = accentForSlot(slot);
        if (animateMode) {
            animateAccentTransition(targetAccent);
        } else {
            currentAccentColor = targetAccent;
            if (bladeRoot != null) bladeRoot.setAccentColor(targetAccent);
            if (telemetryView != null) telemetryView.setAccentColor(targetAccent);
            if (rotaryWheel != null) rotaryWheel.setAccentColor(targetAccent);
            if (modeIndicatorBg != null) {
                modeIndicatorBg.setColor(withAlpha(targetAccent, 54));
                modeIndicatorBg.setStroke(dp(1), withAlpha(targetAccent, 150));
            }
        }
        positionModeIndicator(slot, animateMode);

                if (sbModeSmart != null) sbModeSmart.setTextColor(slot == 0 ? COL_TEXT_PRI : COL_TEXT_SEC);
        if (sbModeEco != null) {
            sbModeEco.setText(Lang.t(this, "Cooling", "Cooling"));
            sbModeEco.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            sbModeEco.setTextColor(slot == 1 ? COL_TEXT_PRI : COL_TEXT_SEC);
        }
        if (sbModeBal != null) sbModeBal.setTextColor(slot == 2 ? COL_TEXT_PRI : COL_TEXT_SEC);
        if (sbModeTurbo != null) {
            sbModeTurbo.setText("Turbo");
            sbModeTurbo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            sbModeTurbo.setTextColor(slot == 3 ? COL_TEXT_PRI : COL_TEXT_SEC);
        }

        boolean autoOn = !brightLocked && !sliderLocked;
        if (sbBrightAutoBtn != null) {
            sbBrightAutoBtn.setColorFilter(autoOn ? currentAccentColor : COL_TEXT_SEC);
            sbBrightAutoBtn.setBackground(autoOn
                ? roundedBox(withAlpha(currentAccentColor, 42), withAlpha(currentAccentColor, 160), 6f)
                : roundedBox(0x12FFFFFF, 0x1AFFFFFF, 6f));
        }
        if (sbBrightLockIcon != null) {
            sbBrightLockIcon.setColorFilter(sliderLocked ? currentAccentColor : COL_TEXT_SEC);
            sbBrightLockIcon.setBackground(sliderLocked
                ? roundedBox(withAlpha(currentAccentColor, 42), withAlpha(currentAccentColor, 160), 6f)
                : roundedBox(0x12FFFFFF, 0x1AFFFFFF, 6f));
        }
        if (sbBrightSeek != null) {
            sbBrightSeek.setEnabled(!sliderLocked);
            sbBrightSeek.setAlpha(sliderLocked ? 0.45f : 1f);
            android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(currentAccentColor);
            sbBrightSeek.setProgressTintList(tint);
            Drawable th = sbBrightSeek.getThumb();
            if (th instanceof GradientDrawable) {
                ((GradientDrawable) th).setColor(currentAccentColor);
            } else {
                sbBrightSeek.setThumbTintList(tint);
            }
            sbBrightSeek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x36FFFFFF));
        }
        if (floatingAppRail != null) {
            floatingAppRail.setAccentColor(currentAccentColor);
        }
        if (appTrayPopup != null) {
            appTrayPopup.setAccentColor(currentAccentColor);
        }
    }

    private void closeGameSidebarPanel() {
        if (!sidebarOpen || sidebarScrimView == null) return;
        sidebarOpen = false;
        brightnessOpen = false;
        appTrayOpen = false;
        appPickerMode = false;
        updateFpsTrackingState();
        final View scrim = sidebarScrimView;
        final View blade = bladeRoot;
        final View rail = floatingAppRail;
        final View pop = appTrayPopup;
        sidebarScrimView = null;
        bladeRoot = null;
        floatingAppRail = null;
        stopPingOverlay();
        unregisterBrightnessObserver();
        sbPingPill = null;
        sbBrightSeek = null;
        telemetryView = null;
        rotaryWheel = null;
        clearSidebarPanelRefs();
        if (pop != null && pop.getVisibility() == View.VISIBLE) {
            pop.animate()
                .alpha(0f)
                .scaleX(0.88f)
                .scaleY(0.88f)
                .setDuration(260L)
                .setInterpolator(MAC_CLOSE_EASE)
                .withLayer()
                .start();
        }
        if (rail != null) {
            rail.animate()
                .translationX(dockRight ? dp(56) : -dp(56))
                .scaleX(0.86f)
                .scaleY(0.88f)
                .alpha(0f)
                .setDuration(260L)
                .setInterpolator(MAC_CLOSE_EASE)
                .withLayer()
                .start();
        }
        if (blade != null) {
            closingSidebarScrimView = scrim;
            closingSidebarBladeView = blade;
            scrim.animate().alpha(0f).setDuration(220L).setInterpolator(new DecelerateInterpolator()).start();
            blade.animate()
                .translationX(dockRight ? dp(58) : -dp(58))
                .scaleX(0.92f)
                .scaleY(0.94f)
                .alpha(0f)
                .setDuration(260L)
                .setInterpolator(MAC_CLOSE_EASE)
                .withEndAction(() -> {
                    if (closingSidebarScrimView == scrim) closingSidebarScrimView = null;
                    if (closingSidebarBladeView == blade) closingSidebarBladeView = null;
                    try { if (windowManager != null && scrim.isAttachedToWindow()) windowManager.removeView(scrim); } catch (Throwable ignored) {}
                    if (edgeHandleView != null && wantSidebar && !serviceDestroyed && !sidebarOpen) {
                        edgeHandleView.setVisibility(View.VISIBLE);
                        updateHandleGravity();
                        scheduleHandleIdleFade();
                    }
                })
                .start();
        } else {
            try { if (windowManager != null && scrim.isAttachedToWindow()) windowManager.removeView(scrim); } catch (Throwable ignored) {}
            if (edgeHandleView != null && wantSidebar && !serviceDestroyed) {
                edgeHandleView.setVisibility(View.VISIBLE);
                updateHandleGravity();
                scheduleHandleIdleFade();
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void openAfkOverlay() {
        if (afkOverlayView != null || !canDrawOverlayNow()) return;
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            | WindowManager.LayoutParams.FLAG_FULLSCREEN;
        afkParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            flags,
            PixelFormat.OPAQUE
        );
        afkParams.screenBrightness = 0.05f;
        applyCutoutEdge(afkParams);

        final Runnable wakeAfkDisplay = () -> {
            if (afkOverlayView == null || afkParams == null) return;
            try {
                afkParams.screenBrightness = 0.22f;
                windowManager.updateViewLayout(afkOverlayView, afkParams);
            } catch (Throwable ignored) {}
            if (afkDimBackRunnable != null) handler.removeCallbacks(afkDimBackRunnable);
            afkDimBackRunnable = () -> {
                if (afkOverlayView == null || afkParams == null) return;
                try {
                    afkParams.screenBrightness = 0.05f;
                    windowManager.updateViewLayout(afkOverlayView, afkParams);
                } catch (Throwable ignored) {}
            };
            handler.postDelayed(afkDimBackRunnable, 3000L);
        };

        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                wakeAfkDisplay.run();
            }
            return true;
        });
        overlay.setAlpha(0f);
        overlay.setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        center.setLayoutParams(clp);

        afkClockView = new TextView(this);
        afkClockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        afkClockView.setTextColor(0xFFF4F6FA);
        afkClockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 58f);
        afkClockView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            afkClockView.setFontFeatureSettings("tnum");
        }
        afkClockView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clkLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clkLp.gravity = Gravity.CENTER_HORIZONTAL;
        afkClockView.setLayoutParams(clkLp);
        center.addView(afkClockView);

        afkBatView = new TextView(this);
        afkBatView.setText("--% · --°C");
        afkBatView.setTextColor(0xFF8A94A6);
        afkBatView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            afkBatView.setFontFeatureSettings("tnum");
        }
        afkBatView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        blp.topMargin = dp(6);
        blp.bottomMargin = dp(34);
        afkBatView.setLayoutParams(blp);
        center.addView(afkBatView);

        final float[] holdProg = {0f};
        final ValueAnimator[] holdAnim = {null};
        final View unlockCapsule = new View(this) {
            private final Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint txtP = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            private final Path clipPath = new Path();
            {
                bgP.setColor(0xFF12151C);
                fillP.setColor(withAlpha(currentAccentColor, 200));
                strokeP.setStyle(Paint.Style.STROKE);
                strokeP.setStrokeWidth(dp(1.2f));
                strokeP.setColor(0xFF2B3140);
                txtP.setColor(0xFFF1F5F9);
                txtP.setTextSize(dp(12.5f));
                txtP.setTypeface(Typeface.DEFAULT_BOLD);
                txtP.setTextAlign(Paint.Align.CENTER);
            }
            @Override
            protected void onDraw(Canvas c) {
                float w = getWidth();
                float h = getHeight();
                float rad = h * 0.5f;
                r.set(dp(1), dp(1), w - dp(1), h - dp(1));
                c.drawRoundRect(r, rad, rad, bgP);
                if (holdProg[0] > 0.01f) {
                    c.save();
                    clipPath.reset();
                    clipPath.addRoundRect(r, rad, rad, Path.Direction.CW);
                    c.clipPath(clipPath);
                    c.drawRect(0f, 0f, w * holdProg[0], h, fillP);
                    c.restore();
                }
                c.drawRoundRect(r, rad, rad, strokeP);
                String lbl = holdProg[0] > 0.05f ? Lang.t(FloatingMonitorService.this, "Unlocking...", "Membuka...") : Lang.t(FloatingMonitorService.this, "Hold to unlock", "Tahan untuk buka");
                Paint.FontMetrics fm = txtP.getFontMetrics();
                float ty = h * 0.5f - (fm.ascent + fm.descent) * 0.5f;
                c.drawText(lbl, w * 0.5f, ty, txtP);
            }
            @Override
            protected void onDetachedFromWindow() {
                if (holdAnim[0] != null) {
                    try { holdAnim[0].cancel(); } catch (Throwable ignored) {}
                    holdAnim[0] = null;
                }
                try { animate().cancel(); } catch (Throwable ignored) {}
                super.onDetachedFromWindow();
            }
        };
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(236), dp(46));
        ulp.gravity = Gravity.CENTER_HORIZONTAL;
        unlockCapsule.setLayoutParams(ulp);

        unlockCapsule.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                wakeAfkDisplay.run();
                v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(100L).start();
                if (holdAnim[0] != null) holdAnim[0].cancel();
                holdAnim[0] = ValueAnimator.ofFloat(holdProg[0], 1f);
                holdAnim[0].setDuration(Math.max(150L, Math.round(900L * (1f - holdProg[0]))));
                holdAnim[0].setInterpolator(new LinearInterpolator());
                holdAnim[0].addUpdateListener(a -> {
                    holdProg[0] = (float) a.getAnimatedValue();
                    v.invalidate();
                    if (holdProg[0] >= 0.999f) {
                        if (holdAnim[0] != null) {
                            holdAnim[0].cancel();
                            holdAnim[0] = null;
                        }
                        HapticFeedback.tap(v);
                        closeAfkOverlay();
                    }
                });
                holdAnim[0].start();
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(MAC_SPRING).start();
                if (holdAnim[0] != null) holdAnim[0].cancel();
                holdAnim[0] = ValueAnimator.ofFloat(holdProg[0], 0f);
                holdAnim[0].setDuration(220L);
                holdAnim[0].setInterpolator(MAC_SPRING);
                holdAnim[0].addUpdateListener(a -> {
                    holdProg[0] = (float) a.getAnimatedValue();
                    v.invalidate();
                });
                holdAnim[0].start();
                return true;
            }
            return false;
        });
        center.addView(unlockCapsule);
        overlay.addView(center);

        final int[][] shiftSteps = {{0, 0}, {6, -4}, {-5, 5}, {4, 6}, {-6, -3}};
        final int[] shiftIdx = {0};
        if (afkPixelShiftRunnable != null) handler.removeCallbacks(afkPixelShiftRunnable);
        afkPixelShiftRunnable = new Runnable() {
            @Override
            public void run() {
                if (afkOverlayView != overlay) return;
                shiftIdx[0] = (shiftIdx[0] + 1) % shiftSteps.length;
                center.animate()
                    .translationX(dp(shiftSteps[shiftIdx[0]][0]))
                    .translationY(dp(shiftSteps[shiftIdx[0]][1]))
                    .setDuration(600L)
                    .setInterpolator(MAC_SPRING)
                    .start();
                handler.postDelayed(this, 60_000L);
            }
        };

        afkOverlayView = overlay;
        try {
            windowManager.addView(afkOverlayView, afkParams);
            overlay.animate().alpha(1f).setDuration(220L).start();
            handler.postDelayed(afkPixelShiftRunnable, 60_000L);
        } catch (Throwable ignored) {
            afkOverlayView = null;
            afkClockView = null;
            afkBatView = null;
        }
    }

    private void removeScreenshotFlashOverlay() {
        View fv = screenshotFlashView;
        screenshotFlashView = null;
        if (fv != null) {
            try { fv.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && fv.isAttachedToWindow()) windowManager.removeView(fv); } catch (Throwable ignored) {}
        }
    }

    private void removeAfkOverlayImmediate() {
        if (afkDimBackRunnable != null) {
            handler.removeCallbacks(afkDimBackRunnable);
            afkDimBackRunnable = null;
        }
        if (afkPixelShiftRunnable != null) {
            handler.removeCallbacks(afkPixelShiftRunnable);
            afkPixelShiftRunnable = null;
        }
        View ov = afkOverlayView;
        afkOverlayView = null;
        afkClockView = null;
        afkBatView = null;
        if (ov != null) {
            try { ov.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && ov.isAttachedToWindow()) windowManager.removeView(ov); } catch (Throwable ignored) {}
        }
        View closingOv = closingAfkOverlayView;
        closingAfkOverlayView = null;
        if (closingOv != null && closingOv != ov) {
            try { closingOv.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && closingOv.isAttachedToWindow()) windowManager.removeView(closingOv); } catch (Throwable ignored) {}
        }
    }

    private void clearSidebarPanelRefs() {
        if (modeIndicatorAnim != null) {
            try { modeIndicatorAnim.cancel(); } catch (Throwable ignored) {}
            modeIndicatorAnim = null;
        }
        if (accentTransitionAnim != null) {
            try { accentTransitionAnim.cancel(); } catch (Throwable ignored) {}
            accentTransitionAnim = null;
        }
        sidebarScrimView = null;
        bladeRoot = null;
        floatingAppRail = null;
        telemetryView = null;
        sbBatPill = null;
        sbPingPill = null;
        sbBrightSeek = null;
        rotaryWheel = null;
        brightnessPopup = null;
        appTrayPopup = null;
        activeAudioPicker = null;
        modeTrack = null;
        modeIndicator = null;
        modeIndicatorBg = null;
        sbModeSmart = null;
        sbModeEco = null;
        sbModeBal = null;
        sbModeTurbo = null;
        sbBrightAutoBtn = null;
        sbBrightLockIcon = null;
        appSearchBar = null;
        appTrayTitle = null;
        appTrayAddBtn = null;
        appSearchInput = null;
    }

    private void closeAfkOverlay() {
        if (afkDimBackRunnable != null) {
            handler.removeCallbacks(afkDimBackRunnable);
            afkDimBackRunnable = null;
        }
        if (afkPixelShiftRunnable != null) {
            handler.removeCallbacks(afkPixelShiftRunnable);
            afkPixelShiftRunnable = null;
        }
        if (afkOverlayView == null) return;
        final View ov = afkOverlayView;
        afkOverlayView = null;
        afkClockView = null;
        afkBatView = null;
        closingAfkOverlayView = ov;
        ov.animate().cancel();
        ov.animate().alpha(0f).setDuration(160L).withEndAction(() -> {
            if (closingAfkOverlayView == ov) closingAfkOverlayView = null;
            try { if (windowManager != null && ov.isAttachedToWindow()) windowManager.removeView(ov); } catch (Throwable ignored) {}
        }).start();
    }

    private void removeSidebarAll() {
        if (sidebarReopenRunnable != null) {
            handler.removeCallbacks(sidebarReopenRunnable);
            sidebarReopenRunnable = null;
        }
        removeAfkOverlayImmediate();
        removeScreenshotFlashOverlay();
        removeMacWindowBar();
        View scrim = sidebarScrimView;
        clearSidebarPanelRefs();
        unregisterBrightnessObserver();
        sidebarOpen = false;
        if (scrim != null) {
            try { scrim.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && scrim.isAttachedToWindow()) windowManager.removeView(scrim); } catch (Throwable ignored) {}
        }
        View closingScrim = closingSidebarScrimView;
        View closingBlade = closingSidebarBladeView;
        closingSidebarScrimView = null;
        closingSidebarBladeView = null;
        if (closingBlade != null) {
            try { closingBlade.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (closingScrim != null && closingScrim != scrim) {
            try { closingScrim.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && closingScrim.isAttachedToWindow()) windowManager.removeView(closingScrim); } catch (Throwable ignored) {}
        }
        View eh = edgeHandleView;
        View ehp = edgeHandlePill;
        edgeHandleView = null;
        edgeHandlePill = null;
        if (ehp != null) {
            try { ehp.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (eh != null) {
            try { eh.animate().cancel(); } catch (Throwable ignored) {}
            try { if (windowManager != null && eh.isAttachedToWindow()) windowManager.removeView(eh); } catch (Throwable ignored) {}
        }
        sSidebarActive = false;
        ProfileState.syncAllSurfaces(this);
        updateFpsTrackingState();
    }

    private int tempColor(int temp) {
        if (temp >= 52) return 0xFFF87171;
        if (temp >= 43) return COL_WARN_AMBER;
        return Color.WHITE;
    }

    private void scheduleTelemetryTick() {
        if (bgHandler == null) return;
        telemetryTickRunnable = new Runnable() {
            @Override
            public void run() {
                if (winBarView != null && activeFloatingPkg != null && !activeFloatingPkg.isEmpty()
                    && (System.currentTimeMillis() - winBarShownAtMs) > 2500L) {
                    String fgNow = com.ilmi.termon.core.GameDetector.getForegroundPackage(FloatingMonitorService.this);
                    if (fgNow != null && !fgNow.isEmpty()
                        && !fgNow.equals(activeFloatingPkg)
                        && !fgNow.equals(getPackageName())) {
                        handler.post(FloatingMonitorService.this::removeMacWindowBar);
                    }
                }
                String curFgAny = com.ilmi.termon.core.GameDetector.getForegroundPackage(FloatingMonitorService.this);
                if (fpsStabilityOn) {
                    int fasCpu = ThermalMap.cpuTemp();
                    if (fasCpu <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        fasCpu = AntiFpsDropEngine.readCpuTempViaShizuku();
                    }
                    AntiFpsDropEngine.applyFrameAwareTick(FloatingMonitorService.this, curFgAny, currentFps, currentFpsLow1, fasCpu);
                }
                if (curFgAny != null && !curFgAny.isEmpty()) {
                    String lowFg = curFgAny.toLowerCase(Locale.US);
                    boolean isTransientSys = curFgAny.equals(getPackageName())
                        || sidebarOpen
                        || appTrayOpen
                        || (activeFloatingPkg != null && !activeFloatingPkg.isEmpty())
                        || lowFg.contains("systemui")
                        || lowFg.contains("inputmethod")
                        || lowFg.contains("keyboard")
                        || lowFg.contains("permissioncontroller")
                        || lowFg.contains("packageinstaller")
                        || lowFg.contains("incallui")
                        || lowFg.contains("telecom")
                        || lowFg.startsWith("com.transsion.")
                        || lowFg.startsWith("com.mediatek.")
                        || lowFg.startsWith("com.miui.")
                        || lowFg.startsWith("com.coloros.")
                        || lowFg.startsWith("com.oplus.")
                        || lowFg.startsWith("com.vivo.")
                        || lowFg.startsWith("com.samsung.android.")
                        || lowFg.startsWith("com.google.android.ext.")
                        || lowFg.equals("com.android.shell")
                        || lowFg.startsWith("moe.shizuku.")
                        || lowFg.equals("android")
                        || lowFg.equals("com.google.android.gms");
                    if (!isTransientSys && !lowFg.contains("launcher") && !lowFg.contains("trebuchet") && !lowFg.contains("home") && !curFgAny.equals(lastShieldedFgPkg)) {
                        lastShieldedFgPkg = curFgAny;
                        AntiFpsDropEngine.onActiveAppOpened(FloatingMonitorService.this, curFgAny);
                    }
                    if (com.ilmi.termon.core.GameDetector.isGamePackage(FloatingMonitorService.this, curFgAny)) {
                        bannerNonGameTicks = 0;
                        if (!curFgAny.equals(lastGameBannerPkg)) {
                            lastGameBannerPkg = curFgAny;
                            sessionStartMs = android.os.SystemClock.uptimeMillis();
                            sessionFpsSum = 0L;
                            sessionFpsCount = 0;
                            sessionMinLow1 = 0;
                            sessionPeakCpu = 0;
                            sessionPeakBat = 0;
                            sessionStartBatPct = -1;
                            sessionLastBatPct = -1;
                            final String gPkg = curFgAny;
                            int gMode = com.ilmi.termon.core.ShizukuBridge.getSavedGameMode(FloatingMonitorService.this, gPkg);
                            if (gMode >= 0) {
                                ProfileState.setSmartModeEnabled(FloatingMonitorService.this, gMode == 0);
                                int mVal = gMode == 1 ? ProfileState.MODE_COOL : (gMode == 3 ? ProfileState.MODE_TURBO : ProfileState.MODE_BALANCED);
                                ProfileState.setMode(FloatingMonitorService.this, mVal);
                                ProfileState.setGamingBoostEnabled(FloatingMonitorService.this, gMode == 3);
                                ProfileState.syncAllSurfaces(FloatingMonitorService.this);
                                if (isRooted) {
                                    if (gMode == 3) { GovernorEngine.gaming(); com.ilmi.termon.core.GPUManager.gaming(); }
                                    else if (gMode == 1) { GovernorEngine.cool(); com.ilmi.termon.core.GPUManager.cool(); }
                                    else { GovernorEngine.balanced(); com.ilmi.termon.core.GPUManager.balanced(); }
                                } else if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                                    com.ilmi.termon.core.ShizukuBridge.applyTurboShizuku(gMode == 3, "");
                                }
                            }
                            int savedDisp = com.ilmi.termon.core.ShizukuBridge.getSavedGameDisplayMode(FloatingMonitorService.this, gPkg);
                            SharedPreferences transSbSp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
                            boolean r43 = transSbSp.getBoolean("ratio43_active", false);
                            boolean wantsSpecialDisp = savedDisp != com.ilmi.termon.core.ShizukuBridge.DISPLAY_MODE_NORMAL;
                            if (wantsSpecialDisp && !r43) {
                                com.ilmi.termon.core.ShizukuBridge.applyDisplayMode(FloatingMonitorService.this, savedDisp);
                            } else if (!wantsSpecialDisp && r43) {
                                boolean resetOk = com.ilmi.termon.core.ShizukuBridge.applyDisplayMode(FloatingMonitorService.this, com.ilmi.termon.core.ShizukuBridge.DISPLAY_MODE_NORMAL);
                                if (resetOk) {
                                    transSbSp.edit().putBoolean("res_downscaled", false).apply();
                                    resDownscaled = false;
                                }
                            }
                            final int bgCpuPct = AntiFpsDropEngine.readCpuUsagePercent();
                            final long[] bgRam = AntiFpsDropEngine.readRamInfo(FloatingMonitorService.this);
                            final int bgRamPct = (int) bgRam[2];
                            long nowBannerMs = android.os.SystemClock.uptimeMillis();
                            boolean samePkgRecent = gPkg.equals(lastGameBannerShownPkg) && (nowBannerMs - lastGameBannerShownMs) < 600_000L;
                            if (!samePkgRecent && !sidebarOpen && !appTrayOpen) {
                                lastGameBannerShownPkg = gPkg;
                                lastGameBannerShownMs = nowBannerMs;
                                handler.post(() -> showCyberGameLaunchBanner(gPkg, bgCpuPct, bgRamPct));
                            }

                        }
                    } else if (!isTransientSys) {
                        bannerNonGameTicks++;
                        boolean isHomeOrTermon = curFgAny.equals(getPackageName())
                            || lowFg.contains("launcher")
                            || lowFg.contains("trebuchet")
                            || lowFg.contains("home");
                        if ((isHomeOrTermon || bannerNonGameTicks >= 2)
                                && !com.ilmi.termon.core.ShizukuBridge.isWithinDisplayGraceWindow(FloatingMonitorService.this)) {
                            SharedPreferences exitSbSp = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE);
                            if (exitSbSp.getBoolean("ratio43_active", false)) {
                                com.ilmi.termon.core.ShizukuBridge.applyDisplayMode(FloatingMonitorService.this, com.ilmi.termon.core.ShizukuBridge.DISPLAY_MODE_NORMAL);
                            }
                            if (exitSbSp.getBoolean("res_downscaled", false)) {
                                com.ilmi.termon.core.ShizukuBridge.applySafeResolutionDownscale(getApplicationContext(), false);
                                resDownscaled = exitSbSp.getBoolean("res_downscaled", false);
                            }
                        }
                        if (bannerNonGameTicks >= 10) {
                            boolean hadBgFrozen = bgFrozen || getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("bg_frozen", false);
                            if (hadBgFrozen) {
                                final Context appCtx = getApplicationContext();
                                boolean unfrozen = false;
                                try {
                                    unfrozen = com.ilmi.termon.core.ShizukuBridge.applyBackgroundFreezeAndAntiStutter(appCtx, false, null);
                                } catch (Throwable ignored) {}
                                if (unfrozen) {
                                    bgFrozen = false;
                                }
                                try {
                                    AntiFpsDropEngine.restoreAfterGameExit(appCtx);
                                } catch (Throwable ignored) {}
                            }
                            if (!lastGameBannerPkg.isEmpty()) {
                                final String endedPkg = lastGameBannerPkg;
                                lastGameBannerPkg = "";
                                com.ilmi.termon.core.ShizukuBridge.applyDisplayMode(FloatingMonitorService.this, com.ilmi.termon.core.ShizukuBridge.DISPLAY_MODE_NORMAL);
                                if (!hadBgFrozen) {
                                    try {
                                        AntiFpsDropEngine.restoreAfterGameExit(getApplicationContext());
                                    } catch (Throwable ignored) {}
                                }
                                final long durMs = sessionStartMs > 0L ? (android.os.SystemClock.uptimeMillis() - sessionStartMs) : 0L;
                                if (durMs >= 20_000L && windowManager != null) {
                                    final int fAvg = sessionFpsCount > 0 ? Math.round((float) sessionFpsSum / (float) sessionFpsCount) : 0;
                                    final int fLow = sessionMinLow1;
                                    final int fCpu = sessionPeakCpu;
                                    final int fBat = sessionPeakBat;
                                    final int fBatDelta = (sessionStartBatPct >= 0 && sessionLastBatPct >= 0) ? (sessionStartBatPct - sessionLastBatPct) : 0;
                                    handler.post(() -> {
                                        if (serviceDestroyed || windowManager == null) return;
                                        if (gameSessionSummary == null) {
                                            gameSessionSummary = new GameSessionSummaryOverlay(FloatingMonitorService.this, windowManager, handler);
                                        }
                                        gameSessionSummary.show(endedPkg, durMs, fAvg, fLow, fCpu, fBat, fBatDelta, overlayType());
                                    });
                                }
                                sessionStartMs = 0L;
                            }
                        }
                        AntiFpsDropEngine.applyAppLaunchBoost(FloatingMonitorService.this, curFgAny);
                        com.ilmi.termon.core.DailyPerfEngine.applyPerAppRefreshIfConfigured(FloatingMonitorService.this, curFgAny);
                    }
                }
                com.ilmi.termon.core.ShizukuBridge.pingAndRecover();
                boolean isScrNow = true;
                try {
                    android.os.PowerManager pmgr = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                    if (pmgr != null) isScrNow = pmgr.isInteractive();
                } catch (Throwable ignored) {}
                com.ilmi.termon.core.DailyPerfEngine.checkSmartRamAndAntiFc(FloatingMonitorService.this, curFgAny, isScrNow);
                Intent batIntent = null;
                boolean screenIdle = !isScrNow && afkOverlayView == null;
                try {
                    batIntent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                    if (batIntent != null) {
                        int bgLv = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                        int bgSc = batIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                        int bgPct = (bgLv >= 0 && bgSc > 0) ? Math.round((bgLv * 100f) / bgSc) : -1;
                        int bgTenth = batIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                        int bgBatC = bgTenth > 0 ? (bgTenth / 10) : NativeBridge.readBatteryTemp();
                        int bgSt = batIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                        boolean bgChg = bgSt == BatteryManager.BATTERY_STATUS_CHARGING || bgSt == BatteryManager.BATTERY_STATUS_FULL;
                        int bgCpuC = ThermalMap.cpuTemp();
                        boolean inGameNow = isScrNow && ((curFgAny != null && com.ilmi.termon.core.GameDetector.isGamePackage(FloatingMonitorService.this, curFgAny)) || (!lastGameBannerPkg.isEmpty() && bannerNonGameTicks < 6));
                        if (inGameNow && !lastGameBannerPkg.isEmpty()) {
                            if (sessionStartBatPct < 0 && bgPct >= 0) sessionStartBatPct = bgPct;
                            if (bgPct >= 0) sessionLastBatPct = bgPct;
                            if (bgCpuC > sessionPeakCpu) sessionPeakCpu = bgCpuC;
                            if (bgBatC > sessionPeakBat) sessionPeakBat = bgBatC;
                            if (currentFps > 0) {
                                sessionFpsSum += currentFps;
                                sessionFpsCount++;
                            }
                            if (currentFpsLow1 > 0 && (sessionMinLow1 == 0 || currentFpsLow1 < sessionMinLow1)) {
                                sessionMinLow1 = currentFpsLow1;
                            }
                        }
                        com.ilmi.termon.core.DailyPerfEngine.checkChargingAndThermalGuard(
                            FloatingMonitorService.this, bgPct, bgBatC, bgChg, bgCpuC, inGameNow);
                    }
                } catch (Throwable ignored) {}
                boolean activeUi = (isScrNow && (wantHud || sidebarOpen)) || afkOverlayView != null;
                if (activeUi) {
                    int kFps = readKernelFpsIfRoot(curFgAny);
                    if (kFps > 0) currentFps = kFps;
                    final int fps = currentFps;
                    int cTemp = ThermalMap.cpuTemp();
                    if (cTemp <= 0) {
                        try { cTemp = NativeBridge.readCPUTemp(); } catch (Throwable ignored) {}
                    }
                    if (cTemp <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        cTemp = AntiFpsDropEngine.readCpuTempViaShizuku();
                    }
                    final int cpu = cTemp > 0 ? cTemp : 0;
                    if (cpu > 0) maybeNotifyThermalAlert(cpu);
                    int gTemp = ThermalMap.gpuTemp();
                    if (gTemp <= 0) {
                        try { gTemp = NativeBridge.readGPUTemp(); } catch (Throwable ignored) {}
                    }
                    if (gTemp <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        gTemp = AntiFpsDropEngine.readGpuTempViaShizuku();
                    }
                    final int gpu = gTemp > 0 ? gTemp : 0;
                    int bat = NativeBridge.readBatteryTemp();
                    int batPct = -1;
                    Intent bi = batIntent != null ? batIntent : registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                    if (bi != null) {
                        if (bat <= 0) {
                            int tenth = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                            if (tenth > 0) bat = tenth / 10;
                        }
                        int lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                        int sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                        int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                        boolean isChg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                        if (lv >= 0 && sc > 0) {
                            batPct = Math.round((lv * 100f) / sc);
                            BatteryDrainTracker.recordSample(FloatingMonitorService.this, batPct, isChg);
                        }
                    }

                    final int fBat = bat;
                    final int fBatPct = batPct;
                    boolean needFreq = sidebarOpen || wantHud;
                    final int[] cpuF = needFreq ? AntiFpsDropEngine.readCpuFreqKhz() : new int[]{0, 0};
                    final int[] gpuF = needFreq ? AntiFpsDropEngine.readGpuFreqMhz() : new int[]{0, 0};
                    final int fCpuPct = needFreq ? AntiFpsDropEngine.readCpuUsagePercent() : -1;
                    final int fGpuPct = sidebarOpen ? AntiFpsDropEngine.readGpuUsagePercent(gpuF[0], gpuF[1]) : -1;
                    final long[] fRamInfo = sidebarOpen ? AntiFpsDropEngine.readRamInfo(FloatingMonitorService.this) : new long[]{0L, 0L, 0L};
                    final int fRam = (int) fRamInfo[2];

                    handler.post(() -> {
                        if (tvFps != null && hudView != null) {
                            boolean realNow = fpsIsKernelReal && fps > 0;
                            tvFps.setText(realNow ? String.valueOf(fps) : "--");
                            int fc = !realNow ? COL_TEXT_SEC : (fps >= 50 ? COL_ACCENT_ECO : (fps >= 30 ? COL_WARN_AMBER : 0xFFF87171));
                            tvFps.setTextColor(fc);
                            if (ivFps != null) ivFps.setColorFilter(0xD8FFFFFF);
                            if (!collapsed) {
                                if (tvCpu != null) {
                                    String cpuTxt = cpu > 0 ? (cpu + "°") : (fCpuPct > 0 ? (fCpuPct + "%") : "--");
                                    tvCpu.setText(cpuTxt);
                                    int cc = cpu > 0 ? tempColor(cpu) : (fCpuPct > 0 ? COL_ACCENT_BAL : COL_TEXT_SEC);
                                    tvCpu.setTextColor(cc);
                                    if (ivCpu != null) ivCpu.setColorFilter(0xD8FFFFFF);
                                }
                                if (tvGpu != null) {
                                    String gpuTxt = gpu > 0 ? (gpu + "°") : (gpuF[0] > 0 ? (gpuF[0] + "M") : "--");
                                    tvGpu.setText(gpuTxt);
                                    int gc = gpu > 0 ? tempColor(gpu) : (gpuF[0] > 0 ? COL_ACCENT_ECO : COL_TEXT_SEC);
                                    tvGpu.setTextColor(gc);
                                    if (ivGpu != null) ivGpu.setColorFilter(0xD8FFFFFF);
                                }
                                if (tvBat != null) {
                                    tvBat.setText(fBat > 0 ? (fBat + "°") : "--");
                                    int bc = fBat >= 42 ? 0xFFF87171 : (fBat >= 38 ? COL_WARN_AMBER : Color.WHITE);
                                    tvBat.setTextColor(bc);
                                    if (ivBat != null) ivBat.setColorFilter(0xD8FFFFFF);
                                }
                            }
                        }
                        if (sidebarOpen) {
                            if (sbBatPill != null) {
                                sbBatPill.setText((fBat > 0 ? fBat + "°C" : "--°C") + (fBatPct >= 0 ? " · " + fBatPct + "%" : ""));
                            }
                            if (telemetryView != null) {
                                telemetryView.pushSample(fps, fCpuPct, cpuF[0], cpuF[1], cpu, fGpuPct, gpuF[0], gpuF[1], gpu, fRam, fRamInfo[0], fRamInfo[1]);
                            }
                            syncBrightnessFromSystem(true);
                            if (ScreenRecordService.isRecording) {
                                syncWheelStates();
                            }
                        }
                        if (afkOverlayView != null) {
                            if (afkClockView != null) {
                                afkClockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
                            }
                            if (afkBatView != null && fBatPct >= 0) {
                                afkBatView.setText((fBatPct >= 0 ? fBatPct + "%" : "--%") + (fBat > 0 ? " · " + fBat + "°C" : ""));
                            }
                        }
                    });
                }
                int curSlot = activeModeSlot();
                if (curSlot == 0 && !screenIdle) {
                    long nowMs = SystemClock.elapsedRealtime();
                    int hotCpu = ThermalMap.cpuTemp();
                    if (hotCpu <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                        hotCpu = AntiFpsDropEngine.readCpuTempViaShizuku();
                    }
                    int hotBat = NativeBridge.readBatteryTemp();
                    boolean inGameSmart = !lastGameBannerPkg.isEmpty() && bannerNonGameTicks < 2;
                    int cpuHotLim = inGameSmart ? 68 : 54;
                    int batHotLim = inGameSmart ? 46 : 42;
                    int cpuCoolLim = inGameSmart ? 58 : 47;
                    int batCoolLim = inGameSmart ? 42 : 39;
                    boolean overHot = hotCpu >= cpuHotLim || hotBat >= batHotLim;
                    if (overHot && !smartThermalActive) {
                        smartThermalActive = true;
                        if (isRooted) {
                            try { GovernorEngine.cool(); } catch (Throwable ignored) {}
                        } else if (!inGameSmart && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(FloatingMonitorService.this))) {
                            try {
                                int curB = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, maxDeviceBrightness / 2);
                                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(20, Math.round(curB * 0.85f)));
                            } catch (Throwable ignored) {}
                        }
                    } else if (!overHot && smartThermalActive && hotCpu > 0 && hotCpu <= cpuCoolLim && hotBat <= batCoolLim) {
                        smartThermalActive = false;
                        if (isRooted) {
                            try { GovernorEngine.balanced(); } catch (Throwable ignored) {}
                        }
                    }
                    long[] rNow = AntiFpsDropEngine.readRamInfo(FloatingMonitorService.this);
                    if (rNow[2] >= 90L && (nowMs - lastSmartRamTrimMs) >= 180000L) {
                        lastSmartRamTrimMs = nowMs;
                        AntiFpsDropEngine.runQuickMemoryAndTrim(FloatingMonitorService.this, false);
                    }
                }
                boolean ecoSlow = curSlot == 1 || smartThermalActive;
                long nextDelay = screenIdle ? 30000L : (activeUi ? (ecoSlow ? 3500L : 2000L) : (fpsStabilityOn ? 5000L : 7000L));
                Handler h = bgHandler;
                if (!serviceDestroyed && h != null) h.postDelayed(this, nextDelay);
            }
        };
        postBg(telemetryTickRunnable);
    }

    @Override
    public void onDestroy() {
        try { VirtualPopupWindow.dismiss(); } catch (Throwable ignored) {}
        try { unregisterReceiver(surfaceSyncReceiver); } catch (Throwable ignored) {}
        try { unregisterReceiver(screenOnReceiver); } catch (Throwable ignored) {}
        final Context appCtx = getApplicationContext();
        boolean prefsFrozen = false;
        try { prefsFrozen = getSharedPreferences(SIDEBAR_PREFS, MODE_PRIVATE).getBoolean("bg_frozen", false); } catch (Throwable ignored) {}
        final boolean wasFrozen = bgFrozen || prefsFrozen;
        Thread svcCleanup = new Thread(() -> {
            try { com.ilmi.termon.core.ShizukuBridge.applyRatio43(appCtx, false); } catch (Throwable ignored) {}
            if (wasFrozen) {
                try { com.ilmi.termon.core.ShizukuBridge.applyBackgroundFreezeAndAntiStutter(appCtx, false, null); } catch (Throwable ignored) {}
            }
            try { AntiFpsDropEngine.restoreAfterGameExit(appCtx); } catch (Throwable ignored) {}
        }, "termon-svc-cleanup");
        svcCleanup.setDaemon(true);
        svcCleanup.start();
        fpsTrackingActive = false;
        serviceDestroyed = true;
        if (sidebarReopenRunnable != null) {
            handler.removeCallbacks(sidebarReopenRunnable);
            sidebarReopenRunnable = null;
        }
        handler.removeCallbacksAndMessages(null);
        Handler hBg = bgHandler;
        bgHandler = null;
        if (hBg != null) hBg.removeCallbacksAndMessages(null);
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
        }
        removeGameLaunchBanner();
        if (gameSessionSummary != null) gameSessionSummary.dismiss();
        removeHud();
        removeAfkOverlayImmediate();
        removeScreenshotFlashOverlay();
        removeSidebarAll();
        removeCrosshairOverlay();
        releaseAudioEq();
        removeVisualFilterOverlay();
        stopPingOverlay();
        removeEdgeGuardOverlays();
        try { removeMacWindowBar(); } catch (Throwable ignored) {}
        activeInstance = null;
        hudRunning = false;
        sidebarRunning = false;
        sSidebarActive = false;
        GamingTile.requestSync(this);
        ProfileState.syncAllSurfaces(this);
        try { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private class CrosshairView extends View {
        private final Paint outLineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mainLineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outDotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mainDotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int mode = 1;
        private int color = 0xFF00FF66;
        private float scale = 1.0f;

        CrosshairView(Context ctx) {
            super(ctx);
            outLineP.setColor(0xE0000000);
            outLineP.setStyle(Paint.Style.STROKE);
            outLineP.setStrokeCap(Paint.Cap.BUTT);
            mainLineP.setStyle(Paint.Style.STROKE);
            mainLineP.setStrokeCap(Paint.Cap.BUTT);
            outDotP.setColor(0xE0000000);
            outDotP.setStyle(Paint.Style.FILL);
            mainDotP.setStyle(Paint.Style.FILL);
            applyPaints();
        }

        void configure(int m, int c, float s) {
            mode = m;
            color = c;
            scale = s;
            applyPaints();
            invalidate();
        }

        private void applyPaints() {
            float stroke = Math.max(1.5f, dp(1.35f) * scale);
            mainLineP.setColor(color);
            mainLineP.setStrokeWidth(stroke);
            outLineP.setStrokeWidth(stroke + dp(1.4f));
            mainDotP.setColor(color);
        }

        private void drawArmedLine(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x1, y1, x2, y2, outLineP);
            c.drawLine(x1, y1, x2, y2, mainLineP);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float dotR = dp(1.85f) * scale;
            float gap = dp(3.0f) * scale;
            float arm = dp(8.8f) * scale;
            if (mode == 1) {
                c.drawCircle(cx, cy, dotR + dp(0.95f), outDotP);
                c.drawCircle(cx, cy, dotR, mainDotP);
            } else if (mode == 2) {
                drawArmedLine(c, cx - arm, cy, cx - gap, cy);
                drawArmedLine(c, cx + gap, cy, cx + arm, cy);
                drawArmedLine(c, cx, cy - arm, cx, cy - gap);
                drawArmedLine(c, cx, cy + gap, cx, cy + arm);
            } else if (mode == 3) {
                drawArmedLine(c, cx - arm, cy, cx - gap, cy);
                drawArmedLine(c, cx + gap, cy, cx + arm, cy);
                drawArmedLine(c, cx, cy + gap, cx, cy + arm);
                c.drawCircle(cx, cy, dotR * 0.78f + dp(0.8f), outDotP);
                c.drawCircle(cx, cy, dotR * 0.78f, mainDotP);
            } else if (mode == 4) {
                drawArmedLine(c, cx - arm, cy, cx - gap, cy);
                drawArmedLine(c, cx + gap, cy, cx + arm, cy);
                drawArmedLine(c, cx, cy - arm, cx, cy - gap);
                drawArmedLine(c, cx, cy + gap, cx, cy + arm);
                c.drawCircle(cx, cy, dotR * 0.80f + dp(0.8f), outDotP);
                c.drawCircle(cx, cy, dotR * 0.80f, mainDotP);
            } else if (mode == 5) {
                float r = dp(8.0f) * scale;
                float tick = dp(3.2f) * scale;
                c.drawCircle(cx, cy, r, outLineP);
                c.drawCircle(cx, cy, r, mainLineP);
                drawArmedLine(c, cx - r - tick, cy, cx - r + dp(0.8f), cy);
                drawArmedLine(c, cx + r - dp(0.8f), cy, cx + r + tick, cy);
                drawArmedLine(c, cx, cy - r - tick, cx, cy - r + dp(0.8f));
                drawArmedLine(c, cx, cy + r - dp(0.8f), cx, cy + r + tick);
                c.drawCircle(cx, cy, dotR * 0.72f + dp(0.7f), outDotP);
                c.drawCircle(cx, cy, dotR * 0.72f, mainDotP);
            }
        }
    }

    private class ChevronIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean pointRight = false;

        ChevronIconView(Context ctx) {
            super(ctx);
            paint.setColor(0xB3FFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setPointRight(boolean right) {
            pointRight = right;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float halfW = dp(2.2f);
            float halfH = dp(3.6f);
            path.reset();
            if (pointRight) {
                path.moveTo(cx - halfW, cy - halfH);
                path.lineTo(cx + halfW, cy);
                path.lineTo(cx - halfW, cy + halfH);
            } else {
                path.moveTo(cx + halfW, cy - halfH);
                path.lineTo(cx - halfW, cy);
                path.lineTo(cx + halfW, cy + halfH);
            }
            canvas.drawPath(path, paint);
        }
    }

    private class ChamferedPopupContainer extends LinearLayout {
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cornerP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path boxPath = new Path();
        private int accent = COL_ACCENT_BAL;

        ChamferedPopupContainer(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            fillP.setColor(0xF80B0D14);
            fillP.setStyle(Paint.Style.FILL);
            rimP.setStyle(Paint.Style.STROKE);
            rimP.setStrokeWidth(dp(1.1f));
            cornerP.setStyle(Paint.Style.STROKE);
            cornerP.setStrokeWidth(dp(1.8f));
            cornerP.setStrokeCap(Paint.Cap.SQUARE);
        }

        void setAccentColor(int col) {
            accent = col;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float m = dp(1);
            float c = dp(12);
            boxPath.reset();
            boxPath.moveTo(m + c, m);
            boxPath.lineTo(w - m - c, m);
            boxPath.lineTo(w - m, m + c);
            boxPath.lineTo(w - m, h - m - c);
            boxPath.lineTo(w - m - c, h - m);
            boxPath.lineTo(m + c, h - m);
            boxPath.lineTo(m, h - m - c);
            boxPath.lineTo(m, m + c);
            boxPath.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float m = dp(1);
            float c = dp(12);
            canvas.drawPath(boxPath, fillP);
            rimP.setColor(withAlpha(accent, 90));
            canvas.drawPath(boxPath, rimP);
            cornerP.setColor(withAlpha(accent, 215));
            canvas.drawLine(m, m + c, m + c, m, cornerP);
            canvas.drawLine(w - m - c, m, w - m, m + c, cornerP);
            canvas.drawLine(m, h - m - c, m + c, h - m, cornerP);
            canvas.drawLine(w - m - c, h - m, w - m, h - m - c, cornerP);
        }
    }

    private class ChamferedRailContainer extends LinearLayout {
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path railPath = new Path();
        private int accent = COL_ACCENT_BAL;

        ChamferedRailContainer(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            fillP.setColor(0xF40B0D14);
            fillP.setStyle(Paint.Style.FILL);
            rimP.setStyle(Paint.Style.STROKE);
            rimP.setStrokeWidth(dp(1.1f));
        }

        void setAccentColor(int col) {
            accent = col;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float m = dp(1);
            float c = dp(9);
            railPath.reset();
            railPath.moveTo(m + c, m);
            railPath.lineTo(w - m - c, m);
            railPath.lineTo(w - m, m + c);
            railPath.lineTo(w - m, h - m - c);
            railPath.lineTo(w - m - c, h - m);
            railPath.lineTo(m + c, h - m);
            railPath.lineTo(m, h - m - c);
            railPath.lineTo(m, m + c);
            railPath.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (getWidth() <= 0 || getHeight() <= 0) return;
            canvas.drawPath(railPath, fillP);
            rimP.setColor(withAlpha(accent, 98));
            canvas.drawPath(railPath, rimP);
        }
    }

    private class BeveledBladeContainer extends FrameLayout {
        private final boolean rightEdge;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint topWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chamferPath = new Path();
        private int accent = COL_ACCENT_BAL;

        BeveledBladeContainer(Context ctx, boolean rightEdge) {
            super(ctx);
            this.rightEdge = rightEdge;
            setWillNotDraw(false);

            bgPaint.setColor(0xF80B0D14);
            bgPaint.setStyle(Paint.Style.FILL);

            topWashPaint.setStyle(Paint.Style.FILL);
            topWashPaint.setColorFilter(new PorterDuffColorFilter(withAlpha(accent, 255), PorterDuff.Mode.SRC_IN));

            int tileStep = Math.max(4, dp(14));
            Bitmap dotTile = Bitmap.createBitmap(tileStep, tileStep, Bitmap.Config.ARGB_8888);
            Canvas tileCanvas = new Canvas(dotTile);
            Paint tileDotP = new Paint(Paint.ANTI_ALIAS_FLAG);
            tileDotP.setColor(0x0EFFFFFF);
            tileDotP.setStyle(Paint.Style.FILL);
            tileCanvas.drawCircle(tileStep * 0.5f, tileStep * 0.5f, Math.max(1f, dp(0.75f)), tileDotP);
            dotPaint.setShader(new BitmapShader(dotTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));

            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(dp(1.1f));

            bracketPaint.setStyle(Paint.Style.STROKE);
            bracketPaint.setStrokeWidth(dp(1.8f));
            bracketPaint.setStrokeCap(Paint.Cap.SQUARE);
            bracketPaint.setStrokeJoin(Paint.Join.MITER);
        }

        void setAccentColor(int col) {
            if (accent == col) return;
            accent = col;
            topWashPaint.setColorFilter(new PorterDuffColorFilter(withAlpha(accent, 255), PorterDuff.Mode.SRC_IN));
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float m = dp(1);
            float c = dp(13);
            chamferPath.reset();
            chamferPath.moveTo(m + c, m);
            chamferPath.lineTo(w - m - c, m);
            chamferPath.lineTo(w - m, m + c);
            chamferPath.lineTo(w - m, h - m - c);
            chamferPath.lineTo(w - m - c, h - m);
            chamferPath.lineTo(m + c, h - m);
            chamferPath.lineTo(m, h - m - c);
            chamferPath.lineTo(m, m + c);
            chamferPath.close();
            if (w > 0 && h > 0) {
                topWashPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, Math.min(h * 0.22f, dp(90)),
                    new int[]{0x0EFFFFFF, Color.TRANSPARENT},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float m = dp(1);
            float c = dp(13);
            float leg = dp(6);

            canvas.drawPath(chamferPath, bgPaint);

            canvas.save();
            canvas.clipPath(chamferPath);
            canvas.drawRect(0f, 0f, w, Math.min(h * 0.36f, dp(150)), topWashPaint);
            canvas.drawRect(0f, 0f, w, h, dotPaint);
            canvas.restore();

            rimPaint.setColor(0x1CFFFFFF);
            canvas.drawPath(chamferPath, rimPaint);
            bracketPaint.setColor(withAlpha(accent, 210));
            canvas.drawLine(m, m + c + leg, m, m + c, bracketPaint);
            canvas.drawLine(m, m + c, m + c, m, bracketPaint);
            canvas.drawLine(m + c, m, m + c + leg, m, bracketPaint);
            canvas.drawLine(w - m - c - leg, m, w - m - c, m, bracketPaint);
            canvas.drawLine(w - m - c, m, w - m, m + c, bracketPaint);
            canvas.drawLine(w - m, m + c, w - m, m + c + leg, bracketPaint);
            canvas.drawLine(m, h - m - c - leg, m, h - m - c, bracketPaint);
            canvas.drawLine(m, h - m - c, m + c, h - m, bracketPaint);
            canvas.drawLine(m + c, h - m, m + c + leg, h - m, bracketPaint);
            canvas.drawLine(w - m - c - leg, h - m, w - m - c, h - m, bracketPaint);
            canvas.drawLine(w - m - c, h - m, w - m, h - m - c, bracketPaint);
            canvas.drawLine(w - m, h - m - c, w - m, h - m - c - leg, bracketPaint);
        }
    }

    private class TelemetryStripView extends View {
        private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint divPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint eqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textFps = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textVal = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint segPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF boxRect = new RectF();

        private final int[] fpsHist = new int[14];
        private int accentColor = COL_ACCENT_BAL;
        private int displayFps = 0;
        private float cpuRatio = 0.35f, targetCpu = 0.35f;
        private float gpuRatio = 0.30f, targetGpu = 0.30f;
        private float ramRatio = 0.55f, targetRam = 0.55f;
        private float animCpuPct = -1f, targetCpuPct = -1f;
        private float animGpuPct = -1f, targetGpuPct = -1f;
        private float animRamPct = 0f, targetRamPct = 0f;
        private String cpuExtra = "";
        private String gpuExtra = "";
        private long ramUsedMb = 0L, ramTotalMb = 0L;
        private ValueAnimator lerpAnim;

        TelemetryStripView(Context ctx) {
            super(ctx);
            cardPaint.setColor(COL_SURFACE);
            cardPaint.setStyle(Paint.Style.FILL);

            strokePaint.setColor(0x22FFFFFF);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(dp(1));

            divPaint.setColor(0x1CFFFFFF);
            divPaint.setStrokeWidth(dp(1));

            eqPaint.setStyle(Paint.Style.FILL);
            dotPaint.setStyle(Paint.Style.FILL);

            textFps.setTypeface(Typeface.MONOSPACE);
            textFps.setFakeBoldText(true);
            textFps.setTextSize(dp(25));

            textLabel.setColor(COL_TEXT_SEC);
            textLabel.setTypeface(Typeface.DEFAULT_BOLD);
            textLabel.setTextSize(dp(8.4f));

            textVal.setColor(COL_TEXT_PRI);
            textVal.setTypeface(Typeface.MONOSPACE);
            textVal.setFakeBoldText(true);
            textVal.setTextSize(dp(9f));

            segPaint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < fpsHist.length; i++) fpsHist[i] = 0;
        }

        void setAccentColor(int col) {
            accentColor = col;
            invalidate();
        }

        void setRamImmediate(int ramPct) {
            targetRamPct = ramPct;
            targetRam = Math.max(0.08f, Math.min(1f, ramPct / 100f));
            animateToTargets();
        }

        void pushSample(int fps, int cpuPct, int cpuCurKhz, int cpuMaxKhz, int cpuTemp, int gpuPct, int gpuCurMhz, int gpuMaxMhz, int gpuTemp, int ramPct, long usedMb, long totalMb) {
            int honestFps = (fpsIsKernelReal && fps > 0) ? fps : 0;
            displayFps = honestFps;
            System.arraycopy(fpsHist, 1, fpsHist, 0, fpsHist.length - 1);
            fpsHist[fpsHist.length - 1] = honestFps;

            targetCpuPct = cpuPct;
            targetGpuPct = gpuPct;
            targetRamPct = ramPct;
            ramUsedMb = usedMb;
            ramTotalMb = totalMb;

            if (cpuPct >= 0) {
                targetCpu = Math.max(0.05f, Math.min(1f, cpuPct / 100f));
            } else if (cpuMaxKhz > 0) {
                targetCpu = Math.max(0.08f, Math.min(1f, (float) cpuCurKhz / cpuMaxKhz));
            } else if (cpuTemp > 0) {
                targetCpu = Math.max(0.15f, Math.min(1f, cpuTemp / 80f));
            } else {
                targetCpu = 0f;
            }

            if (gpuPct >= 0) {
                targetGpu = Math.max(0.05f, Math.min(1f, gpuPct / 100f));
            } else if (gpuMaxMhz > 0) {
                targetGpu = Math.max(0.08f, Math.min(1f, (float) gpuCurMhz / gpuMaxMhz));
            } else if (gpuTemp > 0) {
                targetGpu = Math.max(0.15f, Math.min(1f, gpuTemp / 80f));
            } else {
                targetGpu = 0f;
            }

            targetRam = ramPct > 0 ? Math.max(0.08f, Math.min(1f, ramPct / 100f)) : 0f;

            if (cpuTemp > 0) {
                cpuExtra = cpuTemp + "°C";
            } else if (cpuCurKhz >= 1000000) {
                cpuExtra = String.format(Locale.US, "%.1fG", cpuCurKhz / 1000000f);
            } else if (cpuCurKhz > 0) {
                cpuExtra = (cpuCurKhz / 1000) + "M";
            } else {
                cpuExtra = "";
            }

            if (gpuTemp > 0) {
                gpuExtra = gpuTemp + "°C";
            } else if (gpuCurMhz > 0) {
                gpuExtra = gpuCurMhz + "M";
            } else {
                gpuExtra = "";
            }

            if (animCpuPct < 0f && targetCpuPct >= 0f) animCpuPct = targetCpuPct;
            if (animGpuPct < 0f && targetGpuPct >= 0f) animGpuPct = targetGpuPct;
            if (animRamPct <= 0f && targetRamPct > 0f) animRamPct = targetRamPct;

            animateToTargets();
        }

        private void animateToTargets() {
            final float sCpu = cpuRatio;
            final float sGpu = gpuRatio;
            final float sRam = ramRatio;
            final float sCpuP = animCpuPct;
            final float sGpuP = animGpuPct;
            final float sRamP = animRamPct;
            if (lerpAnim != null) lerpAnim.cancel();
            lerpAnim = ValueAnimator.ofFloat(0f, 1f);
            lerpAnim.setDuration(380L);
            lerpAnim.setInterpolator(new DecelerateInterpolator(1.6f));
            lerpAnim.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                cpuRatio = sCpu + (targetCpu - sCpu) * f;
                gpuRatio = sGpu + (targetGpu - sGpu) * f;
                ramRatio = sRam + (targetRam - sRam) * f;
                if (targetCpuPct >= 0f) animCpuPct = sCpuP + (targetCpuPct - sCpuP) * f;
                else animCpuPct = -1f;
                if (targetGpuPct >= 0f) animGpuPct = sGpuP + (targetGpuPct - sGpuP) * f;
                else animGpuPct = -1f;
                animRamPct = sRamP + (targetRamPct - sRamP) * f;
                invalidate();
            });
            lerpAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (lerpAnim != null) {
                lerpAnim.cancel();
                lerpAnim = null;
            }
            super.onDetachedFromWindow();
        }

        private void drawMeterRow(Canvas canvas, float x, float y, float rw, String label, String val, float ratio, int color) {
            dotPaint.setColor(color);
            canvas.drawCircle(x + dp(2.2f), y - dp(2.8f), dp(2.1f), dotPaint);
            textLabel.setTextAlign(Paint.Align.LEFT);
            textVal.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(label, x + dp(7), y, textLabel);
            canvas.drawText(val, x + rw, y, textVal);

            int segs = 10;
            float gap = dp(2f);
            float barTop = y + dp(3.8f);
            float barH = dp(4.6f);
            float segW = (rw - gap * (segs - 1)) / segs;
            float lit = ratio * segs;

            for (int i = 0; i < segs; i++) {
                float sx = x + i * (segW + gap);
                boxRect.set(sx, barTop, sx + segW, barTop + barH);
                if (i + 1 <= lit) {
                    segPaint.setColor(color);
                } else if (i < lit) {
                    segPaint.setColor(withAlpha(color, Math.max(48, Math.round((lit - i) * 225))));
                } else {
                    segPaint.setColor(0x1EFFFFFF);
                }
                canvas.drawRoundRect(boxRect, dp(1.6f), dp(1.6f), segPaint);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            boxRect.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f));
            canvas.drawRoundRect(boxRect, dp(15), dp(15), cardPaint);
            canvas.drawRoundRect(boxRect, dp(15), dp(15), strokePaint);

            float splitX = w * 0.39f;
            canvas.drawLine(splitX, dp(11), splitX, h - dp(11), divPaint);

            boolean hasRealFps = fpsIsKernelReal && displayFps > 0;
            int fpsCol = !hasRealFps ? COL_TEXT_DIM : (displayFps >= 50 ? COL_ACCENT_ECO : (displayFps >= 30 ? COL_WARN_AMBER : 0xFFF87171));

            float eqL = dp(9);
            float eqR = splitX - dp(9);
            float eqB = h - dp(9);
            float eqMaxH = dp(26);
            float barGap = dp(2f);
            float barW = (eqR - eqL - barGap * (fpsHist.length - 1)) / fpsHist.length;
            for (int i = 0; i < fpsHist.length; i++) {
                int sampleFps = fpsHist[i];
                float bx = eqL + i * (barW + barGap);
                if (sampleFps > 0) {
                    float norm = Math.max(0.15f, Math.min(1f, sampleFps / 120f));
                    float bh = norm * eqMaxH;
                    eqPaint.setColor(withAlpha(fpsCol, 34 + Math.round((i / (float) fpsHist.length) * 58)));
                    boxRect.set(bx, eqB - bh, bx + barW, eqB);
                } else {
                    eqPaint.setColor(0x1EFFFFFF);
                    boxRect.set(bx, eqB - dp(2f), bx + barW, eqB);
                }
                canvas.drawRoundRect(boxRect, dp(1.4f), dp(1.4f), eqPaint);
            }

            textFps.setColor(fpsCol);
            textFps.setTextAlign(Paint.Align.LEFT);
            String fpsStr = (fpsIsKernelReal && displayFps > 0) ? String.valueOf(displayFps) : "--";
            canvas.drawText(fpsStr, dp(10), dp(32), textFps);
            float fpsW = textFps.measureText(fpsStr);
            textLabel.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("FPS", dp(12) + fpsW, dp(31), textLabel);
            if (fpsIsKernelReal && currentFpsLow1 > 0) {
                canvas.drawText("1%L " + currentFpsLow1, dp(10), dp(46), textLabel);
            }

            String cpuDisplay = animCpuPct >= 0f
                ? (cpuExtra.isEmpty() ? (Math.round(animCpuPct) + "%") : (Math.round(animCpuPct) + "% · " + cpuExtra))
                : (cpuExtra.isEmpty() ? "--" : cpuExtra);
            String gpuDisplay = animGpuPct >= 0f
                ? (gpuExtra.isEmpty() ? (Math.round(animGpuPct) + "%") : (Math.round(animGpuPct) + "% · " + gpuExtra))
                : (gpuExtra.isEmpty() ? "--" : gpuExtra);
            int curRamPct = animRamPct > 0f ? Math.round(animRamPct) : 0;
            String ramDisplay = AntiFpsDropEngine.formatRamCompact(ramUsedMb, ramTotalMb, curRamPct);

            float rx = splitX + dp(10);
            float rw = w - rx - dp(10);
            drawMeterRow(canvas, rx, dp(18), rw, "CPU", cpuDisplay, cpuRatio, accentColor);
            drawMeterRow(canvas, rx, dp(44), rw, "GPU", gpuDisplay, gpuRatio, COL_ACCENT_ECO);
            drawMeterRow(canvas, rx, dp(70), rw, "RAM", ramDisplay, ramRatio, COL_ACCENT_SMART);
        }
    }

    private class MedallionWheelView extends View {
        private final boolean rightEdge;
        private final Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrollTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrollThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tilePath = new Path();
        private final Path badgePath = new Path();
        private final TextPaint titleTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint subTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();

        private final OverScroller scroller;
        private VelocityTracker velocityTracker;
        private float scrollOffset = 0f;
        private int accentColor = COL_ACCENT_BAL;
        private float downX, downY, lastY;
        private boolean dragging = false;
        private int pressedIdx = -1;
        private int pressAnimIdx = -1;
        private float pressScale = 1f;
        private boolean longPressFired = false;
        private Runnable longPressTask;
        private float rowStep;
        private ValueAnimator introSpinAnim;
        private ValueAnimator bounceBackAnim;
        private ValueAnimator itemPopAnim;
        private ValueAnimator pressScaleAnim;

        MedallionWheelView(Context ctx, boolean rightEdge) {
            super(ctx);
            this.rightEdge = rightEdge;
            this.scroller = new OverScroller(ctx);
            this.rowStep = dp(66);

            cardFill.setStyle(Paint.Style.FILL);
            cardStroke.setStyle(Paint.Style.STROKE);
            cardStroke.setStrokeWidth(dp(1.1f));
            badgeFill.setStyle(Paint.Style.FILL);
            dotPaint.setStyle(Paint.Style.FILL);

            scrollTrackPaint.setColor(0x18FFFFFF);
            scrollTrackPaint.setStyle(Paint.Style.FILL);
            scrollThumbPaint.setStyle(Paint.Style.FILL);

            titlePaint.setTypeface(Typeface.DEFAULT_BOLD);
            titlePaint.setTextSize(sp(10.6f));
            titlePaint.setTextAlign(Paint.Align.LEFT);

            subPaint.setTypeface(Typeface.DEFAULT);
            subPaint.setTextSize(sp(9.0f));
            subPaint.setTextAlign(Paint.Align.LEFT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                subPaint.setFontFeatureSettings("tnum");
            }
        }

        void setAccentColor(int col) {
            accentColor = col;
            invalidate();
        }

        private float maxScroll() {
            int rows = (wheelActions.size() + 1) / 2;
            float contentH = rows * rowStep + dp(6);
            return Math.max(0f, contentH - Math.max(dp(120), getHeight()));
        }

        private void cancelScrollAnims() {
            if (introSpinAnim != null) {
                introSpinAnim.cancel();
                introSpinAnim = null;
            }
            if (bounceBackAnim != null) {
                bounceBackAnim.cancel();
                bounceBackAnim = null;
            }
        }

        private void animatePressScale(int idx, float targetScale, long durationMs) {
            if (pressScaleAnim != null) {
                pressScaleAnim.cancel();
                pressScaleAnim = null;
            }
            if (idx >= 0) pressAnimIdx = idx;
            pressScaleAnim = ValueAnimator.ofFloat(pressScale, targetScale);
            pressScaleAnim.setDuration(durationMs);
            pressScaleAnim.setInterpolator(MAC_SPRING);
            pressScaleAnim.addUpdateListener(a -> {
                pressScale = (float) a.getAnimatedValue();
                if (Math.abs(pressScale - 1f) < 0.002f && pressedIdx < 0) {
                    pressAnimIdx = -1;
                }
                postInvalidateOnAnimation();
            });
            pressScaleAnim.start();
        }

        void playIntroSpin() {
            cancelScrollAnims();
            scrollOffset = dp(18);
            introSpinAnim = ValueAnimator.ofFloat(scrollOffset, 0f);
            introSpinAnim.setDuration(240L);
            introSpinAnim.setInterpolator(MAC_SPRING);
            introSpinAnim.addUpdateListener(a -> {
                scrollOffset = (float) a.getAnimatedValue();
                postInvalidateOnAnimation();
            });
            introSpinAnim.start();
        }

        private void bounceBackIfNeeded() {
            cancelScrollAnims();
            float maxS = maxScroll();
            float target = Math.max(0f, Math.min(maxS, scrollOffset));
            if (Math.abs(target - scrollOffset) > 0.5f) {
                bounceBackAnim = ValueAnimator.ofFloat(scrollOffset, target);
                bounceBackAnim.setDuration(220L);
                bounceBackAnim.setInterpolator(MAC_SPRING);
                bounceBackAnim.addUpdateListener(a -> {
                    scrollOffset = (float) a.getAnimatedValue();
                    postInvalidateOnAnimation();
                });
                bounceBackAnim.start();
            }
        }

        private void triggerItemPop(WheelAction act) {
            if (itemPopAnim != null) {
                itemPopAnim.cancel();
                itemPopAnim = null;
            }
            itemPopAnim = ValueAnimator.ofFloat(0f, 1f);
            itemPopAnim.setDuration(240L);
            itemPopAnim.setInterpolator(new DecelerateInterpolator(1.6f));
            itemPopAnim.addUpdateListener(a -> {
                act.tapPop = (float) a.getAnimatedValue();
                postInvalidateOnAnimation();
            });
            itemPopAnim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (longPressTask != null) {
                handler.removeCallbacks(longPressTask);
                longPressTask = null;
            }
            cancelScrollAnims();
            if (pressScaleAnim != null) {
                pressScaleAnim.cancel();
                pressScaleAnim = null;
            }
            if (itemPopAnim != null) {
                itemPopAnim.cancel();
                itemPopAnim = null;
            }
            scroller.forceFinished(true);
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
            pressedIdx = -1;
            super.onDetachedFromWindow();
        }

        @Override
        public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                float maxS = maxScroll();
                scrollOffset = Math.max(0f, Math.min(maxS, scroller.getCurrY()));
                postInvalidateOnAnimation();
            }
        }

        private int hitTestIndex(float x, float y) {
            float w = getWidth();
            float gap = dp(7);
            float padX = dp(4);
            float colW = (w - padX * 2f - gap - dp(5)) * 0.5f;
            float adjY = y + scrollOffset - dp(3);
            if (adjY < 0f) return -1;
            int row = (int) (adjY / rowStep);
            int col = x < (padX + colW + gap * 0.5f) ? 0 : 1;
            int idx = row * 2 + col;
            if (idx >= 0 && idx < wheelActions.size()) return idx;
            return -1;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int n = wheelActions.size();
            if (n == 0) return false;
            if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(ev);

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelScrollAnims();
                    scroller.forceFinished(true);
                    downX = ev.getX();
                    downY = ev.getY();
                    lastY = downY;
                    dragging = false;
                    pressedIdx = hitTestIndex(downX, downY);
                    if (pressedIdx >= 0) {
                        animatePressScale(pressedIdx, 0.95f, 90L);
                    }
                    longPressFired = false;
                    if (longPressTask != null) handler.removeCallbacks(longPressTask);
                    if (pressedIdx >= 0 && pressedIdx < wheelActions.size() && wheelActions.get(pressedIdx).onLongClick != null) {
                        final int lpIdx = pressedIdx;
                        longPressTask = () -> {
                            if (!isAttachedToWindow() || !sidebarOpen) return;
                            if (pressedIdx == lpIdx && !dragging && lpIdx < wheelActions.size()) {
                                longPressFired = true;
                                pressedIdx = -1;
                                animatePressScale(lpIdx, 1f, 150L);
                                HapticFeedback.tap(this);
                                GameSpaceAudio.playUiClick(FloatingMonitorService.this, true);
                                Runnable lc = wheelActions.get(lpIdx).onLongClick;
                                if (lc != null) lc.run();
                            }
                        };
                        handler.postDelayed(longPressTask, 450L);
                    }
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    float dy = ev.getY() - lastY;
                    if (!dragging && Math.abs(ev.getY() - downY) > dp(14)) {
                        cancelScrollAnims();
                        dragging = true;
                        int prevP = pressedIdx;
                        pressedIdx = -1;
                        if (prevP >= 0) animatePressScale(prevP, 1f, 140L);
                        if (longPressTask != null) handler.removeCallbacks(longPressTask);
                    }
                    if (dragging) {
                        float maxS = maxScroll();
                        float next = scrollOffset - dy;
                        if (next < 0f) next = scrollOffset - dy * 0.30f;
                        else if (next > maxS) next = scrollOffset - dy * 0.30f;
                        scrollOffset = next;
                        invalidate();
                    }
                    lastY = ev.getY();
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (longPressTask != null) handler.removeCallbacks(longPressTask);
                    if (dragging) {
                        velocityTracker.computeCurrentVelocity(1000, dp(2000));
                        int vy = (int) -velocityTracker.getYVelocity();
                        float maxS = maxScroll();
                        if (scrollOffset < 0f || scrollOffset > maxS) {
                            bounceBackIfNeeded();
                        } else if (Math.abs(vy) > dp(120)) {
                            scroller.fling(0, Math.round(scrollOffset), 0, vy, 0, 0, 0, Math.round(maxS));
                            postInvalidateOnAnimation();
                        }
                    } else if (!longPressFired && ev.getActionMasked() == MotionEvent.ACTION_UP && pressedIdx >= 0 && pressedIdx < n) {
                        WheelAction act = wheelActions.get(pressedIdx);
                        HapticFeedback.tap(this);
                        GameSpaceAudio.playUiClick(FloatingMonitorService.this, !act.active);
                        triggerItemPop(act);
                        if (act.onClick != null) act.onClick.run();
                    }
                    int relIdx = pressedIdx;
                    pressedIdx = -1;
                    if (relIdx >= 0 || pressAnimIdx >= 0) {
                        animatePressScale(relIdx >= 0 ? relIdx : pressAnimIdx, 1f, 160L);
                    }
                    dragging = false;
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int n = wheelActions.size();
            if (n == 0) return;

            float w = getWidth();
            float h = getHeight();
            float padX = dp(4);
            float gap = dp(7);
            float trackReserve = dp(5);
            float colW = (w - padX * 2f - gap - trackReserve) * 0.5f;
            float tileH = rowStep - dp(7);

            float maxS = maxScroll();
            if (maxS > dp(4)) {
                float trX = w - dp(3.5f);
                barRect.set(trX, dp(6), trX + dp(2.2f), h - dp(6));
                canvas.drawRoundRect(barRect, dp(1.5f), dp(1.5f), scrollTrackPaint);
                float trackH = h - dp(12);
                float thumbH = Math.max(dp(24), trackH * (h / (h + maxS)));
                float frac = Math.max(0f, Math.min(1f, scrollOffset / maxS));
                float thumbY = dp(6) + (trackH - thumbH) * frac;
                scrollThumbPaint.setColor(withAlpha(accentColor, 185));
                barRect.set(trX, thumbY, trX + dp(2.2f), thumbY + thumbH);
                canvas.drawRoundRect(barRect, dp(1.5f), dp(1.5f), scrollThumbPaint);
            }

            for (int i = 0; i < n; i++) {
                WheelAction act = wheelActions.get(i);
                int row = i / 2;
                int col = i % 2;
                float x = padX + col * (colW + gap);
                float y = dp(3) + row * rowStep - scrollOffset;
                if (y + tileH < -dp(8) || y > h + dp(8)) continue;

                float sc = (i == pressAnimIdx && Math.abs(pressScale - 1f) > 0.002f)
                    ? pressScale
                    : (act.tapPop > 0f && act.tapPop < 1f ? 1f + 0.03f * (float) Math.sin(act.tapPop * Math.PI) : 1f);
                int tileAccent = act.ringColor != 0 ? act.ringColor : accentColor;

                canvas.save();
                canvas.scale(sc, sc, x + colW * 0.5f, y + tileH * 0.5f);

                float ch = dp(7);
                tilePath.reset();
                tilePath.moveTo(x + ch, y);
                tilePath.lineTo(x + colW - ch, y);
                tilePath.lineTo(x + colW, y + ch);
                tilePath.lineTo(x + colW, y + tileH - ch);
                tilePath.lineTo(x + colW - ch, y + tileH);
                tilePath.lineTo(x + ch, y + tileH);
                tilePath.lineTo(x, y + tileH - ch);
                tilePath.lineTo(x, y + ch);
                tilePath.close();
                cardFill.setColor(act.active ? 0xFF18181D : 0xFF111114);
                cardStroke.setColor(act.active ? withAlpha(tileAccent, 210) : 0x18FFFFFF);
                canvas.drawPath(tilePath, cardFill);
                canvas.drawPath(tilePath, cardStroke);

                float bx = x + dp(8);
                float by = y + dp(8);
                float bs = dp(24);
                float bch = dp(4);
                badgePath.reset();
                badgePath.moveTo(bx + bch, by);
                badgePath.lineTo(bx + bs - bch, by);
                badgePath.lineTo(bx + bs, by + bch);
                badgePath.lineTo(bx + bs, by + bs - bch);
                badgePath.lineTo(bx + bs - bch, by + bs);
                badgePath.lineTo(bx + bch, by + bs);
                badgePath.lineTo(bx, by + bs - bch);
                badgePath.lineTo(bx, by + bch);
                badgePath.close();
                badgeFill.setColor(act.active ? tileAccent : 0xFF1C1C22);
                canvas.drawPath(badgePath, badgeFill);

                Drawable ic = act.cachedDrawable;
                if (ic != null) {
                    int icSize = dp(14);
                    int ix = Math.round(bx + (bs - icSize) * 0.5f);
                    int iy = Math.round(by + (bs - icSize) * 0.5f);
                    ic.setBounds(ix, iy, ix + icSize, iy + icSize);
                    ic.setTint(act.active ? 0xFF0A0D12 : (act.needRoot ? 0xFF6B7280 : 0xFFE5EAF2));
                    ic.draw(canvas);
                }

                float dotX = x + colW - dp(10);
                float dotY = y + dp(12);
                if (act.partialMode) {
                    dotPaint.setStyle(Paint.Style.STROKE);
                    dotPaint.setStrokeWidth(dp(1.6f));
                    dotPaint.setColor(0xFFF59E0B);
                    canvas.drawCircle(dotX, dotY, dp(3.8f), dotPaint);
                    dotPaint.setStyle(Paint.Style.FILL);
                    canvas.drawArc(dotX - dp(3.8f), dotY - dp(3.8f), dotX + dp(3.8f), dotY + dp(3.8f), -90f, 180f, true, dotPaint);
                } else {
                    dotPaint.setStyle(Paint.Style.FILL);
                    dotPaint.setColor(act.active ? tileAccent : (act.needRoot ? 0xFF4B5563 : 0xFF333B4D));
                    canvas.drawCircle(dotX, dotY, act.active ? dp(3f) : dp(2.2f), dotPaint);
                }

                titlePaint.setColor(act.needRoot && !act.active ? 0xFF9CA3AF : COL_TEXT_PRI);
                titleTp.set(titlePaint);
                String tDraw = TextUtils.ellipsize(act.title, titleTp, colW - dp(16), TextUtils.TruncateAt.END).toString();
                canvas.drawText(tDraw, x + dp(8), y + tileH - dp(16), titlePaint);

                subPaint.setColor(act.active ? tileAccent : (act.needRoot ? COL_TEXT_DIM : COL_TEXT_SEC));
                subTp.set(subPaint);
                String sDraw = TextUtils.ellipsize(act.subtitle, subTp, colW - dp(16), TextUtils.TruncateAt.END).toString();
                canvas.drawText(sDraw, x + dp(8), y + tileH - dp(6), subPaint);

                canvas.restore();
            }
        }
    }
}
