package com.ilmi.termon.ui.fragment;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.ilmi.termon.NativeBridge;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.BatteryDrainTracker;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.core.ThermalHistoryStore;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.widget.CircularGauge;
import com.ilmi.termon.ui.widget.TemperatureGraph;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;
import com.ilmi.termon.utils.SmartNotifications;
import java.io.BufferedReader;
import java.io.FileReader;
import java.util.List;

public class DashboardFragment extends Fragment {
    private static final long HISTORY_WINDOW_MS = 12L * 3600L * 1000L;
    private static final long MIN_SKELETON_MS = 240L;

    private CircularGauge gaugeCpu, gaugeGpu, gaugeBattery;
    private TemperatureGraph tempGraph;
    private android.widget.ImageView ivGpuTileIcon;
    private TextView gpuFreq, tvGpuTileLabel, cpuFreq, cpuSub, gpuSub, batteryLevel, batterySub, tvBatEstimate, tvBatDetail, tvBatHealthBadge, tvBatSpeed, tvSysMeta, tvStoragePct, tvStorageDetail, tvGraphTitle;
    private ProgressBar pbBatLevel, pbStorage;
    private View skeletonContainer, dashboardContent;
    private boolean firstLoadDone = false;
    private boolean hasCachedData = false;
    private long skeletonShownAtMs = 0L;
    private double emaCurrentMa = 0.0;
    private double emaEstMins = -1.0;
    private int displayedEstMins = -1;
    private long lastEstUpdateMs = 0L;
    private Boolean lastChargingState = null;
    private com.google.android.material.bottomsheet.BottomSheetDialog activeInfoSheet;
    private int lastBatPct = -1;
    private int lastBatTemp = 0;
    private int lastBatVoltMv = 0;
    private int lastBatSignedCurMa = 0;
    private double lastBatWatts = 0.0;
    private boolean lastBatCharging = false;
    private String lastBatPlug = Lang.t("Battery", "Baterai");
    private String lastBatHealth = Lang.t("Good", "Baik");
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
    private Runnable pendingGraphReveal;
    private Runnable pendingRevealRunnable;
    private HandlerThread ioThread;
    private Handler ioHandler;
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

        skeletonContainer = view.findViewById(R.id.skeleton_container);
        dashboardContent = view.findViewById(R.id.dashboard_content);
        if (hasCachedData) {
            firstLoadDone = true;
            if (skeletonContainer != null) skeletonContainer.setVisibility(View.GONE);
            if (dashboardContent != null) {
                dashboardContent.setVisibility(View.VISIBLE);
                dashboardContent.setAlpha(1f);
            }
        } else {
            firstLoadDone = false;
            skeletonShownAtMs = SystemClock.elapsedRealtime();
        }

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
        tvGraphTitle = view.findViewById(R.id.tv_graph_title);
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

        gaugeCpu.setLabel("CPU");
        gaugeGpu.setLabel("GPU");
        gaugeBattery.setLabel("BAT");

