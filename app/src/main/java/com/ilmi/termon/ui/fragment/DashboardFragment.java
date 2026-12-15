package com.ilmi.termon.ui.fragment;

import android.animation.AnimatorSet;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.widget.ProgressBar;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.AgentBrain;
import com.ilmi.termon.agent.UserActionTracker;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.BatteryDrainTracker;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.StealthAdBlocker;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.monitor.FloatingMonitorService;
import com.ilmi.termon.security.SecurityScanner;
import com.ilmi.termon.ui.AgentActivity;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.StatsActivity;
import com.ilmi.termon.ui.widget.CircularGauge;
import com.ilmi.termon.ui.widget.TemperatureGraph;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.SmartNotifications;
import java.io.BufferedReader;
import java.io.FileReader;

public class DashboardFragment extends Fragment {
    private CircularGauge gaugeCpu, gaugeGpu, gaugeBattery;
    private TemperatureGraph tempGraph;
    private android.widget.ImageView ivGpuTileIcon;
    private TextView gpuFreq, tvGpuTileLabel, cpuFreq, cpuSub, gpuSub, batteryLevel, batterySub, tvBatEstimate, tvBatDetail, tvBatHealthBadge, tvBatSpeed, tvSysMeta, tvStoragePct, tvStorageDetail;
    private ProgressBar pbBatLevel, pbStorage;
    private TextView tvCurrentMode, tvStatus, tvFrozenCount;
    private View statusDot, modeIndicator, skeletonContainer, dashboardContent;
    private AnimatorSet statusDotPulse;
    private SwitchMaterial switchMonitor;
    private MaterialButton btnPerformance, btnBalanced, btnCool;
    private String currentMode = "balanced";
    private boolean firstLoadDone = false;
    private boolean bindingSwitches = false;
    private double emaCurrentMa = 0.0;
    private double emaEstMins = -1.0;
    private int displayedEstMins = -1;
    private long lastEstUpdateMs = 0L;
    private Boolean lastChargingState = null;
    private long viewCreatedMs = 0L;
    private com.google.android.material.bottomsheet.BottomSheetDialog activeInfoSheet;
    private int lastBatPct = -1;
    private int lastBatTemp = 0;
    private int lastBatVoltMv = 0;
    private int lastBatCurMa = 0;
    private double lastBatWatts = 0.0;
    private boolean lastBatCharging = false;
    private String lastBatPlug = "Baterai";
    private String lastBatHealth = "Baik";
    private String lastBatEst = "";
    private int lastStPct = 0;
    private double lastStUsedG = 0.0;
    private double lastStTotG = 0.0;
    private double lastStFreeG = 0.0;
    private long lastRamUsedMb = 0L;
    private long lastRamTotMb = 0L;
    private int lastProcs = 0;
    private String lastUpStr = "--";
    private static final IntentFilter BATTERY_FILTER = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingReveal;
    private HandlerThread ioThread;
    private Handler ioHandler;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = (sp, key) -> handler.post(() -> {
        if (isAdded()) syncFromState();
    });

