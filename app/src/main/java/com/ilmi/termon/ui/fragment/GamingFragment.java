package com.ilmi.termon.ui.fragment;

import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import com.ilmi.termon.core.RootHandler;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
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
import com.ilmi.termon.agent.UserActionTracker;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.ChargingManager;
import com.ilmi.termon.core.TermonModuleManager;
import com.ilmi.termon.core.ThermalMap;
import com.ilmi.termon.monitor.FloatingMonitorService;
import com.ilmi.termon.tile.GamingTile;
import com.ilmi.termon.core.GPUManager;
import com.ilmi.termon.core.GovernorEngine;
import com.ilmi.termon.core.NetworkManager;
import android.content.Intent;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.widget.TelemetryArcView;
import com.ilmi.termon.utils.HapticFeedback;

public class GamingFragment extends Fragment {
    private SwitchMaterial switchGaming, switchChargeLimit, switchChargeAlarm, switchGpuBoost, switchAllCores, switchAutoExitSmart;
    private TextView btnAlarm75, btnAlarm80, btnAlarm85, btnAlarm90;
    private View rowChargeLimitPills, rowChargeAlarmPills;
    private boolean syncingSidebar = false;
    private MaterialButton btnRunOptimizer, btnOptNetwork, btnOptIo, btnOptRam;
    private TextView tvOptimizerStatus, tvActiveProfileBadge, tvGamingHeadline, tvGamingTelemetry, tvGamingRamTelemetry;
    private TextView btnModeSmart, btnModeEco, btnModeBalanced, btnModeTurbo, btnHz60, btnHz120, btnLimit80, btnLimit85, btnLimit90, tvGameResStatus, badgeGameResCount, tvGameDeckStatus, badgeGameDeckCount, tvPermCheckStatus, badgePermCheck;
    private View cardGameResolution, cardGameDeck, cardPermCheck, cardOpenGameSpace;
    private int panelMaxHz = 60;
    private TelemetryArcView gamingGauge;
    private ProgressBar optProgressBar;
    private View skeletonGaming, gamingContent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int activeMode = ProfileState.MODE_BALANCED;
    private boolean bindingSwitches = false;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = (sp, key) -> handler.post(() -> {
        if (!isAdded()) return;
        syncSwitchesFromState();
        applyProfile(ProfileState.getMode(getContext()), false);
    });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_gaming, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        skeletonGaming = view.findViewById(R.id.skeleton_gaming);
        gamingContent = view.findViewById(R.id.gamingRootContainer);
        ViewGroup root = (ViewGroup) gamingContent;
        switchGaming = view.findViewById(R.id.switchGaming);
        switchChargeLimit = view.findViewById(R.id.switchChargeLimit);
        switchGpuBoost = view.findViewById(R.id.switchGpuBoost);
        switchAllCores = view.findViewById(R.id.switchAllCores);
        btnRunOptimizer = view.findViewById(R.id.btn_run_optimizer);
        btnOptNetwork = null;
        btnOptIo = null;
        btnOptRam = null;
        tvOptimizerStatus = view.findViewById(R.id.tv_optimizer_status);
        tvActiveProfileBadge = view.findViewById(R.id.tvActiveProfileBadge);
        tvGamingHeadline = view.findViewById(R.id.tvGamingHeadline);
        tvGamingTelemetry = view.findViewById(R.id.tvGamingTelemetry);
        tvGamingRamTelemetry = view.findViewById(R.id.tvGamingRamTelemetry);
        btnModeSmart = view.findViewById(R.id.btnModeSmart);
        btnModeEco = view.findViewById(R.id.btnModeEco);
        btnModeBalanced = view.findViewById(R.id.btnModeBalanced);
        btnModeTurbo = view.findViewById(R.id.btnModeTurbo);
        btnHz60 = view.findViewById(R.id.btnHz60);
        btnHz120 = view.findViewById(R.id.btnHz120);
        btnLimit80 = view.findViewById(R.id.btnLimit80);
        btnLimit85 = view.findViewById(R.id.btnLimit85);
        btnLimit90 = view.findViewById(R.id.btnLimit90);
        cardOpenGameSpace = view.findViewById(R.id.cardOpenGameSpace);
        if (cardOpenGameSpace != null) {
            AnimationHelper.attachPressScale(cardOpenGameSpace);
            cardOpenGameSpace.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                startActivity(new Intent(requireContext(), com.ilmi.termon.ui.GameSpaceActivity.class));
            });
        }
        cardGameDeck = view.findViewById(R.id.cardGameDeck);
        tvGameDeckStatus = view.findViewById(R.id.tvGameDeckStatus);
        badgeGameDeckCount = view.findViewById(R.id.badgeGameDeckCount);
        switchAutoExitSmart = view.findViewById(R.id.switchAutoExitSmart);
        cardPermCheck = view.findViewById(R.id.cardPermCheck);
        tvPermCheckStatus = view.findViewById(R.id.tvPermCheckStatus);
        badgePermCheck = view.findViewById(R.id.badgePermCheck);
        cardGameResolution = view.findViewById(R.id.cardGameResolution);
        tvGameResStatus = view.findViewById(R.id.tvGameResStatus);
        badgeGameResCount = view.findViewById(R.id.badgeGameResCount);
        panelMaxHz = com.ilmi.termon.core.ShizukuBridge.getPanelMaxRefreshHz(getContext());
        if (btnHz120 != null) {
            if (panelMaxHz <= 65) {
                btnHz120.setVisibility(View.GONE);
            } else {
                btnHz120.setVisibility(View.VISIBLE);
                btnHz120.setText(panelMaxHz + " Hz");
            }
        }
        setupGameDeckAndPermCards();
        setupGameResolutionCard();
        gamingGauge = view.findViewById(R.id.gamingGauge);
        optProgressBar = view.findViewById(R.id.optProgressBar);

        AnimationHelper.animateCards(root);
        AnimationHelper.attachInteractiveTree(root);
        if (gamingContent instanceof ViewGroup && gamingContent.getParent() instanceof View) {
            AnimationHelper.attachScrollReveal((View) gamingContent.getParent(), (ViewGroup) gamingContent);
        }
        AnimationHelper.attachPressScale(btnRunOptimizer);
        AnimationHelper.attachPressScale(btnOptNetwork);
        AnimationHelper.attachPressScale(btnOptIo);
        AnimationHelper.attachPressScale(btnOptRam);
        AnimationHelper.attachPressScale(btnModeSmart);
        AnimationHelper.attachPressScale(btnModeEco);
        AnimationHelper.attachPressScale(btnModeBalanced);
        AnimationHelper.attachPressScale(btnModeTurbo);
        AnimationHelper.attachPressScale(btnHz60);
        AnimationHelper.attachPressScale(btnHz120);
        AnimationHelper.attachPressScale(btnLimit80);
        AnimationHelper.attachPressScale(btnLimit85);
        AnimationHelper.attachPressScale(btnLimit90);
        AnimationHelper.attachPressScale(cardPermCheck);

        SharedPreferences hzPrefs = requireContext().getSharedPreferences("termon_hz_prefs", Context.MODE_PRIVATE);
        updateHzPillsUi(RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady());
        if (btnHz60 != null) {
            btnHz60.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    android.widget.Toast.makeText(requireContext(), "Butuh Shizuku atau Root untuk ubah Refresh Rate", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                btnHz60.setBackgroundResource(R.drawable.active_pill_bg);
                btnHz60.setTextColor(ContextCompat.getColor(requireContext(), R.color.bg));
                if (btnHz120 != null) {
                    btnHz120.setBackgroundResource(R.drawable.badge_bg);
                    btnHz120.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
                }
                new Thread(() -> { try { com.ilmi.termon.core.AdaptiveRefresh.hz60(); } catch (Throwable ignored) {} }).start();
                hzPrefs.edit().putInt("refresh_hz", 60).apply();
                ProfileState.syncAllSurfaces(requireContext());
                AnimationHelper.pulse(btnHz60);
                
            });
        }
        if (btnHz120 != null) {
            btnHz120.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    android.widget.Toast.makeText(requireContext(), "Butuh Shizuku atau Root untuk ubah Refresh Rate", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                btnHz120.setBackgroundResource(R.drawable.active_pill_bg);
                btnHz120.setTextColor(ContextCompat.getColor(requireContext(), R.color.bg));
                if (btnHz60 != null) {
                    btnHz60.setBackgroundResource(R.drawable.badge_bg);
                    btnHz60.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
                }
                final int targetHighHz = panelMaxHz > 65 ? panelMaxHz : 60;
                new Thread(() -> { try { com.ilmi.termon.core.AdaptiveRefresh.setRate(targetHighHz); } catch (Throwable ignored) {} }).start();
                hzPrefs.edit().putInt("refresh_hz", targetHighHz).apply();
                ProfileState.syncAllSurfaces(requireContext());
                AnimationHelper.pulse(btnHz120);
                
            });
        }

        syncSwitchesFromState();

        btnModeSmart.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            ProfileState.setSmartModeEnabled(v.getContext(), true);
            applyProfile(ProfileState.MODE_BALANCED, true);
        });
        btnModeEco.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            ProfileState.setSmartModeEnabled(v.getContext(), false);
            applyProfile(ProfileState.MODE_COOL, true);
        });
        btnModeBalanced.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            ProfileState.setSmartModeEnabled(v.getContext(), false);
            applyProfile(ProfileState.MODE_BALANCED, true);
        });
        btnModeTurbo.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            ProfileState.setSmartModeEnabled(v.getContext(), false);
            applyProfile(ProfileState.MODE_TURBO, true);
        });

        rowChargeLimitPills = view.findViewById(R.id.rowChargeLimitPills);
        rowChargeAlarmPills = view.findViewById(R.id.rowChargeAlarmPills);
        syncPrivilegeUi();
        updateLimitPillsUi(ChargingManager.getChargeLimitPercent(requireContext()));
        switchChargeAlarm = view.findViewById(R.id.switchChargeAlarm);
        btnAlarm75 = view.findViewById(R.id.btnAlarm75);
        btnAlarm80 = view.findViewById(R.id.btnAlarm80);
        btnAlarm85 = view.findViewById(R.id.btnAlarm85);
        btnAlarm90 = view.findViewById(R.id.btnAlarm90);
        if (switchChargeAlarm != null) {
            switchChargeAlarm.setChecked(com.ilmi.termon.core.DailyPerfEngine.isChargeAlarmEnabled(requireContext()));
            switchChargeAlarm.setOnCheckedChangeListener((v2, checked) -> {
                if (bindingSwitches) return;
                HapticFeedback.tap(v2);
                Context c2 = getContext();
                if (c2 == null) return;
                com.ilmi.termon.core.DailyPerfEngine.setChargeAlarmEnabled(c2, checked);
                updateAlarmPillsUi(com.ilmi.termon.core.DailyPerfEngine.getChargeAlarmPct(c2));
            });
        }
        updateAlarmPillsUi(com.ilmi.termon.core.DailyPerfEngine.getChargeAlarmPct(requireContext()));
        View.OnClickListener alarmPillClick = v2 -> {
            HapticFeedback.tap(v2);
            Context c2 = getContext();
            if (c2 == null) return;
            int id = v2.getId();
            int pct = id == R.id.btnAlarm75 ? 75 : (id == R.id.btnAlarm85 ? 85 : (id == R.id.btnAlarm90 ? 90 : 80));
            com.ilmi.termon.core.DailyPerfEngine.setChargeAlarmPct(c2, pct);
            updateAlarmPillsUi(pct);
        };
        if (btnAlarm75 != null) { AnimationHelper.attachPressScale(btnAlarm75); btnAlarm75.setOnClickListener(alarmPillClick); }
        if (btnAlarm80 != null) { AnimationHelper.attachPressScale(btnAlarm80); btnAlarm80.setOnClickListener(alarmPillClick); }
        if (btnAlarm85 != null) { AnimationHelper.attachPressScale(btnAlarm85); btnAlarm85.setOnClickListener(alarmPillClick); }
        if (btnAlarm90 != null) { AnimationHelper.attachPressScale(btnAlarm90); btnAlarm90.setOnClickListener(alarmPillClick); }
        View.OnClickListener limitClick = v -> {
            HapticFeedback.tap(v);
            Context c = getContext();
            if (c == null) return;
            if (!RootHandler.isRooted()) {
                android.widget.Toast.makeText(c, "Batas Cas memerlukan akses Root", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            int pct = v.getId() == R.id.btnLimit85 ? 85 : (v.getId() == R.id.btnLimit90 ? 90 : 80);
            ChargingManager.setChargeLimitPercent(c, pct);
            updateLimitPillsUi(pct);
            
        };
        if (btnLimit80 != null) { AnimationHelper.attachPressScale(btnLimit80); btnLimit80.setOnClickListener(limitClick); }
        if (btnLimit85 != null) { AnimationHelper.attachPressScale(btnLimit85); btnLimit85.setOnClickListener(limitClick); }
        if (btnLimit90 != null) { AnimationHelper.attachPressScale(btnLimit90); btnLimit90.setOnClickListener(limitClick); }

        if (switchChargeLimit != null) {
            switchChargeLimit.setOnCheckedChangeListener((v, checked) -> {
                if (bindingSwitches) return;
                Context c = getContext();
                if (c == null) return;
                HapticFeedback.tap(v);
                if (checked && !RootHandler.isRooted()) {
                    bindingSwitches = true;
                    switchChargeLimit.setChecked(false);
                    bindingSwitches = false;
                    android.widget.Toast.makeText(c, "Batas Cas memerlukan akses Root", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                ChargingManager.setChargeLimitEnabled(c, checked);
                int pct = ChargingManager.getChargeLimitPercent(c);
                updateLimitPillsUi(pct);
            });
        }
        switchGaming.setOnCheckedChangeListener((v, checked) -> {
            if (bindingSwitches) return;
            HapticFeedback.tap(v);
            Context ctx = getContext();
            if (ctx == null) return;
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && !nm.isNotificationPolicyAccessGranted()) {
                bindingSwitches = true;
                switchGaming.setChecked(false);
                bindingSwitches = false;
                
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                } catch (Throwable ignored) {}
                return;
            }
            ProfileState.setGamingBoostEnabled(ctx, checked);
            ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE).edit().putBoolean("dnd_blocked", checked).apply();
            if (nm != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                try {
                    nm.setInterruptionFilter(checked ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
                } catch (Throwable ignored) {}
            }
            ProfileState.syncAllSurfaces(ctx);
            
        });

        switchGpuBoost.setOnCheckedChangeListener((v, checked) -> {
            if (syncingSidebar) return;
            if (bindingSwitches) return;
            HapticFeedback.tap(v);
            Context ctx = getContext();
            if (ctx == null) return;
            if (checked && !android.provider.Settings.canDrawOverlays(ctx)) {
                bindingSwitches = true;
                switchGpuBoost.setChecked(false);
                bindingSwitches = false;
                
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.getPackageName())));
                return;
            }
            ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE).edit().putBoolean("sidebar_enabled", checked).apply();
            com.ilmi.termon.monitor.FloatingMonitorService.sidebarRunning = checked;
            com.ilmi.termon.monitor.FloatingMonitorService.sSidebarActive = checked;
            Intent svc = new Intent(ctx, com.ilmi.termon.monitor.FloatingMonitorService.class);
            svc.putExtra(com.ilmi.termon.monitor.FloatingMonitorService.EXTRA_SHOW_SIDEBAR, checked);
            if (checked || com.ilmi.termon.monitor.FloatingMonitorService.hudRunning) {
                ContextCompat.startForegroundService(ctx, svc);
            } else {
                ctx.stopService(svc);
            }
            GamingTile.requestSync(ctx);
            ProfileState.syncAllSurfaces(ctx);
            
        });

        switchAllCores.setOnCheckedChangeListener((v, checked) -> {
            if (bindingSwitches) return;
            HapticFeedback.tap(v);
            Context ctx = getContext();
            if (ctx == null) return;
            if (checked && !RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                bindingSwitches = true;
                switchAllCores.setChecked(false);
                bindingSwitches = false;
                android.widget.Toast.makeText(ctx, "Aktifkan Shizuku atau Root untuk Stabilitas FPS", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            ProfileState.setAllCoresEnabled(ctx, checked);
            ctx.getSharedPreferences("termon_gaming_prefs", Context.MODE_PRIVATE).edit().putBoolean("fps_stability_lock", checked).apply();
            ProfileState.syncAllSurfaces(ctx);
            new Thread(() -> {
                boolean ok = com.ilmi.termon.core.AntiFpsDropEngine.applyGameStability(ctx, checked);
                if (!ok && checked) {
                    ProfileState.setAllCoresEnabled(ctx, false);
                    ctx.getSharedPreferences("termon_gaming_prefs", Context.MODE_PRIVATE).edit().putBoolean("fps_stability_lock", false).apply();
                    ProfileState.syncAllSurfaces(ctx);
                    handler.post(() -> {
                        if (!isAdded()) return;
                        bindingSwitches = true;
                        switchAllCores.setChecked(false);
                        bindingSwitches = false;
                        android.widget.Toast.makeText(ctx, "Gagal menerapkan Stabilitas FPS (cek Shizuku/Root)", android.widget.Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        });

        btnRunOptimizer.setOnClickListener(v -> {
            Context c = getContext();
            if (c == null) return;
            if (!RootHandler.isRooted()) {
                btnRunOptimizer.setEnabled(false);
                tvOptimizerStatus.setText("Membersihkan RAM & cache aplikasi...");
                AnimationHelper.animateProgress(optProgressBar, 45);
                new Thread(() -> {
                    final String msg = AntiFpsDropEngine.runQuickMemoryAndTrim(c);
                    handler.postDelayed(() -> {
                        if (!isAdded()) return;
                        AnimationHelper.animateProgress(optProgressBar, 100);
                        btnRunOptimizer.setEnabled(true);
                        tvOptimizerStatus.setText(msg);
                        AnimationHelper.pulse(tvOptimizerStatus);
                        updateTelemetryBanner();
                        
                    }, 280L);
                }).start();
            } else {
                runAsyncOptimization("Mengoptimasi jaringan, I/O & memori...", () -> {
                    com.ilmi.termon.RootShell.cmd("sync; echo 2 > /proc/sys/vm/drop_caches 2>/dev/null; for b in /sys/block/mmcblk* /sys/block/sd* /sys/block/dm-*; do [ -d \"$b/queue\" ] || continue; echo 128 > \"$b/queue/read_ahead_kb\" 2>/dev/null; echo 0 > \"$b/queue/iostats\" 2>/dev/null; echo 0 > \"$b/queue/add_random\" 2>/dev/null; done; am kill-all 2>/dev/null; true");
                    NetworkManager.gaming();
                    AntiFpsDropEngine.runQuickMemoryAndTrim(c);
                }, "Kernel, I/O & RAM selesai dioptimasi");
            }
        });

        if (btnOptNetwork != null) btnOptNetwork.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            Context ctx = getContext();
            if (ctx == null) return;
            boolean next = !ProfileState.isTcpBbrEnabled(ctx);
            ProfileState.setTcpBbrEnabled(ctx, next);
            updateTcpBbrButtonUi(next, true);
            String working = next ? "Mengaktifkan TCP/BBR low-latency..." : "Mengembalikan jaringan standar...";
            String done = next ? "TCP/BBR Aktif (latensi rendah)" : "TCP/BBR Nonaktif (standar)";
            runAsyncOptimization(working, () -> {
                try {
                    if (next) {
                        NetworkManager.gaming();
                        TermonModuleManager.applyNetworkBoost(ctx, true);
                    } else {
                        NetworkManager.idle();
                        TermonModuleManager.applyNetworkBoost(ctx, false);
                    }
                } catch (Throwable ignored) {}
            }, done);
        });

        if (btnOptIo != null) btnOptIo.setOnClickListener(v -> runAsyncOptimization("Menyetel storage I/O scheduler...", () -> {
            com.ilmi.termon.RootShell.cmd("for b in /sys/block/mmcblk* /sys/block/sd* /sys/block/dm-*; do [ -d \"$b/queue\" ] || continue; echo 128 > \"$b/queue/read_ahead_kb\" 2>/dev/null; echo 0 > \"$b/queue/iostats\" 2>/dev/null; echo 0 > \"$b/queue/add_random\" 2>/dev/null; done; true");
        }, "Storage I/O scheduler disetel"));

        if (btnOptRam != null) btnOptRam.setOnClickListener(v -> {
            Context cRam = getContext();
            runAsyncOptimization("Membersihkan RAM & latar...", () -> {
                com.ilmi.termon.RootShell.cmd("sync; echo 2 > /proc/sys/vm/drop_caches 2>/dev/null; am kill-all 2>/dev/null; true");
                if (cRam != null) {
                    AntiFpsDropEngine.runQuickMemoryAndTrim(cRam);
                }
            }, "RAM dibersihkan & aplikasi latar dibekukan");
        });

        applyProfile(ProfileState.getMode(getContext()), false);
        handler.postDelayed(() -> {
            if (!isAdded()) return;
            if (gamingContent instanceof ViewGroup) {
                AnimationHelper.revealFromSkeleton(skeletonGaming, (ViewGroup) gamingContent);
            } else {
                AnimationHelper.crossFade(skeletonGaming, gamingContent);
            }
        }, 520L);
    }

    private void updateTcpBbrButtonUi(boolean active, boolean animate) {
        Context ctx = getContext();
        if (ctx == null || btnOptNetwork == null) return;
        btnOptNetwork.setText(active ? "TCP/BBR: ON" : "TCP/BBR: OFF");
        if (active) {
            btnOptNetwork.setBackgroundTintList(ContextCompat.getColorStateList(ctx, R.color.accent));
            btnOptNetwork.setTextColor(ContextCompat.getColor(ctx, R.color.bg));
            btnOptNetwork.setStrokeWidth(0);
        } else {
            btnOptNetwork.setBackgroundTintList(ContextCompat.getColorStateList(ctx, android.R.color.transparent));
            btnOptNetwork.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            btnOptNetwork.setStrokeColor(ContextCompat.getColorStateList(ctx, R.color.stroke));
            btnOptNetwork.setStrokeWidth(2);
        }
        if (animate) AnimationHelper.pulse(btnOptNetwork);
    }

    private void syncSwitchesFromState() {
        Context ctx = getContext();
        if (ctx == null) return;
        bindingSwitches = true;
        boolean rootedNow = RootHandler.isRooted();
        boolean privOk = rootedNow || com.ilmi.termon.core.ShizukuBridge.isReady();
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean hasDndPerm = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M
            || (nm != null && nm.isNotificationPolicyAccessGranted());
        boolean dndOn = (hasDndPerm || privOk) && (ProfileState.isGamingBoostEnabled(ctx)
            || ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE).getBoolean("dnd_blocked", false));
        switchGaming.setChecked(dndOn);
        if (switchChargeLimit != null) switchChargeLimit.setChecked(rootedNow && ChargingManager.isChargeLimitEnabled(ctx));
        if (switchChargeAlarm != null) switchChargeAlarm.setChecked(com.ilmi.termon.core.DailyPerfEngine.isChargeAlarmEnabled(ctx));
        updateLimitPillsUi(ChargingManager.getChargeLimitPercent(ctx));
        updateAlarmPillsUi(com.ilmi.termon.core.DailyPerfEngine.getChargeAlarmPct(ctx));
        updateHzPillsUi(privOk);
        syncSidebarSwitch();
        boolean fpsOn = privOk && ProfileState.isAllCoresEnabled(ctx);
        switchAllCores.setChecked(fpsOn);
        if (switchAutoExitSmart != null) {
            switchAutoExitSmart.setChecked(privOk && ctx.getSharedPreferences("termon_gaming_prefs", Context.MODE_PRIVATE).getBoolean("auto_exit_smart", true));
        }
        bindingSwitches = false;
        updateTcpBbrButtonUi(ProfileState.isTcpBbrEnabled(ctx), false);
    }

    private void applyProfile(int mode, boolean executeKernel) {
        activeMode = mode;
        Context ctx = getContext();
        if (ctx == null) return;
        ProfileState.setMode(ctx, mode);
        if (executeKernel) ProfileState.syncAllSurfaces(ctx);
        if (mode != ProfileState.MODE_TURBO && switchGaming != null && switchGaming.isChecked()) {
            bindingSwitches = true;
            switchGaming.setChecked(false);
            bindingSwitches = false;
            ProfileState.setGamingBoostEnabled(ctx, false);
        }
        if (executeKernel) {
            boolean turboTcp = (mode == ProfileState.MODE_TURBO);
            ProfileState.setTcpBbrEnabled(ctx, turboTcp);
            updateTcpBbrButtonUi(turboTcp, false);
        }
        boolean smartOn = ProfileState.isSmartModeEnabled(ctx);
        int slot = smartOn ? 0 : (mode == ProfileState.MODE_COOL ? 1 : (mode == ProfileState.MODE_TURBO ? 3 : 2));
        int accentCol = ProfileState.getModeAccentColor(ctx, slot);
        int inkCol = ProfileState.getModeInkColor(ctx, slot);
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView[] tabs = {btnModeSmart, btnModeEco, btnModeBalanced, btnModeTurbo};
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] == null) continue;
            boolean sel = (i == slot);
            if (sel) {
                GradientDrawable pill = new GradientDrawable();
                pill.setColor(accentCol);
                pill.setCornerRadius(10f * d);
                tabs[i].setBackground(pill);
                tabs[i].setTextColor(inkCol);
            } else {
                tabs[i].setBackground(null);
                tabs[i].setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            }
        }
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(accentCol);
        badgeBg.setCornerRadius(10f * d);
        tvActiveProfileBadge.setBackground(badgeBg);
        tvActiveProfileBadge.setTextColor(inkCol);

        boolean rNow = RootHandler.isRooted();
        boolean sNow = !rNow && com.ilmi.termon.core.ShizukuBridge.isReady();
        if (slot == 0) {
            tvActiveProfileBadge.setText(rNow ? "SMART" : (sNow ? "PARSIAL" : "TERBATAS"));
            tvGamingHeadline.setText(rNow ? "Mode Smart" : (sNow ? "Smart · Parsial" : "Smart · Terbatas"));
            gamingGauge.setTelemetryMode(3, rNow ? 0.72f : 0.60f, rNow ? "AUTO" : "OS", "SMART");
        } else if (slot == 1) {
            tvActiveProfileBadge.setText("HEMAT");
            tvGamingHeadline.setText("Mode Hemat");
            gamingGauge.setTelemetryMode(0, 0.35f, "ECO", "HEMAT");
        } else if (slot == 2) {
            tvActiveProfileBadge.setText("SEIMBANG");
            tvGamingHeadline.setText("Mode Seimbang");
            gamingGauge.setTelemetryMode(1, 0.62f, "BAL", "SEIMBANG");
        } else {
            tvActiveProfileBadge.setText(rNow ? "TURBO" : (sNow ? "PARSIAL" : "TERBATAS"));
            tvGamingHeadline.setText(rNow ? "Mode Turbo" : (sNow ? "Turbo · Parsial" : "Turbo · Terbatas"));
            gamingGauge.setTelemetryMode(2, rNow ? 0.95f : (sNow ? 0.76f : 0.50f), rNow ? "MAX" : (sNow ? "OS" : "MIN"), rNow ? "TURBO" : (sNow ? "PARSIAL" : "TERBATAS"));
        }
        if (executeKernel) {
            final boolean isSmartNow = ProfileState.isSmartModeEnabled(ctx);
            final boolean isEcoNow = !isSmartNow && mode == ProfileState.MODE_COOL;
            new Thread(() -> {
                String ecoMsg = null;
                try {
                    boolean rooted = RootHandler.isRooted();
                    SharedPreferences spEco = ctx.getSharedPreferences("termon_eco_prefs", Context.MODE_PRIVATE);
                    if (rooted) {
                        int slotForMod = isSmartNow ? 0 : (isEcoNow ? 1 : (mode == ProfileState.MODE_TURBO ? 3 : 2));
                        TermonModuleManager.applyPerformanceMode(ctx, slotForMod);
                    }
                    if (isEcoNow) {
                        if (rooted) {
                            GovernorEngine.cool();
                            GPUManager.cool();
                            NetworkManager.idle();
                            com.ilmi.termon.RootShell.cmd("settings put global low_power 1 2>/dev/null; for p in /sys/devices/system/cpu/cpufreq/policy*; do [ -d \"$p\" ] || continue; m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$m\" ] || continue; tgt=$((m * 65 / 100)); best=\"\"; for f in $(cat \"$p/scaling_available_frequencies\" 2>/dev/null); do [ \"$f\" -le \"$tgt\" ] && best=\"$f\"; done; [ -n \"$best\" ] || best=\"$tgt\"; echo \"$best\" > \"$p/scaling_max_freq\" 2>/dev/null; done; settings put system min_refresh_rate 60.0 2>/dev/null; settings put system peak_refresh_rate 60.0 2>/dev/null; true");
                            ecoMsg = "Hemat aktif: CPU dibatasi 65%, GPU rendah & 60Hz";
                        } else {
                            try {
                                if (ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    Settings.Global.putInt(ctx.getContentResolver(), "low_power", 1);
                                }
                            } catch (Throwable ignored) {}
                            String trimRes = AntiFpsDropEngine.runQuickMemoryAndTrim(ctx);
                            boolean dimmed = false;
                            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M || Settings.System.canWrite(ctx)) {
                                try {
                                    int curB = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                                    if (!spEco.contains("saved_bri")) {
                                        spEco.edit().putInt("saved_bri", curB).apply();
                                    }
                                    int nextB = Math.max(18, Math.round(curB * 0.78f));
                                    Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, nextB);
                                    dimmed = true;
                                } catch (Throwable ignored) {}
                            }
                            ecoMsg = dimmed ? ("Hemat aktif: Layar -22% · " + trimRes) : ("Hemat aktif: " + trimRes);
                        }
                    } else {
                        if (spEco.contains("saved_bri")) {
                            int prevB = spEco.getInt("saved_bri", -1);
                            spEco.edit().remove("saved_bri").apply();
                            if (prevB > 0 && (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M || Settings.System.canWrite(ctx))) {
                                try {
                                    Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, prevB);
                                } catch (Throwable ignored) {}
                            }
                        }
                        if (rooted) {
                            com.ilmi.termon.RootShell.cmd("settings put global low_power 0 2>/dev/null; for p in /sys/devices/system/cpu/cpufreq/policy*; do [ -d \"$p\" ] || continue; m=$(cat \"$p/cpuinfo_max_freq\" 2>/dev/null); [ -n \"$m\" ] && echo \"$m\" > \"$p/scaling_max_freq\" 2>/dev/null; done; true");
                        } else {
                            try {
                                if (ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    Settings.Global.putInt(ctx.getContentResolver(), "low_power", 0);
                                }
                            } catch (Throwable ignored) {}
                            long[] r = AntiFpsDropEngine.readRamInfo(ctx);
                            if (mode == ProfileState.MODE_TURBO || r[2] >= 75L) {
                                AntiFpsDropEngine.runQuickMemoryAndTrim(ctx);
                            }
                        }
                        if (mode == ProfileState.MODE_TURBO) {
                            if (rooted) {
                                GovernorEngine.gaming();
                                GPUManager.gaming();
                                NetworkManager.gaming();
                            } else if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                                String fgG = com.ilmi.termon.core.GameDetector.getForegroundPackage(ctx);
                                String gPkg = (fgG != null && com.ilmi.termon.core.GameDetector.isGamePackage(ctx, fgG)) ? fgG : "";
                                com.ilmi.termon.core.ShizukuBridge.applyTurboShizuku(true, gPkg);
                            }
                        } else {
                            if (rooted) {
                                GovernorEngine.balanced();
                                GPUManager.balanced();
                                NetworkManager.idle();
                            } else if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                                com.ilmi.termon.core.ShizukuBridge.applyTurboShizuku(false, "");
                            }
                        }
                    }
                } catch (Throwable ignored) {}
                ProfileState.syncAllSurfaces(ctx);
                final String finalEcoMsg = ecoMsg;
                if (finalEcoMsg != null && getActivity() != null && isAdded()) {
                    
                }
            }).start();
        }
        AnimationHelper.pulse(tvActiveProfileBadge);
        updateTelemetryBanner();
    }

    private void updateTelemetryBanner() {
        new Thread(() -> {
            int cpuC = ThermalMap.cpuTemp();
            if (cpuC <= 0) {
                try {
                    int raw = NativeBridge.sysmanGetCPUTemp();
                    cpuC = raw > 1000 ? raw / 1000 : raw;
                } catch (Throwable ignored) {}
            }
            int cpuPct = AntiFpsDropEngine.readCpuUsagePercent();
            Context ctx = getContext();
            long[] ramInfo = ctx != null ? AntiFpsDropEngine.readRamInfo(ctx) : new long[]{0L, 0L, 0L};
            String cpuPart = "CPU " + (cpuPct >= 0 ? cpuPct + "%" : "")
                + (cpuPct >= 0 && cpuC > 0 ? " · " : "")
                + (cpuC > 0 ? cpuC + "°C" : (cpuPct < 0 ? "--" : ""));
            final String fCpuTxt = cpuPart;
            final String fRamTxt = ramInfo[1] > 0L
                ? ("RAM " + AntiFpsDropEngine.formatRamCompact(ramInfo[0], ramInfo[1], (int) ramInfo[2]))
                : "RAM --";
            handler.post(() -> {
                if (isAdded() && tvGamingTelemetry != null) tvGamingTelemetry.setText(fCpuTxt);
                if (isAdded() && tvGamingRamTelemetry != null) tvGamingRamTelemetry.setText(fRamTxt);
            });
        }).start();
    }

    private void runAsyncOptimization(String workingText, Runnable task, String doneText) {
        btnRunOptimizer.setEnabled(false);
        if (btnOptNetwork != null) btnOptNetwork.setEnabled(false);
        if (btnOptIo != null) btnOptIo.setEnabled(false);
        if (btnOptRam != null) btnOptRam.setEnabled(false);
        tvOptimizerStatus.setText(workingText);
        AnimationHelper.animateProgress(optProgressBar, 38);
        new Thread(() -> {
            try { task.run(); } catch (UnsatisfiedLinkError ignored) {}
            handler.postDelayed(() -> {
                if (!isAdded()) return;
                AnimationHelper.animateProgress(optProgressBar, 100);
                btnRunOptimizer.setEnabled(true);
                if (btnOptNetwork != null) btnOptNetwork.setEnabled(true);
                if (btnOptIo != null) btnOptIo.setEnabled(true);
                if (btnOptRam != null) btnOptRam.setEnabled(true);
                tvOptimizerStatus.setText(doneText);
                AnimationHelper.pulse(tvOptimizerStatus);
                updateTelemetryBanner();
                
            }, 350L);
        }).start();
    }

    private final android.content.BroadcastReceiver surfaceSyncReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!isAdded()) return;
            syncSwitchesFromState();
            updateTelemetryBanner();
        }
    };

    @Override
    public void onStart() {
        super.onStart();
        ProfileState.registerListener(getContext(), prefListener);
        Context ctx = getContext();
        if (ctx != null) {
            android.content.IntentFilter filter = new android.content.IntentFilter("com.ilmi.termon.ACTION_SYNC_SURFACES");
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(surfaceSyncReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ctx.registerReceiver(surfaceSyncReceiver, filter);
            }
        }
    }

    @Override
    public void onStop() {
        ProfileState.unregisterListener(getContext(), prefListener);
        Context ctx = getContext();
        if (ctx != null) {
            try { ctx.unregisterReceiver(surfaceSyncReceiver); } catch (Throwable ignored) {}
        }
        super.onStop();
    }

    private void setupGameDeckAndPermCards() {
        Context ctx = getContext();
        if (ctx == null) return;
        if (switchAutoExitSmart != null) {
            SharedPreferences gsp = ctx.getSharedPreferences("termon_gaming_prefs", Context.MODE_PRIVATE);
            boolean privOk = RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady();
            bindingSwitches = true;
            switchAutoExitSmart.setChecked(privOk && gsp.getBoolean("auto_exit_smart", true));
            bindingSwitches = false;
            switchAutoExitSmart.setOnCheckedChangeListener((v, checked) -> {
                if (bindingSwitches) return;
                HapticFeedback.tap(v);
                if (checked && !RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                    bindingSwitches = true;
                    switchAutoExitSmart.setChecked(false);
                    bindingSwitches = false;
                    android.widget.Toast.makeText(ctx, "Aktifkan Shizuku atau Root untuk Auto-Exit Smart", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                gsp.edit().putBoolean("auto_exit_smart", checked).apply();
            });
        }
        if (cardGameDeck != null) {
            AnimationHelper.attachPressScale(cardGameDeck);
            refreshGameDeckStatus();
            cardGameDeck.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                Context c = getContext();
                if (c != null) GameProfileDialogs.openGameDeckDialog(c, panelMaxHz, this::refreshGameDeckStatus);
            });
        }
        if (cardPermCheck != null) {
            AnimationHelper.attachPressScale(cardPermCheck);
            refreshPermCheckCard();
            cardPermCheck.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                Context c = getContext();
                if (c != null) GameProfileDialogs.openPermCheckDialog(c, panelMaxHz, handler, () -> {
                    if (isAdded()) refreshPermCheckCard();
                });
            });
        }
    }

    private void refreshGameDeckStatus() {
        Context ctx = getContext();
        if (ctx == null) return;
        int cfgCount = com.ilmi.termon.core.ShizukuBridge.countConfiguredGameProfiles(ctx);
        if (tvGameDeckStatus != null) {
            tvGameDeckStatus.setText(cfgCount > 0
                ? (cfgCount + " game terkonfigurasi · Aktif otomatis saat game dibuka")
                : "Atur target Hz & resolusi per game (otomatis jalan dari Home)");
        }
        if (badgeGameDeckCount != null) {
            badgeGameDeckCount.setText(cfgCount > 0 ? (cfgCount + " Game") : "Atur");
        }
    }

    private void refreshPermCheckCard() {
        Context ctx = getContext();
        if (ctx == null) return;
        boolean rooted = RootHandler.isRooted();
        boolean shz = com.ilmi.termon.core.ShizukuBridge.isReady();
        boolean ovl = android.os.Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
        boolean usage = GameProfileDialogs.hasUsageStatsPerm(ctx);
        int ok = (rooted || shz ? 1 : 0) + (ovl ? 1 : 0) + (usage ? 1 : 0);
        if (tvPermCheckStatus != null) {
            String privStr = rooted ? "Root" : (shz ? "Shizuku" : "Belum ada Root/Shizuku");
            tvPermCheckStatus.setText(privStr + " · Overlay " + (ovl ? "OK" : "Mati") + " · Usage " + (usage ? "OK" : "Mati"));
        }
        if (badgePermCheck != null) {
            badgePermCheck.setText(ok == 3 ? "Lengkap" : (ok + "/3"));
        }
    }

    private void setupGameResolutionCard() {
        if (cardGameResolution == null) return;
        boolean supported = com.ilmi.termon.core.ShizukuBridge.supportsPerGameResolution();
        if (!supported) {
            cardGameResolution.setVisibility(View.GONE);
            cardGameResolution.setEnabled(false);
            cardGameResolution.setClickable(false);
            cardGameResolution.setAlpha(0.46f);
            if (tvGameResStatus != null) tvGameResStatus.setText("Tidak didukung di versi Android ini");
            if (badgeGameResCount != null) badgeGameResCount.setText("N/A");
            return;
        }
        cardGameResolution.setVisibility(View.VISIBLE);
        cardGameResolution.setEnabled(true);
        cardGameResolution.setClickable(true);
        cardGameResolution.setAlpha(1f);
        AnimationHelper.attachPressScale(cardGameResolution);
        refreshGameResolutionStatus();
        cardGameResolution.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            Context ctx = getContext();
            if (ctx == null) return;
            if (!RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                android.widget.Toast.makeText(ctx, "Aktifkan Shizuku atau Root untuk Resolusi Game", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            GameProfileDialogs.openGameResolutionDialog(ctx, handler, () -> {
                if (isAdded()) {
                    refreshGameResolutionStatus();
                    refreshGameDeckStatus();
                }
            });
        });
    }

    private void refreshGameResolutionStatus() {
        Context ctx = getContext();
        if (ctx == null || !com.ilmi.termon.core.ShizukuBridge.supportsPerGameResolution()) return;
        boolean privOk = RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady();
        int activeCount = privOk ? com.ilmi.termon.core.ShizukuBridge.countActiveGameResolutions(ctx) : 0;
        if (tvGameResStatus != null) {
            tvGameResStatus.setText(!privOk
                ? "Aktifkan Shizuku atau Root untuk Resolusi Game"
                : (activeCount > 0
                    ? (activeCount + " game aktif · Ketuk untuk ubah atau reset")
                    : "Pilih game & skala render (0.75x / 0.65x / 0.50x)"));
        }
        if (badgeGameResCount != null) {
            badgeGameResCount.setText(!privOk ? "Terkunci" : (activeCount > 0 ? (activeCount + " Aktif") : "Bawaan"));
        }
    }


    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener sidebarPrefListener = (sp, key) -> {
        if ("sidebar_enabled".equals(key)) {
            if (getActivity() != null) getActivity().runOnUiThread(this::syncSidebarSwitch);
        }
    };

    private void syncSidebarSwitch() {
        Context ctx = getContext();
        if (ctx == null || switchGpuBoost == null) return;
        boolean canOverlay = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx);
        boolean on = canOverlay && com.ilmi.termon.monitor.FloatingMonitorService.sidebarRunning;
        if (!on && ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE).getBoolean("sidebar_enabled", false)) {
            ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE).edit().putBoolean("sidebar_enabled", false).apply();
        }
        if (switchGpuBoost.isChecked() != on) {
            syncingSidebar = true;
            switchGpuBoost.setChecked(on);
            syncingSidebar = false;
        }
    }

    private void updateAlarmPillsUi(int pct) {
        Context c = getContext();
        if (c == null) return;
        boolean alarmOn = com.ilmi.termon.core.DailyPerfEngine.isChargeAlarmEnabled(c);
        if (rowChargeAlarmPills != null) rowChargeAlarmPills.setAlpha(alarmOn ? 1f : 0.50f);
        TextView[] pills = {btnAlarm75, btnAlarm80, btnAlarm85, btnAlarm90};
        int[] vals = {75, 80, 85, 90};
        for (int i = 0; i < pills.length; i++) {
            if (pills[i] == null) continue;
            boolean sel = (vals[i] == pct);
            if (sel) pills[i].setBackgroundResource(R.drawable.active_pill_bg);
            else pills[i].setBackground(null);
            pills[i].setTextColor(ContextCompat.getColor(c, sel ? R.color.on_accent : R.color.text_secondary));
        }
    }

    private void syncPrivilegeUi() {
        if (!isAdded() || getView() == null) return;
        boolean rootedNow = RootHandler.isRooted();
        boolean shzNow = !rootedNow && com.ilmi.termon.core.ShizukuBridge.isReady();
        TextView tvFpsTitle = getView().findViewById(R.id.tvFpsTitle);
        TextView tvRefreshTitle = getView().findViewById(R.id.tvRefreshTitle);
        if (tvFpsTitle != null) {
            tvFpsTitle.setText("Stabilitas FPS");
            tvFpsTitle.setCompoundDrawables(null, null, null, null);
        }
        if (tvRefreshTitle != null) {
            tvRefreshTitle.setText("Refresh Rate Layar");
            tvRefreshTitle.setCompoundDrawables(null, null, null, null);
        }
        if (switchChargeLimit != null) {
            switchChargeLimit.setAlpha(rootedNow ? 1f : 0.50f);
            if (!rootedNow && switchChargeLimit.isChecked()) {
                bindingSwitches = true;
                switchChargeLimit.setChecked(false);
                bindingSwitches = false;
            }
        }
        if (rowChargeLimitPills != null) {
            boolean limitOn = rootedNow && ChargingManager.isChargeLimitEnabled(requireContext());
            rowChargeLimitPills.setAlpha(limitOn ? 1f : 0.50f);
        }
        boolean privOk = rootedNow || shzNow;
        if (switchAllCores != null) {
            switchAllCores.setAlpha(privOk ? 1f : 0.55f);
            if (!privOk && switchAllCores.isChecked()) {
                bindingSwitches = true;
                switchAllCores.setChecked(false);
                bindingSwitches = false;
            }
        }
        if (switchAutoExitSmart != null) {
            switchAutoExitSmart.setAlpha(privOk ? 1f : 0.55f);
            if (!privOk && switchAutoExitSmart.isChecked()) {
                bindingSwitches = true;
                switchAutoExitSmart.setChecked(false);
                bindingSwitches = false;
            }
        }
        updateHzPillsUi(privOk);
    }

    private void updateHzPillsUi(boolean privOk) {
        Context ctx = getContext();
        if (ctx == null) return;
        int savedHz = privOk ? ctx.getSharedPreferences("termon_hz_prefs", Context.MODE_PRIVATE).getInt("refresh_hz", 0) : 0;
        if (btnHz60 != null) {
            boolean on60 = privOk && savedHz == 60;
            btnHz60.setBackgroundResource(on60 ? R.drawable.active_pill_bg : R.drawable.badge_bg);
            btnHz60.setTextColor(ContextCompat.getColor(ctx, on60 ? R.color.bg : R.color.text_secondary));
            btnHz60.setAlpha(privOk ? 1f : 0.55f);
        }
        if (btnHz120 != null) {
            boolean on120 = privOk && savedHz >= 90;
            btnHz120.setBackgroundResource(on120 ? R.drawable.active_pill_bg : R.drawable.badge_bg);
            btnHz120.setTextColor(ContextCompat.getColor(ctx, on120 ? R.color.bg : R.color.text_secondary));
            btnHz120.setAlpha(privOk ? 1f : 0.55f);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        syncPrivilegeUi();
        syncSidebarSwitch();
        Context ctx = getContext();
        if (ctx != null) {
            ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(sidebarPrefListener);
        }
        syncSwitchesFromState();
        int saved = ProfileState.getMode(getContext());
        applyProfile(saved, false);
    }

    @Override
    public void onPause() {
        super.onPause();
        Context ctx = getContext();
        if (ctx != null) {
            try {
                ctx.getSharedPreferences("termon_sidebar_prefs", Context.MODE_PRIVATE)
                    .unregisterOnSharedPreferenceChangeListener(sidebarPrefListener);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        handler.removeCallbacksAndMessages(null);
    }

    public void playWelcomeAnimation() {
        if (!isAdded()) return;
        if (gamingContent instanceof ViewGroup && gamingContent.getVisibility() == View.VISIBLE) {
            AnimationHelper.welcomePage((ViewGroup) gamingContent);
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) playWelcomeAnimation();
    }

    private void updateLimitPillsUi(int selectedPct) {
        Context ctx = getContext();
        if (ctx == null) return;
        boolean limitOn = RootHandler.isRooted() && ChargingManager.isChargeLimitEnabled(ctx);
        if (rowChargeLimitPills != null) rowChargeLimitPills.setAlpha(limitOn ? 1f : 0.50f);
        TextView[] pills = {btnLimit80, btnLimit85, btnLimit90};
        int[] vals = {80, 85, 90};
        for (int i = 0; i < pills.length; i++) {
            if (pills[i] == null) continue;
            boolean active = limitOn && vals[i] == selectedPct;
            if (active) pills[i].setBackgroundResource(R.drawable.active_pill_bg);
            else pills[i].setBackground(null);
            pills[i].setTextColor(ContextCompat.getColor(ctx, active ? R.color.on_accent : R.color.text_secondary));
        }
    }
}