        AnimationHelper.attachInteractiveTree(view);
        AnimationHelper.attachCardPress(view.findViewById(R.id.card_gauges));
        AnimationHelper.attachCardPress(view.findViewById(R.id.card_graph));
        AnimationHelper.attachCardPress(cardBat);
        AnimationHelper.attachCardPress(cardSto);
        View scrollView = view.findViewById(R.id.dashboard_scroll);
        if (scrollView != null && dashboardContent instanceof ViewGroup) {
            AnimationHelper.attachScrollReveal(scrollView, (ViewGroup) dashboardContent);
        }
        if (ioThread == null) {
            ioThread = new HandlerThread("termon-dash-io");
            ioThread.start();
            ioHandler = new Handler(ioThread.getLooper());
        }
        seedTemperatureHistory();
        handler.postDelayed(updateLoop, 60L);
    }

    private void seedTemperatureHistory() {
        Context ctx = getContext();
        if (ctx == null || ioHandler == null) return;
        final Context appCtx = ctx.getApplicationContext();
        ioHandler.post(() -> {
            List<ThermalHistoryStore.Sample> samples = ThermalHistoryStore.loadRecent(appCtx, HISTORY_WINDOW_MS);
            boolean hasCpu = false;
            boolean hasGpu = false;
            float[] rawCpu = new float[samples.size()];
            float[] rawGpu = new float[samples.size()];
            long[] rawTs = new long[samples.size()];
            int count = 0;
            for (int i = 0; i < samples.size(); i++) {
                ThermalHistoryStore.Sample s = samples.get(i);
                if (s.cpuTemp > 0f || s.gpuTemp > 0f) {
                    rawCpu[count] = s.cpuTemp > 0f ? s.cpuTemp : 0f;
                    rawGpu[count] = s.gpuTemp > 0f ? s.gpuTemp : 0f;
                    rawTs[count] = s.timestampMs;
                    if (s.cpuTemp > 0f) hasCpu = true;
                    if (s.gpuTemp > 0f) hasGpu = true;
                    count++;
                }
            }
            final float[] cpuArr = new float[count];
            final float[] gpuArr = new float[count];
            final long[] timestamps = new long[count];
            if (count > 0) {
                System.arraycopy(rawCpu, 0, cpuArr, 0, count);
                System.arraycopy(rawGpu, 0, gpuArr, 0, count);
                System.arraycopy(rawTs, 0, timestamps, 0, count);
            }
            final boolean fHasCpu = hasCpu;
            final boolean fHasGpu = hasGpu;
            handler.post(() -> {
                if (!isAdded() || tempGraph == null) return;
                tempGraph.setDualHistory(cpuArr, gpuArr, timestamps);
                if (tvGraphTitle != null) {
                    if (fHasGpu) {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend · CPU & GPU", "Tren Suhu · CPU & GPU"));
                    } else if (fHasCpu) {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend · CPU", "Tren Suhu · CPU"));
                    } else {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend", "Tren Suhu"));
                    }
                }
            });
        });
    }


    @Override
    public void onResume() {
        super.onResume();
        seedTemperatureHistory();
        handler.removeCallbacks(updateLoop);
        handler.postDelayed(updateLoop, 60L);
    }

    @Override
    public void onPause() {
        handler.removeCallbacks(updateLoop);
        super.onPause();
    }

    private void revealContent() {
        hasCachedData = true;
        if (firstLoadDone) return;
        long elapsed = SystemClock.elapsedRealtime() - skeletonShownAtMs;
        long remaining = MIN_SKELETON_MS - elapsed;
        if (remaining > 0L) {
            if (pendingRevealRunnable == null) {
                pendingRevealRunnable = this::performRevealContent;
                handler.postDelayed(pendingRevealRunnable, remaining);
            }
            return;
        }
        performRevealContent();
    }

    private void performRevealContent() {
        pendingRevealRunnable = null;
        if (firstLoadDone) return;
        firstLoadDone = true;
        if (!isAdded() || skeletonContainer == null || dashboardContent == null) return;
        if (dashboardContent instanceof ViewGroup) {
            AnimationHelper.revealFromSkeleton(skeletonContainer, (ViewGroup) dashboardContent);
        } else {
            AnimationHelper.crossFade(skeletonContainer, dashboardContent);
        }
        if (pendingGraphReveal != null) {
            handler.removeCallbacks(pendingGraphReveal);
        }
        pendingGraphReveal = () -> {
            if (!isAdded() || tempGraph == null) return;
            if (dashboardContent != null && dashboardContent.getVisibility() == View.VISIBLE) {
                tempGraph.replayReveal();
            }
        };
        handler.postDelayed(pendingGraphReveal, 240L);
    }


    private String parseCpuKhzToMhz(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        try {
            long khz = Long.parseLong(trimmed.split("\\s+")[0]);
            if (khz > 0L) {
                return (khz / 1000L) + " MHz";
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private String readCpuFreqMhz() {
        try {
            int[] khz = AntiFpsDropEngine.readCpuFreqKhz();
            if (khz != null && khz.length > 0 && khz[0] > 0) {
                return (khz[0] / 1000) + " MHz";
            }
        } catch (Throwable ignored) {}
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"))) {
            String parsed = parseCpuKhzToMhz(br.readLine());
            if (parsed != null) return parsed;
        } catch (Exception ignored) {}
        if (RootHandler.isRooted()) {
            String parsed = parseCpuKhzToMhz(RootHandler.executeCommand("cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq 2>/dev/null"));
            if (parsed != null) return parsed;
        }
        if (ShizukuBridge.isReady()) {
            String parsed = parseCpuKhzToMhz(ShizukuBridge.exec("cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq 2>/dev/null"));
            if (parsed != null) return parsed;
        }
        return "--";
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
            if (temp <= 0 && ShizukuBridge.isReady()) {
                temp = AntiFpsDropEngine.readCpuTempViaShizuku();
            }
            int gpuTemp = ThermalMap.gpuTemp();
            if (gpuTemp <= 0) {
                try { gpuTemp = NativeBridge.readGPUTemp(); } catch (Throwable ignored) {}
            }
            if (gpuTemp <= 0 && ShizukuBridge.isReady()) {
                gpuTemp = AntiFpsDropEngine.readGpuTempViaShizuku();
            }
            int batTemp = ThermalMap.batteryTemp(appCtx);
            if (batTemp <= 0) {
                try { batTemp = NativeBridge.readBatteryTemp(); } catch (Throwable ignored) {}
            }
            final int fTemp = temp;
            final int fGpuTemp = gpuTemp;
            final int fBatTemp = batTemp;
            if (fTemp > 0 || fGpuTemp > 0 || fBatTemp > 0) {
                ThermalHistoryStore.record(
                    appCtx,
                    fTemp > 0 ? (float) fTemp : 0f,
                    fGpuTemp > 0 ? (float) fGpuTemp : 0f,
                    fBatTemp > 0 ? (float) fBatTemp : 0f
                );
            }
            final int cpuPct = AntiFpsDropEngine.readCpuUsagePercent();
            final String freqStr = readCpuFreqMhz();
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
            int signedCurMa = Math.abs(curUa) > 10000 ? (curUa / 1000) : curUa;
            int curMa = Math.abs(signedCurMa);
            String curSign = signedCurMa > 0 ? "+" : (signedCurMa < 0 ? "-" : (charging ? "+" : "-"));
            int plugged = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) : 0;
            String plugType = plugged == BatteryManager.BATTERY_PLUGGED_AC ? "AC"
                : (plugged == BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                : (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? Lang.t(appCtx, "Wireless", "Nirkabel") : ""));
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
            final String fHealthLabel = health == BatteryManager.BATTERY_HEALTH_OVERHEAT ? Lang.t(appCtx, "Overheat", "Panas")
                : (health == BatteryManager.BATTERY_HEALTH_COLD ? Lang.t(appCtx, "Cold", "Dingin")
                : (health == BatteryManager.BATTERY_HEALTH_DEAD ? Lang.t(appCtx, "Weak", "Lemah") : Lang.t(appCtx, "Good", "Baik")));

            int rawEstMins = -1;
            if (charging) {
                if (pct < 100) {
                    if (osChargeMs > 60000L) {
                        rawEstMins = (int) Math.round(osChargeMs / 60000.0);
                    } else if (smoothMa >= 150 && chargeCounterUah > 100000L && pct > 0 && signedCurMa >= 0) {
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
                    estLine = Lang.t(appCtx, "Battery full (100%)", "Baterai penuh (100%)");
                } else if (displayedEstMins > 0) {
                    estLine = displayedEstMins >= 60
                        ? (Lang.t(appCtx, "Full ~", "Penuh ~") + (displayedEstMins / 60) + Lang.t(appCtx, "h ", " jam ") + (displayedEstMins % 60) + Lang.t(appCtx, "m", " mnt"))
                        : (Lang.t(appCtx, "Full ~", "Penuh ~") + displayedEstMins + Lang.t(appCtx, " min", " menit"));
                } else {
                    estLine = Lang.t(appCtx, "Charging (", "Mengisi daya (") + (pct >= 0 ? pct + "%" : "--") + ")";
                }
            } else {
                if (displayedEstMins > 0) {
                    estLine = displayedEstMins >= 60
                        ? (Lang.t(appCtx, "Est. ~", "Estimasi ~") + (displayedEstMins / 60) + Lang.t(appCtx, "h ", " jam ") + (displayedEstMins % 60) + Lang.t(appCtx, "m", " mnt"))
                        : (Lang.t(appCtx, "Est. ~", "Estimasi ~") + displayedEstMins + Lang.t(appCtx, " min", " menit"));
                    if (measuredPctHr > 0.3) {
                        estLine += String.format(java.util.Locale.US, Lang.t(appCtx, " (%.1f%%/hr)", " (%.1f%%/jam)"), measuredPctHr);
                    }
                } else {
                    estLine = Lang.t(appCtx, "Collecting usage data · ", "Mengumpulkan data pemakaian · ") + (pct >= 0 ? pct + "%" : "--");
                }
            }

            double watts = (voltMv > 0 && curMa > 0) ? ((voltMv / 1000.0) * curMa) / 1000.0 : 0.0;
            StringBuilder detSb = new StringBuilder();
            if (charging) {
                if (!plugType.isEmpty()) detSb.append(Lang.t(appCtx, "Source ", "Sumber ")).append(plugType).append(" · ");
                if (curMa > 0) detSb.append(curSign).append(curMa).append(" mA");
                if (watts > 0.2) {
                    if (detSb.length() > 0 && !detSb.toString().endsWith("· ")) detSb.append(" · ");
                    detSb.append(String.format(java.util.Locale.US, "%s%.1fW", curSign, watts));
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
                        detSb.append(String.format(java.util.Locale.US, " · %s%dmA (%.1fW)", curSign, curMa, watts));
                    }
                }
                if (fBatTemp > 0) {
                    if (detSb.length() > 0) detSb.append(" · ");
                    detSb.append(Lang.t(appCtx, "Temp ", "Suhu ")).append(fBatTemp).append("°C");
                }
            }

            String speedTxt;
            if (charging) {
                String srcTag = plugType.isEmpty() ? "" : (plugType + " · ");
                if (pct >= 100) speedTxt = srcTag + Lang.t(appCtx, "Full", "Penuh");
                else if (signedCurMa < 0 && watts > 0.5) speedTxt = String.format(java.util.Locale.US, "%s-%.1fW", srcTag, watts);
                else if (watts >= 15.0) speedTxt = String.format(java.util.Locale.US, "%sFast %.1fW", srcTag, watts);
                else if (watts > 0.5) speedTxt = String.format(java.util.Locale.US, "%s%.1fW", srcTag, watts);
                else speedTxt = srcTag + Lang.t(appCtx, "Charging", "Mengisi");
            } else {
                speedTxt = watts > 0.3 ? String.format(java.util.Locale.US, Lang.t(appCtx, "Power %.1fW", "Daya %.1fW"), watts) : Lang.t(appCtx, "Battery", "Baterai");
            }
            final double fWatts = watts;
            final String fSpeedTxt = speedTxt;
            final int fVoltMv = voltMv;
            final int fSignedCurMa = signedCurMa;
            final String fPlugType = plugType.isEmpty() ? Lang.t(appCtx, "Battery", "Baterai") : plugType;

            int stPct = 0;
            double stUsedG = 0.0;
            double stTotG = 0.0;
            double stFreeG = 0.0;
            String stDet = Lang.t(appCtx, "Unavailable", "Tidak terbaca");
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
                    stDet = String.format(java.util.Locale.US, Lang.t(appCtx, "%.1f / %.0f GB · %.1f GB free", "%.1f / %.0f GB · Sisa %.1f GB"), stUsedG, stTotG, stFreeG);
                }
            } catch (Throwable ignored) {}
            final int fStPct = stPct;
            final double fStUsedG = stUsedG;
            final double fStTotG = stTotG;
            final double fStFreeG = stFreeG;
            final String fStDet = stDet;
            long upMin = SystemClock.elapsedRealtime() / 60000L;
            String upStr = upMin >= 60L ? ((upMin / 60L) + Lang.t(appCtx, "h ", "j ") + (upMin % 60L) + "m") : (upMin + "m");
            final String fUpStr = upStr;
            final String fSysMeta = "Android " + Build.VERSION.RELEASE + " · " + upStr;
            final String fEstLine = estLine;
            String compactBatDet;
            if (curMa > 0 && voltMv > 0) {
                compactBatDet = String.format(java.util.Locale.US, "%s%d mA · %.2fV", curSign, curMa, voltMv / 1000.0);
            } else if (voltMv > 0) {
                compactBatDet = String.format(java.util.Locale.US, "%.2fV · %d°C", voltMv / 1000.0, fBatTemp);
            } else {
                compactBatDet = detSb.length() > 0 ? detSb.toString() : Lang.t(appCtx, "Tap for details", "Ketuk untuk detail");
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
                if (fTemp > 0 || fGpuTemp > 0) {
                    tempGraph.addDualDataPoint(
                        fTemp > 0 ? (float) fTemp : 0f,
                        fGpuTemp > 0 ? (float) fGpuTemp : 0f
                    );
                }
                if (tvGraphTitle != null) {
                    if (tempGraph.hasGpuData() || fGpuTemp > 0) {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend · CPU & GPU", "Tren Suhu · CPU & GPU"));
                    } else if (tempGraph.hasCpuData() || fTemp > 0) {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend · CPU", "Tren Suhu · CPU"));
                    } else {
                        tvGraphTitle.setText(Lang.t(appCtx, "Temp Trend", "Tren Suhu"));
                    }
                }

                cpuFreq.setText(cpuPct >= 0 ? (cpuPct + "%") : freqStr);
                if (cpuSub != null) cpuSub.setText(freqStr);

                if (gpuPct >= 0) {
                    if (tvGpuTileLabel != null) tvGpuTileLabel.setText("GPU");
                    if (ivGpuTileIcon != null) ivGpuTileIcon.setImageResource(R.drawable.ic_tel_gpu);
                    gpuFreq.setText(gpuPct + "%");
                    if (gpuSub != null) gpuSub.setText(gF[0] > 0 ? (gF[0] + " MHz") : Lang.t(appCtx, "GPU Load", "Beban GPU"));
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
                    if (gpuSub != null) gpuSub.setText(Lang.t(appCtx, "Locked", "Terkunci"));
                }

                if (fPct >= 0) {
                    batteryLevel.setText(fPct + "%");
                } else {
                    batteryLevel.setText(R.string.default_battery_pct);
                }
                if (batterySub != null) batterySub.setText(fCharging ? Lang.t(appCtx, "Charging", "Mengisi") : fHealthLabel);
                if (tvBatEstimate != null) tvBatEstimate.setText(fEstLine);
                if (tvBatDetail != null) tvBatDetail.setText(fDetLine);
                lastBatPct = fPct;
                lastBatTemp = fBatTemp;
                lastBatVoltMv = fVoltMv;
                lastBatSignedCurMa = fSignedCurMa;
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
                        ? (fPct >= 100 ? Lang.t(appCtx, "FULL", "PENUH") : (fWatts >= 15.0 ? "FAST" : Lang.t(appCtx, "CHG", "CAS")))
                        : fHealthLabel);
                    tvBatHealthBadge.setBackgroundResource(R.drawable.bg_termon_tel_tile);
                    tvBatHealthBadge.setTextColor(ContextCompat.getColor(getContext(), fCharging ? R.color.blue : R.color.text));
                }
                if (tvBatSpeed != null) {
                    tvBatSpeed.setText(fSpeedTxt);
                    tvBatSpeed.setTextColor(ContextCompat.getColor(getContext(), R.color.text_secondary));
                }
                if (pbBatLevel != null && fPct >= 0) {
                    AnimationHelper.animateProgress(pbBatLevel, fPct);
                    pbBatLevel.setProgressTintList(ColorStateList.valueOf(
                        fCharging ? ContextCompat.getColor(getContext(), R.color.blue)
                            : (fPct <= 20 ? ContextCompat.getColor(getContext(), R.color.red) : ContextCompat.getColor(getContext(), R.color.accent))
                    ));
                }
                if (tvSysMeta != null) tvSysMeta.setText(fSysMeta);
                if (tvStoragePct != null) tvStoragePct.setText(fStPct + "%");
                if (tvStorageDetail != null) tvStorageDetail.setText(fStDet);
                if (pbStorage != null) AnimationHelper.animateProgress(pbStorage, fStPct);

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
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ContextCompat.getColor(ctx, R.color.card));
        bg.setCornerRadii(new float[]{20 * d, 20 * d, 20 * d, 20 * d, 0, 0, 0, 0});
        root.setBackground(bg);

        View handle = new View(ctx);
        GradientDrawable hbg = new GradientDrawable();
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
        pb.setProgressTintList(ColorStateList.valueOf(accentColor));
        pb.setProgressBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.card2)));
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
        int absCurMa = Math.abs(lastBatSignedCurMa);
        String sheetCurSign = lastBatSignedCurMa > 0 ? "+" : (lastBatSignedCurMa < 0 ? "-" : (lastBatCharging ? "+" : "-"));
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[]{Lang.t(ctx, "LIVE CURRENT", "ARUS REALTIME"), absCurMa > 0 ? (sheetCurSign + absCurMa + " mA") : "--"});
        rows.add(new String[]{Lang.t(ctx, "POWER", "DAYA"), lastBatWatts > 0.1 ? String.format(java.util.Locale.US, "%.2f W", lastBatWatts) : "--"});
        rows.add(new String[]{Lang.t(ctx, "VOLTAGE", "TEGANGAN"), lastBatVoltMv > 0 ? String.format(java.util.Locale.US, "%.2f V (%d mV)", lastBatVoltMv / 1000.0, lastBatVoltMv) : "--"});
        rows.add(new String[]{Lang.t(ctx, "BATTERY TEMP", "SUHU BATERAI"), lastBatTemp > 0 ? (lastBatTemp + "°C") : "--"});
        rows.add(new String[]{Lang.t(ctx, "POWER SOURCE", "SUMBER DAYA"), lastBatCharging ? lastBatPlug : Lang.t(ctx, "Internal Battery", "Baterai Internal")});
        rows.add(new String[]{Lang.t(ctx, "HEALTH", "KESEHATAN"), lastBatHealth + " · " + tech});
        String sub = (lastBatEst != null && !lastBatEst.isEmpty()) ? lastBatEst : (lastBatCharging ? Lang.t(ctx, "Charging", "Sedang mengisi daya") : Lang.t(ctx, "Normal usage mode", "Mode pemakaian normal"));
        int col = lastBatCharging ? ContextCompat.getColor(ctx, R.color.blue)
            : (lastBatPct >= 0 && lastBatPct <= 20 ? ContextCompat.getColor(ctx, R.color.red) : ContextCompat.getColor(ctx, R.color.accent));
        showTelemetrySheet(
            Lang.t(ctx, "Battery Telemetry", "Telemetri Baterai"),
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
        rows.add(new String[]{Lang.t(ctx, "USED", "TERPAKAI"), String.format(java.util.Locale.US, "%.1f GB", lastStUsedG)});
        rows.add(new String[]{Lang.t(ctx, "FREE SPACE", "SISA RUANG"), String.format(java.util.Locale.US, "%.1f GB", lastStFreeG)});
        rows.add(new String[]{Lang.t(ctx, "TOTAL CAPACITY", "KAPASITAS TOTAL"), String.format(java.util.Locale.US, "%.0f GB", lastStTotG)});
        rows.add(new String[]{Lang.t(ctx, "RAM MEMORY", "MEMORI RAM"), lastRamTotMb > 0 ? String.format(java.util.Locale.US, "%.1f / %.1f GB", lastRamUsedMb / 1024.0, lastRamTotMb / 1024.0) : "--"});
        String mfg = Build.MANUFACTURER != null ? Build.MANUFACTURER.trim() : "";
        String mdl = Build.MODEL != null ? Build.MODEL.trim() : "";
        String devName = (!mfg.isEmpty() && mdl.toLowerCase(java.util.Locale.US).startsWith(mfg.toLowerCase(java.util.Locale.US)))
            ? mdl : (mfg + " " + mdl).trim();
        rows.add(new String[]{Lang.t(ctx, "DEVICE", "PERANGKAT"), devName});
        rows.add(new String[]{Lang.t(ctx, "SYSTEM & UPTIME", "SISTEM & AKTIF"), "Android " + Build.VERSION.RELEASE + " · " + lastUpStr});
        rows.add(new String[]{"HARDWARE / ABI", Build.HARDWARE + " · " + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "--")});
        String procLabel = (lastProcs <= 1 && !RootHandler.isRooted())
            ? Lang.t(ctx, "Limited (Non-Root)", "Terbatas (Non-Root)") : (lastProcs > 0 ? (lastProcs + Lang.t(ctx, " processes", " proses")) : "Normal");
        rows.add(new String[]{Lang.t(ctx, "ACTIVE PROCESSES", "PROSES AKTIF"), procLabel});
        showTelemetrySheet(
            Lang.t(ctx, "Storage & System", "Penyimpanan & Sistem"),
            Lang.t(ctx, "Internal storage, memory & device stats", "Statistik ruang internal, memori & perangkat"),
            lastStPct + "%",
            lastStPct,
            ContextCompat.getColor(ctx, R.color.accent),
            rows
        );
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        firstLoadDone = false;
        dismissActiveSheet();
        handler.removeCallbacks(updateLoop);
        if (pendingRevealRunnable != null) {
            handler.removeCallbacks(pendingRevealRunnable);
            pendingRevealRunnable = null;
        }
        if (pendingGraphReveal != null) {
            handler.removeCallbacks(pendingGraphReveal);
            pendingGraphReveal = null;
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