    private final Runnable updateLoop = new Runnable() {
        @Override
        public void run() {
            updateStats();
            handler.postDelayed(this, 3000);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_dashboard, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewCreatedMs = SystemClock.uptimeMillis();
        skeletonContainer = view.findViewById(R.id.skeleton_container);
        dashboardContent = view.findViewById(R.id.dashboard_content);
        View cardBat = view.findViewById(R.id.card_controls);
        View cardSto = view.findViewById(R.id.card_storage_sys);
        if (cardBat != null) {
            cardBat.setClickable(true);
            cardBat.setFocusable(true);
            cardBat.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                showBatteryTelemetrySheet();
            });
        }
        if (cardSto != null) {
            cardSto.setClickable(true);
            cardSto.setFocusable(true);
            cardSto.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                showStorageTelemetrySheet();
            });
        }

        gaugeCpu = view.findViewById(R.id.gauge_cpu);
        gaugeGpu = view.findViewById(R.id.gauge_gpu);
        gaugeBattery = view.findViewById(R.id.gauge_battery);
        tempGraph = view.findViewById(R.id.temp_graph);
        gpuFreq = view.findViewById(R.id.gpu_freq);
        cpuFreq = view.findViewById(R.id.cpu_freq);
        cpuSub = view.findViewById(R.id.cpu_sub);
        gpuSub = view.findViewById(R.id.gpu_sub);
        batterySub = view.findViewById(R.id.battery_sub);
        tvBatEstimate = view.findViewById(R.id.tv_bat_estimate);
        tvBatDetail = view.findViewById(R.id.tv_bat_detail);
        tvBatHealthBadge = view.findViewById(R.id.tv_bat_health_badge);
        tvGpuTileLabel = view.findViewById(R.id.tv_gpu_tile_label);
        ivGpuTileIcon = view.findViewById(R.id.iv_gpu_tile_icon);
        tvBatSpeed = view.findViewById(R.id.tv_bat_speed);
        pbBatLevel = view.findViewById(R.id.pb_bat_level);
        tvSysMeta = view.findViewById(R.id.tv_sys_meta);
        tvStoragePct = view.findViewById(R.id.tv_storage_pct);
        tvStorageDetail = view.findViewById(R.id.tv_storage_detail);
        pbStorage = view.findViewById(R.id.pb_storage);
        batteryLevel = view.findViewById(R.id.battery_level);
        tvCurrentMode = view.findViewById(R.id.tv_current_mode);
        tvStatus = view.findViewById(R.id.tv_status);
        tvFrozenCount = view.findViewById(R.id.tv_frozen_count);
        statusDot = view.findViewById(R.id.status_dot);
        modeIndicator = view.findViewById(R.id.mode_indicator);
        switchMonitor = view.findViewById(R.id.switchMonitor);
        btnPerformance = view.findViewById(R.id.btn_performance);
        btnBalanced = view.findViewById(R.id.btn_balanced);
        btnCool = view.findViewById(R.id.btn_cool);

        gaugeCpu.setLabel("CPU");
        gaugeGpu.setLabel("GPU");
        gaugeBattery.setLabel("BAT");

        syncFromState();

        switchMonitor.setOnCheckedChangeListener((v, checked) -> {
            if (bindingSwitches) return;
            HapticFeedback.tap(v);
            if (getActivity() == null) return;
            if (checked && !com.ilmi.termon.core.RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                bindingSwitches = true;
                switchMonitor.setChecked(false);
                bindingSwitches = false;
                Toast.makeText(getActivity(), "Aktifkan Shizuku atau Root untuk pembaca FPS layar asli", Toast.LENGTH_SHORT).show();
                return;
            }
            if (checked && !Settings.canDrawOverlays(getActivity())) {
                bindingSwitches = true;
                switchMonitor.setChecked(false);
                bindingSwitches = false;
                Toast.makeText(getActivity(), "Aktifkan izin Tampil di atas aplikasi lain dulu", Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getActivity().getPackageName())));
                return;
            }
            ProfileState.setMonitorOverlayEnabled(getActivity(), checked);
            Intent svc = new Intent(getActivity(), FloatingMonitorService.class);
            svc.putExtra(FloatingMonitorService.EXTRA_SHOW_HUD, checked);
            if (checked || FloatingMonitorService.sidebarRunning) {
                ContextCompat.startForegroundService(getActivity(), svc);
            } else {
                getActivity().stopService(svc);
            }
        });

        btnPerformance.setOnClickListener(v -> setMode("performance"));
        btnBalanced.setOnClickListener(v -> setMode("balanced"));
        btnCool.setOnClickListener(v -> setMode("cool"));

        AnimationHelper.attachPressScale(btnPerformance);
        AnimationHelper.attachPressScale(btnBalanced);
        AnimationHelper.attachPressScale(btnCool);
        AnimationHelper.attachInteractiveTree(view);
        if (dashboardContent instanceof ViewGroup && dashboardContent.getParent() instanceof View) {
            AnimationHelper.attachScrollReveal((View) dashboardContent.getParent(), (ViewGroup) dashboardContent);
        }
        if (ioThread == null) {
            ioThread = new HandlerThread("termon-dash-io");
            ioThread.start();
            ioHandler = new Handler(ioThread.getLooper());
        }
        handler.postDelayed(updateLoop, 380);
    }

    private void syncFromState() {
        Context ctx = getContext();
        if (ctx == null) return;
        bindingSwitches = true;
        boolean canOverlay = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M
            || android.provider.Settings.canDrawOverlays(ctx);
        boolean privOk = com.ilmi.termon.core.RootHandler.isRooted()
            || com.ilmi.termon.core.ShizukuBridge.isReady();
        boolean hudAllowed = canOverlay && (com.ilmi.termon.monitor.FloatingMonitorService.hudRunning || privOk);
        boolean hudOn = hudAllowed && ProfileState.isMonitorOverlayEnabled(ctx);
        if (!hudAllowed && ProfileState.isMonitorOverlayEnabled(ctx)) {
            ProfileState.setMonitorOverlayEnabled(ctx, false);
        }
        if (switchMonitor != null) {
            switchMonitor.setChecked(hudOn);
            switchMonitor.setAlpha((canOverlay && privOk) ? 1f : 0.55f);
        }
        bindingSwitches = false;

        boolean smartOn = ProfileState.isSmartModeEnabled(ctx);
        int saved = ProfileState.getMode(ctx);
        currentMode = saved == ProfileState.MODE_TURBO ? "performance"
            : saved == ProfileState.MODE_COOL ? "cool" : "balanced";
        tvCurrentMode.setText(getString(R.string.current_mode, smartOn ? "Smart" : getModeLabel(currentMode)));
        highlightButton(smartOn ? "smart" : currentMode);
        updateModeIndicator(smartOn ? "smart" : currentMode);
    }

    @Override
    public void onStart() {
        super.onStart();
        ProfileState.registerListener(getContext(), prefListener);
    }

    @Override
    public void onStop() {
        ProfileState.unregisterListener(getContext(), prefListener);
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        syncFromState();
        handler.removeCallbacks(updateLoop);
        handler.postDelayed(updateLoop, 380);
    }

    @Override
    public void onPause() {
        handler.removeCallbacks(updateLoop);
        super.onPause();
    }

    private void revealContent() {
        if (firstLoadDone) return;
        firstLoadDone = true;
        long elapsed = SystemClock.uptimeMillis() - viewCreatedMs;
        long wait = Math.max(0L, 520L - elapsed);
        Runnable doReveal = () -> {
            if (!isAdded() || skeletonContainer == null || dashboardContent == null) return;
            if (dashboardContent instanceof ViewGroup) {
                AnimationHelper.revealFromSkeleton(skeletonContainer, (ViewGroup) dashboardContent);
            } else {
                AnimationHelper.crossFade(skeletonContainer, dashboardContent);
            }
            if (tempGraph != null) {
                tempGraph.replayReveal();
            }
        };
        if (pendingReveal != null) handler.removeCallbacks(pendingReveal);
        pendingReveal = doReveal;
        if (wait > 0L) handler.postDelayed(doReveal, wait);
        else doReveal.run();
    }

    private void setMode(String mode) {
        View v = getView();
        if (v != null) HapticFeedback.tap(v);
        if ("performance".equals(mode)) AnimationHelper.popView(btnPerformance);
        else if ("cool".equals(mode)) AnimationHelper.popView(btnCool);
        else AnimationHelper.popView(btnBalanced);
        Context ctx = getContext();
        currentMode = mode;
        final int targetMode = "performance".equals(mode) ? ProfileState.MODE_TURBO
            : "cool".equals(mode) ? ProfileState.MODE_COOL : ProfileState.MODE_BALANCED;
        if (ctx != null) {
            ProfileState.setSmartModeEnabled(ctx, false);
            ProfileState.setMode(ctx, targetMode);
            ProfileState.syncAllSurfaces(ctx);
        }
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        Runnable applyTask = () -> {
            try {
                if (targetMode == ProfileState.MODE_TURBO) {
                    GovernorEngine.gaming();
                    GPUManager.gaming();
                } else if (targetMode == ProfileState.MODE_COOL) {
                    GovernorEngine.cool();
                    GPUManager.cool();
                } else {
                    GovernorEngine.balanced();
                    GPUManager.balanced();
                }
            } catch (Throwable ignored) {}
            if (appCtx != null) ProfileState.syncAllSurfaces(appCtx);
        };
        if (ioHandler != null) ioHandler.post(applyTask);
        else new Thread(applyTask, "termon-mode-apply").start();
        tvCurrentMode.setText(getString(R.string.current_mode, getModeLabel(mode)));
        highlightButton(mode);
        updateModeIndicator(mode);
    }

    private String getModeLabel(String mode) {
        switch (mode) {
            case "performance": return getString(R.string.mode_performance);
            case "cool": return getString(R.string.mode_cool);
            default: return getString(R.string.mode_balanced);
        }
    }

    private void styleModeBtn(MaterialButton btn, boolean active, int slot) {
        Context ctx = getContext();
        if (ctx == null || btn == null) return;
        btn.setCornerRadius(Math.round(8f * ctx.getResources().getDisplayMetrics().density));
        btn.setStrokeWidth(0);
        if (active) {
            btn.setBackgroundTintList(ColorStateList.valueOf(ProfileState.getModeAccentColor(ctx, slot)));
            btn.setTextColor(ProfileState.getModeInkColor(ctx, slot));
        } else {
            btn.setBackgroundTintList(ContextCompat.getColorStateList(ctx, android.R.color.transparent));
            btn.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        }
    }

    private void highlightButton(String mode) {
        styleModeBtn(btnPerformance, "performance".equals(mode), ProfileState.SLOT_TURBO);
        styleModeBtn(btnBalanced, "balanced".equals(mode), ProfileState.SLOT_BALANCED);
        styleModeBtn(btnCool, "cool".equals(mode), ProfileState.SLOT_COOL);
    }

    private void updateModeIndicator(String mode) {
        Context ctx = getContext();
        if (modeIndicator == null || ctx == null) return;
        int slot = "smart".equals(mode) ? ProfileState.SLOT_SMART
            : ("performance".equals(mode) ? ProfileState.SLOT_TURBO
            : ("cool".equals(mode) ? ProfileState.SLOT_COOL : ProfileState.SLOT_BALANCED));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(ProfileState.getModeAccentColor(ctx, slot));
        modeIndicator.setBackground(dot);
    }

    private void updateStatusDot(int temp) {
        if (statusDot == null) return;
        int lim = ProfileState.getThermalAlertLimit(getContext());
        int dotRes;
        String statusText;
        if (temp >= lim + 15) {
            dotRes = R.drawable.status_dot_red;
            statusText = getString(R.string.hot);
        } else if (temp >= lim) {
            dotRes = R.drawable.status_dot_yellow;
            statusText = getString(R.string.warm);
        } else {
            dotRes = R.drawable.status_dot_green;
            statusText = getString(R.string.temperature_stable);
        }
        statusDot.setBackgroundResource(dotRes);
        if (tvStatus != null) tvStatus.setText(statusText);
    }

    private String readCpuFreqMhz(Context appCtx) {
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"))) {
            String line = br.readLine();
            if (line != null && !line.trim().isEmpty()) {
                long khz = Long.parseLong(line.trim());
                return (khz / 1000) + " MHz";
            }
        } catch (Exception ignored) {}
        return appCtx != null ? appCtx.getString(R.string.default_cpu_freq) : "0 MHz";
    }

    private int readBatteryPercent(Context ctx) {
        Intent batteryIntent = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryIntent != null) {
            int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) {
                return (level * 100) / scale;
            }
        }
        return -1;
    }

    private int readBatteryTempFallback(Context ctx, int fallback) {
        Intent batteryIntent = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryIntent != null) {
            int tenthC = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            if (tenthC > 0) {
                return tenthC / 10;
            }
        }
        return fallback;
    }

    private void updateStats() {
        final Context ctx = getContext();
        if (ctx == null || ioHandler == null) return;
        final Context appCtx = ctx.getApplicationContext();

        ioHandler.post(() -> {
            int temp = ThermalMap.cpuTemp();
            if (temp <= 0) {
                try { temp = NativeBridge.readCPUTemp(); } catch (Throwable ignored) {}
            }
            if (temp <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                temp = com.ilmi.termon.core.AntiFpsDropEngine.readCpuTempViaShizuku();
            }
            int gpuTemp = ThermalMap.gpuTemp();
            if (gpuTemp <= 0) {
                try { gpuTemp = NativeBridge.readGPUTemp(); } catch (Throwable ignored) {}
            }
            if (gpuTemp <= 0 && com.ilmi.termon.core.ShizukuBridge.isReady()) {
                gpuTemp = com.ilmi.termon.core.AntiFpsDropEngine.readGpuTempViaShizuku();
            }
            int batTemp = ThermalMap.batteryTemp(appCtx);
            if (batTemp <= 0) {
                try { batTemp = NativeBridge.readBatteryTemp(); } catch (Throwable ignored) {}
            }
            final int fTemp = temp;
            final int fGpuTemp = gpuTemp;
            final int fBatTemp = batTemp;
            final int cpuPct = AntiFpsDropEngine.readCpuUsagePercent();
            final String freqStr = readCpuFreqMhz(appCtx);
            final int[] gF = AntiFpsDropEngine.readGpuFreqMhz();
            final int gpuPct = AntiFpsDropEngine.readGpuUsagePercent(gF[0], gF[1]);
            final long[] ramInfo = AntiFpsDropEngine.readRamInfo(appCtx);

            int pct = -1;
            int voltMv = 0;
            int health = BatteryManager.BATTERY_HEALTH_GOOD;
            boolean charging = false;
            Intent bi = appCtx.registerReceiver(null, BATTERY_FILTER);
            if (bi != null) {
                int lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lv >= 0 && sc > 0) pct = Math.round((lv * 100f) / sc);
                voltMv = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
                health = bi.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD);
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                charging = (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
            }
            int curUa = 0;
            long chargeCounterUah = 0L;
            try {
                BatteryManager bm = (BatteryManager) appCtx.getSystemService(Context.BATTERY_SERVICE);
                if (bm != null) {
                    curUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                    chargeCounterUah = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                }
            } catch (Throwable ignored) {}
            if (curUa == 0) {
                try { curUa = com.ilmi.termon.core.ChargingAnalyzer.currentNow(); } catch (Throwable ignored) {}
            }
            int curMa = Math.abs(curUa) > 10000 ? Math.abs(curUa) / 1000 : Math.abs(curUa);
            int plugged = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) : 0;
            String plugType = plugged == BatteryManager.BATTERY_PLUGGED_AC ? "AC"
                : (plugged == BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                : (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "Nirkabel" : ""));
            if (lastChargingState == null || lastChargingState != charging) {
                emaCurrentMa = curMa > 0 ? curMa : 0.0;
                emaEstMins = -1.0;
                displayedEstMins = -1;
                lastEstUpdateMs = 0L;
                lastChargingState = charging;
            } else if (curMa > 0) {
                emaCurrentMa = emaCurrentMa <= 0.0 ? curMa : (emaCurrentMa * 0.78 + curMa * 0.22);
            }
            int smoothMa = (int) Math.round(emaCurrentMa > 0.0 ? emaCurrentMa : curMa);

            long osChargeMs = -1L;
            if (charging && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    BatteryManager bm2 = (BatteryManager) appCtx.getSystemService(Context.BATTERY_SERVICE);
                    if (bm2 != null) osChargeMs = bm2.computeChargeTimeRemaining();
                } catch (Throwable ignored) {}
            }

            BatteryDrainTracker.recordSample(appCtx, pct, charging);
            final double measuredPctHr = BatteryDrainTracker.getMeasuredPctPerHour(appCtx);
            final String topAppDrain = BatteryDrainTracker.getTopDrainAppSummary(appCtx);

            final int fPct = pct;
            final boolean fCharging = charging;
            final String fHealthLabel = health == BatteryManager.BATTERY_HEALTH_OVERHEAT ? "Panas"
                : (health == BatteryManager.BATTERY_HEALTH_COLD ? "Dingin"
                : (health == BatteryManager.BATTERY_HEALTH_DEAD ? "Lemah" : "Baik"));

            int rawEstMins = -1;
            if (charging) {
                if (pct < 100) {
                    if (osChargeMs > 60000L) {
                        rawEstMins = (int) Math.round(osChargeMs / 60000.0);
                    } else if (smoothMa >= 150 && chargeCounterUah > 100000L && pct > 0) {
                        double curMah = chargeCounterUah / 1000.0;
                        double fullMah = curMah / (pct / 100.0);
                        double remMah = Math.max(0.0, fullMah - curMah);
                        rawEstMins = (int) Math.min(12 * 60, Math.round((remMah / smoothMa) * 60.0));
                    }
                }
            } else {
                rawEstMins = BatteryDrainTracker.estimateRemainingMinutes(appCtx, pct, smoothMa, chargeCounterUah);
            }

            if (rawEstMins > 0) {
                long nowMs = SystemClock.elapsedRealtime();
                if (emaEstMins <= 0.0) {
                    emaEstMins = rawEstMins;
                    displayedEstMins = rawEstMins >= 30 ? ((rawEstMins + 2) / 5) * 5 : Math.max(1, rawEstMins);
                    lastEstUpdateMs = nowMs;
                } else {
                    emaEstMins = emaEstMins * 0.88 + rawEstMins * 0.12;
                    int candidate = (int) Math.round(emaEstMins);
                    int rounded = candidate >= 30 ? ((candidate + 2) / 5) * 5 : Math.max(1, candidate);
                    int diff = Math.abs(rounded - displayedEstMins);
                    if ((diff >= 5 && (nowMs - lastEstUpdateMs) >= 12000L) || (nowMs - lastEstUpdateMs) >= 25000L) {
                        displayedEstMins = rounded;
                        lastEstUpdateMs = nowMs;
                    }
                }
            }

            String estLine;
            if (charging) {
                if (pct >= 100) {
                    estLine = "Baterai penuh (100%)";
                } else if (displayedEstMins > 0) {
                    estLine = displayedEstMins >= 60
                        ? ("Penuh ~" + (displayedEstMins / 60) + " jam " + (displayedEstMins % 60) + " mnt")
                        : ("Penuh ~" + displayedEstMins + " menit");
                } else {
                    estLine = "Mengisi daya (" + (pct >= 0 ? pct + "%" : "--") + ")";
                }
            } else {
                if (displayedEstMins > 0) {
                    estLine = displayedEstMins >= 60
                        ? ("Estimasi ~" + (displayedEstMins / 60) + " jam " + (displayedEstMins % 60) + " mnt")
                        : ("Estimasi ~" + displayedEstMins + " menit");
                    if (measuredPctHr > 0.3) {
                        estLine += String.format(java.util.Locale.US, " (%.1f%%/jam)", measuredPctHr);
                    }
                } else {
                    estLine = "Mengumpulkan data pemakaian · " + (pct >= 0 ? pct + "%" : "--");
                }
            }

            double watts = (voltMv > 0 && curMa > 0) ? ((voltMv / 1000.0) * curMa) / 1000.0 : 0.0;
            StringBuilder detSb = new StringBuilder();
            if (charging) {
                if (!plugType.isEmpty()) detSb.append("Sumber ").append(plugType).append(" · ");
                if (curMa > 0) detSb.append("+").append(curMa).append(" mA");
                if (watts > 0.2) {
                    if (detSb.length() > 0 && !detSb.toString().endsWith("· ")) detSb.append(" · ");
                    detSb.append(String.format(java.util.Locale.US, "+%.1fW", watts));
                }
                if (voltMv > 0) {
                    if (detSb.length() > 0 && !detSb.toString().endsWith("· ")) detSb.append(" · ");
                    detSb.append(String.format(java.util.Locale.US, "%.2fV", voltMv / 1000.0));
                }
                if (fBatTemp > 0) {
                    if (detSb.length() > 0) detSb.append(" · ");
                    detSb.append(fBatTemp).append("°C");
                }
            } else {
                if (topAppDrain != null && !topAppDrain.isEmpty()) {
                    detSb.append(topAppDrain).append(" · ");
                }
                if (voltMv > 0) {
                    double v = voltMv / 1000.0;
                    detSb.append(String.format(java.util.Locale.US, "%.2fV", v));
                    if (curMa > 0) {
                        detSb.append(String.format(java.util.Locale.US, " · %dmA (%.1fW)", curMa, watts));
                    }
                }
                if (fBatTemp > 0) {
                    if (detSb.length() > 0) detSb.append(" · ");
                    detSb.append("Suhu ").append(fBatTemp).append("°C");
                }
            }

            String speedTxt;
            if (charging) {
                String srcTag = plugType.isEmpty() ? "" : (plugType + " · ");
                if (pct >= 100) speedTxt = srcTag + "Penuh";
                else if (watts >= 15.0) speedTxt = String.format(java.util.Locale.US, "%sFast %.1fW", srcTag, watts);
                else if (watts > 0.5) speedTxt = String.format(java.util.Locale.US, "%s%.1fW", srcTag, watts);
                else speedTxt = srcTag + "Mengisi";
            } else {
                speedTxt = watts > 0.3 ? String.format(java.util.Locale.US, "Daya %.1fW", watts) : "Baterai";
            }
            final double fWatts = watts;
            final String fSpeedTxt = speedTxt;
            final int fVoltMv = voltMv;
            final int fCurMa = curMa;
            final String fPlugType = plugType.isEmpty() ? "Baterai" : plugType;

            int stPct = 0;
            double stUsedG = 0.0;
            double stTotG = 0.0;
            double stFreeG = 0.0;
            String stDet = "Tidak terbaca";
            try {
                StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
                long totB = sf.getTotalBytes();
                long availB = sf.getAvailableBytes();
                long usedB = Math.max(0L, totB - availB);
                if (totB > 0L) {
                    stPct = (int) Math.round((usedB * 100.0) / totB);
                    stUsedG = usedB / (1024.0 * 1024.0 * 1024.0);
                    stTotG = totB / (1024.0 * 1024.0 * 1024.0);
                    stFreeG = availB / (1024.0 * 1024.0 * 1024.0);
                    stDet = String.format(java.util.Locale.US, "%.1f / %.0f GB · Sisa %.1f GB", stUsedG, stTotG, stFreeG);
                }
            } catch (Throwable ignored) {}
            final int fStPct = stPct;
            final double fStUsedG = stUsedG;
            final double fStTotG = stTotG;
            final double fStFreeG = stFreeG;
            final String fStDet = stDet;
            long upMin = SystemClock.elapsedRealtime() / 60000L;
            String upStr = upMin >= 60L ? ((upMin / 60L) + "j " + (upMin % 60L) + "m") : (upMin + "m");
            final String fUpStr = upStr;
            final String fSysMeta = "Android " + Build.VERSION.RELEASE + " · " + upStr;
            final String fEstLine = estLine;
            String compactBatDet;
            if (curMa > 0 && voltMv > 0) {
                compactBatDet = String.format(java.util.Locale.US, "%s%d mA · %.2fV", charging ? "+" : "-", curMa, voltMv / 1000.0);
            } else if (voltMv > 0) {
                compactBatDet = String.format(java.util.Locale.US, "%.2fV · %d°C", voltMv / 1000.0, fBatTemp);
            } else {
                compactBatDet = detSb.length() > 0 ? detSb.toString() : "Ketuk untuk detail";
            }
            final String fDetLine = compactBatDet;

            int procs = 0;
            try { procs = NativeBridge.getRunningProcessCount(); } catch (Throwable ignored) {}
            final int fProcs = procs;
            if (fTemp > 0) SmartNotifications.checkTemperature(appCtx, fTemp);
            if (pct >= 0) ChargingManager.enforceChargeLimit(appCtx, pct);

            handler.post(() -> {
                if (!isAdded() || getContext() == null) return;
                gaugeCpu.setTemperature(Math.max(0, fTemp));
                gaugeGpu.setTemperature(Math.max(0, fGpuTemp));
                gaugeBattery.setTemperature(Math.max(0, fBatTemp));
                if (fTemp > 0) tempGraph.addDataPoint(fTemp);
                else if (fBatTemp > 0) tempGraph.addDataPoint(fBatTemp);

                cpuFreq.setText(cpuPct >= 0 ? (cpuPct + "%") : freqStr);
                if (cpuSub != null) cpuSub.setText(freqStr);

                if (gpuPct >= 0) {
                    if (tvGpuTileLabel != null) tvGpuTileLabel.setText("GPU");
                    if (ivGpuTileIcon != null) ivGpuTileIcon.setImageResource(R.drawable.ic_tel_gpu);
                    gpuFreq.setText(gpuPct + "%");
                    if (gpuSub != null) gpuSub.setText(gF[0] > 0 ? (gF[0] + " MHz") : "Beban GPU");
                } else if (ramInfo[1] > 0L) {
                    if (tvGpuTileLabel != null) tvGpuTileLabel.setText("RAM");
                    if (ivGpuTileIcon != null) ivGpuTileIcon.setImageResource(R.drawable.ic_gs_ram);
                    gpuFreq.setText(ramInfo[2] + "%");
                    if (gpuSub != null) {
                        double usedG = ramInfo[0] / 1024.0;
                        double totG = ramInfo[1] / 1024.0;
                        gpuSub.setText(String.format(java.util.Locale.US, "%.1f / %.1f GB", usedG, totG));
                    }
                } else {
                    if (tvGpuTileLabel != null) tvGpuTileLabel.setText("GPU");
                    if (ivGpuTileIcon != null) ivGpuTileIcon.setImageResource(R.drawable.ic_tel_gpu);
                    gpuFreq.setText("--");
                    if (gpuSub != null) gpuSub.setText("Terkunci");
                }

                if (fPct >= 0) {
                    batteryLevel.setText(fPct + "%");
                } else {
                    batteryLevel.setText(R.string.default_battery_pct);
                }
                if (batterySub != null) batterySub.setText(fCharging ? "Mengisi" : fHealthLabel);
                if (tvBatEstimate != null) tvBatEstimate.setText(fEstLine);
                if (tvBatDetail != null) tvBatDetail.setText(fDetLine);
                lastBatPct = fPct;
                lastBatTemp = fBatTemp;
                lastBatVoltMv = fVoltMv;
                lastBatCurMa = fCurMa;
                lastBatWatts = fWatts;
                lastBatCharging = fCharging;
                lastBatPlug = fPlugType;
                lastBatHealth = fHealthLabel;
                lastBatEst = fEstLine;
                lastStPct = fStPct;
                lastStUsedG = fStUsedG;
                lastStTotG = fStTotG;
                lastStFreeG = fStFreeG;
                lastRamUsedMb = ramInfo[0];
                lastRamTotMb = ramInfo[1];
                lastProcs = fProcs;
                lastUpStr = fUpStr;

                if (tvBatHealthBadge != null) {
                    tvBatHealthBadge.setText(fCharging
                        ? (fPct >= 100 ? "PENUH" : (fWatts >= 15.0 ? "FAST" : "CAS"))
                        : (fPct >= 0 ? (fPct + "%") : fHealthLabel.toUpperCase(java.util.Locale.US)));
                    tvBatHealthBadge.setBackgroundResource(R.drawable.bg_termon_tel_tile);
                    tvBatHealthBadge.setTextColor(ContextCompat.getColor(getContext(), fCharging ? R.color.blue : R.color.text));
                }
                if (tvBatSpeed != null) {
                    tvBatSpeed.setText(fSpeedTxt);
                    tvBatSpeed.setTextColor(ContextCompat.getColor(getContext(), R.color.text_secondary));
                }
                if (pbBatLevel != null && fPct >= 0) {
                    AnimationHelper.animateProgress(pbBatLevel, fPct);
                    pbBatLevel.setProgressTintList(android.content.res.ColorStateList.valueOf(
                        fCharging ? ContextCompat.getColor(getContext(), R.color.blue)
                            : (fPct <= 20 ? ContextCompat.getColor(getContext(), R.color.red) : ContextCompat.getColor(getContext(), R.color.accent))
                    ));
                }
                if (tvSysMeta != null) tvSysMeta.setText(fSysMeta);
                if (tvStoragePct != null) tvStoragePct.setText(fStPct + "%");
                if (tvStorageDetail != null) tvStorageDetail.setText(fStDet);
                if (pbStorage != null) AnimationHelper.animateProgress(pbStorage, fStPct);

                if (tvFrozenCount != null) {
                    tvFrozenCount.setText(fProcs > 0 ? fProcs + " proses" : "Aktif");
                }

                tvCurrentMode.setText(getString(R.string.current_mode, ProfileState.isSmartModeEnabled(getContext()) ? "Smart" : getModeLabel(currentMode)));
                updateStatusDot(fTemp);
                revealContent();
            });
        });
    }

    private void dismissActiveSheet() {
        if (activeInfoSheet != null) {
            try { if (activeInfoSheet.isShowing()) activeInfoSheet.dismiss(); } catch (Throwable ignored) {}
            activeInfoSheet = null;
        }
    }

    private android.view.View buildMetricTile(Context ctx, String label, String value, float d) {
        android.widget.LinearLayout tile = new android.widget.LinearLayout(ctx);
        tile.setOrientation(android.widget.LinearLayout.VERTICAL);
        tile.setPadding(Math.round(12 * d), Math.round(10 * d), Math.round(12 * d), Math.round(10 * d));
        tile.setBackgroundResource(R.drawable.bg_termon_tel_tile);

        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary));
        lbl.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f);
        lbl.setTypeface(null, android.graphics.Typeface.BOLD);
        lbl.setLetterSpacing(0.08f);
        tile.addView(lbl);

        TextView val = new TextView(ctx);
        val.setText(value);
        val.setTextColor(ContextCompat.getColor(ctx, R.color.text));
        val.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f);
        val.setTypeface(null, android.graphics.Typeface.BOLD);
        val.setFontFeatureSettings("tnum");
        android.widget.LinearLayout.LayoutParams vlp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Math.round(3 * d);
        val.setLayoutParams(vlp);
        tile.addView(val);
        return tile;
    }

    private void addMetricRow(Context ctx, android.widget.LinearLayout parent, String l1, String v1, String l2, String v2, float d) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(ctx);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        android.widget.LinearLayout.LayoutParams rlp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = Math.round(8 * d);
        row.setLayoutParams(rlp);

        android.view.View t1 = buildMetricTile(ctx, l1, v1, d);
        android.widget.LinearLayout.LayoutParams lp1 = new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.rightMargin = Math.round(4 * d);
        t1.setLayoutParams(lp1);
        row.addView(t1);

        android.view.View t2 = buildMetricTile(ctx, l2, v2, d);
        android.widget.LinearLayout.LayoutParams lp2 = new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp2.leftMargin = Math.round(4 * d);
        t2.setLayoutParams(lp2);
        row.addView(t2);

        parent.addView(row);
    }

    private void showTelemetrySheet(String title, String subtitle, String heroValue, int progressPct, int accentColor, java.util.List<String[]> rows) {
        android.app.Activity act = getActivity();
        if (act == null || act.isFinishing() || !isAdded()) return;
        Context ctx = act;
        dismissActiveSheet();
        float d = ctx.getResources().getDisplayMetrics().density;
        com.google.android.material.bottomsheet.BottomSheetDialog dialog = new com.google.android.material.bottomsheet.BottomSheetDialog(act);
        activeInfoSheet = dialog;
        dialog.setOnDismissListener(di -> { if (activeInfoSheet == dialog) activeInfoSheet = null; });

        android.widget.LinearLayout root = new android.widget.LinearLayout(ctx);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setPadding(Math.round(18 * d), Math.round(10 * d), Math.round(18 * d), Math.round(22 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(ctx, R.color.card));
        bg.setCornerRadii(new float[]{20 * d, 20 * d, 20 * d, 20 * d, 0, 0, 0, 0});
        root.setBackground(bg);

        View handle = new View(ctx);
        android.graphics.drawable.GradientDrawable hbg = new android.graphics.drawable.GradientDrawable();
        hbg.setColor(ContextCompat.getColor(ctx, R.color.stroke));
        hbg.setCornerRadius(3 * d);
        handle.setBackground(hbg);
        android.widget.LinearLayout.LayoutParams hlp = new android.widget.LinearLayout.LayoutParams(Math.round(36 * d), Math.round(4 * d));
        hlp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Math.round(14 * d);
        handle.setLayoutParams(hlp);
        root.addView(handle);

        android.widget.LinearLayout hdr = new android.widget.LinearLayout(ctx);
        hdr.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        hdr.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.LinearLayout.LayoutParams hdrlp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrlp.bottomMargin = Math.round(12 * d);
        hdr.setLayoutParams(hdrlp);

        android.widget.LinearLayout hdrText = new android.widget.LinearLayout(ctx);
        hdrText.setOrientation(android.widget.LinearLayout.VERTICAL);
        hdrText.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvT = new TextView(ctx);
        tvT.setText(title);
        tvT.setTextColor(ContextCompat.getColor(ctx, R.color.text));
        tvT.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f);
        tvT.setTypeface(null, android.graphics.Typeface.BOLD);
        hdrText.addView(tvT);

        TextView tvS = new TextView(ctx);
        tvS.setText(subtitle);
        tvS.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        tvS.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f);
        hdrText.addView(tvS);
        hdr.addView(hdrText);

        TextView tvHero = new TextView(ctx);
        tvHero.setText(heroValue);
        tvHero.setTextColor(accentColor);
        tvHero.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f);
        tvHero.setTypeface(null, android.graphics.Typeface.BOLD);
        tvHero.setFontFeatureSettings("tnum");
        hdr.addView(tvHero);
        root.addView(hdr);

        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(Math.max(0, Math.min(100, progressPct)));
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(accentColor));
        pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.card2)));
        android.widget.LinearLayout.LayoutParams pblp = new android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.round(6 * d));
        pblp.bottomMargin = Math.round(14 * d);
        pb.setLayoutParams(pblp);
        root.addView(pb);

        for (int i = 0; i < rows.size(); i += 2) {
            String[] a = rows.get(i);
            String[] b = (i + 1 < rows.size()) ? rows.get(i + 1) : new String[]{"", ""};
            addMetricRow(ctx, root, a[0], a[1], b[0], b[1], d);
        }

        dialog.setContentView(root);
        dialog.setOnShowListener(di -> {
            try {
                View bs = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                if (bs != null) {
                    bs.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                    com.google.android.material.bottomsheet.BottomSheetBehavior<View> beh = com.google.android.material.bottomsheet.BottomSheetBehavior.from(bs);
                    beh.setSkipCollapsed(true);
                    beh.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
                }
            } catch (Throwable ignored) {}
        });
        dialog.show();
    }

    private void showBatteryTelemetrySheet() {
        Context ctx = getContext();
        if (ctx == null) return;
        String tech = "Li-ion";
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                String t = bi.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
                if (t != null && !t.trim().isEmpty()) tech = t.trim();
            }
        } catch (Throwable ignored) {}
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[]{"ARUS REALTIME", lastBatCurMa > 0 ? ((lastBatCharging ? "+" : "-") + lastBatCurMa + " mA") : "--"});
        rows.add(new String[]{"DAYA", lastBatWatts > 0.1 ? String.format(java.util.Locale.US, "%.2f W", lastBatWatts) : "--"});
        rows.add(new String[]{"TEGANGAN", lastBatVoltMv > 0 ? String.format(java.util.Locale.US, "%.2f V (%d mV)", lastBatVoltMv / 1000.0, lastBatVoltMv) : "--"});
        rows.add(new String[]{"SUHU BATERAI", lastBatTemp > 0 ? (lastBatTemp + "°C") : "--"});
        rows.add(new String[]{"SUMBER DAYA", lastBatCharging ? lastBatPlug : "Baterai Internal"});
        rows.add(new String[]{"KESEHATAN", lastBatHealth + " · " + tech});
        String sub = (lastBatEst != null && !lastBatEst.isEmpty()) ? lastBatEst : (lastBatCharging ? "Sedang mengisi daya" : "Mode pemakaian normal");
        int col = lastBatCharging ? ContextCompat.getColor(ctx, R.color.blue)
            : (lastBatPct >= 0 && lastBatPct <= 20 ? ContextCompat.getColor(ctx, R.color.red) : ContextCompat.getColor(ctx, R.color.accent));
        showTelemetrySheet(
            "Telemetri Baterai",
            sub,
            lastBatPct >= 0 ? (lastBatPct + "%") : "--",
            Math.max(0, lastBatPct),
            col,
            rows
        );
    }

    private void showStorageTelemetrySheet() {
        Context ctx = getContext();
        if (ctx == null) return;
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[]{"TERPAKAI", String.format(java.util.Locale.US, "%.1f GB", lastStUsedG)});
        rows.add(new String[]{"SISA RUANG", String.format(java.util.Locale.US, "%.1f GB", lastStFreeG)});
        rows.add(new String[]{"KAPASITAS TOTAL", String.format(java.util.Locale.US, "%.0f GB", lastStTotG)});
        rows.add(new String[]{"MEMORI RAM", lastRamTotMb > 0 ? String.format(java.util.Locale.US, "%.1f / %.1f GB", lastRamUsedMb / 1024.0, lastRamTotMb / 1024.0) : "--"});
        String mfg = Build.MANUFACTURER != null ? Build.MANUFACTURER.trim() : "";
        String mdl = Build.MODEL != null ? Build.MODEL.trim() : "";
        String devName = (!mfg.isEmpty() && mdl.toLowerCase(java.util.Locale.US).startsWith(mfg.toLowerCase(java.util.Locale.US)))
            ? mdl : (mfg + " " + mdl).trim();
        rows.add(new String[]{"PERANGKAT", devName});
        rows.add(new String[]{"SISTEM & AKTIF", "Android " + Build.VERSION.RELEASE + " · " + lastUpStr});
        rows.add(new String[]{"HARDWARE / ABI", Build.HARDWARE + " · " + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "--")});
        String procLabel = (lastProcs <= 1 && !com.ilmi.termon.core.RootHandler.isRooted())
            ? "Terbatas (Non-Root)" : (lastProcs > 0 ? (lastProcs + " proses") : "Normal");
        rows.add(new String[]{"PROSES AKTIF", procLabel});
        showTelemetrySheet(
            "Penyimpanan & Sistem",
            "Statistik ruang internal, memori & perangkat",
            lastStPct + "%",
            lastStPct,
            ContextCompat.getColor(ctx, R.color.accent),
            rows
        );
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        dismissActiveSheet();
        handler.removeCallbacks(updateLoop);
        if (pendingReveal != null) {
            handler.removeCallbacks(pendingReveal);
            pendingReveal = null;
        }
        if (statusDotPulse != null) {
            statusDotPulse.cancel();
            statusDotPulse = null;
        }
        if (ioHandler != null) {
            ioHandler.removeCallbacksAndMessages(null);
            ioHandler = null;
        }
        if (ioThread != null) {
            ioThread.quitSafely();
            ioThread = null;
        }
    }

    public void playWelcomeAnimation() {
        if (!isAdded()) return;
        if (dashboardContent instanceof ViewGroup && dashboardContent.getVisibility() == View.VISIBLE) {
            AnimationHelper.welcomePage((ViewGroup) dashboardContent);
        }
        if (tempGraph != null) {
            tempGraph.replayReveal();
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) playWelcomeAnimation();
    }
}
