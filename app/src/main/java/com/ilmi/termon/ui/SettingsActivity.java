package com.ilmi.termon.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.AgentBrain;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.utils.BackupManager;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;
import java.io.File;

public class SettingsActivity extends AppCompatActivity {

    private static final String PREFS_BEHAVIOR = "behavior_prefs";
    private static final String KEY_BG_OPTIMIZER = "bg_optimizer";
    private static final int[] LIMIT_VALS = {42, 45, 48, 52};
    private String[] getLimitLabels() {
        return new String[]{
            Lang.t(this, "42°C (Strict)", "42°C (Ketat)"),
            Lang.t(this, "45°C (Standard)", "45°C (Standar)"),
            "48°C (Gaming)",
            Lang.t(this, "52°C (High)", "52°C (Tinggi)")
        };
    }

    private ActivityResultLauncher<String> importLauncher;
    private ActivityResultLauncher<String> bootPhotoLauncher;
    private ActivityResultLauncher<String> bootZipLauncher;
    private TextView tvBootAnimRef;
    private TextView tvThemeVal;
    private TextView tvLimitVal;
    private Runnable refreshBootAnimStatusRef;
    private SwitchCompat switchSmartBehavior;
    private final SharedPreferences.OnSharedPreferenceChangeListener profilePrefsListener = (sp, key) -> {
        if ("smart_mode".equals(key) || "theme_mode".equals(key) || "thermal_alert_c".equals(key)) {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    loadPrefs();
                }
            });
        }
    };
    private SwitchCompat switchBgOptimizer;
    private boolean bindingPrefs = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        ViewGroup root = findViewById(R.id.settingsRootContainer);
        AnimationHelper.welcomePage(root);
        AnimationHelper.attachInteractiveTree(root);

        View backBtn = findViewById(R.id.btnBackSettings);
        if (backBtn != null) {
            backBtn.setOnClickListener(v -> finish());
        }

        tvThemeVal = findViewById(R.id.tvThemeValue);
        if (tvThemeVal != null) tvThemeVal.setText(ProfileState.getThemeLabel(ProfileState.getThemeMode(this)));
        View themeCard = findViewById(R.id.card_theme_mode);
        if (themeCard != null) {
            themeCard.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                String[] opts = {Lang.t(this, "Follow System", "Ikuti Sistem"), Lang.t(this, "Light", "Terang"), Lang.t(this, "Dark", "Gelap")};
                BottomSheetHelper.showOptions(
                    this,
                    Lang.t(this, "App Theme", "Tema Aplikasi"),
                    Lang.t(this, "Choose Termon's interface color appearance.", "Pilih tampilan warna antarmuka Termon."),
                    opts,
                    ProfileState.getThemeMode(this),
                    idx -> {
                        ProfileState.setThemeMode(this, idx);
                        if (tvThemeVal != null) tvThemeVal.setText(ProfileState.getThemeLabel(idx));
                    }
                );
            });
        }

        tvLimitVal = findViewById(R.id.tvThermalLimitValue);
        if (tvLimitVal != null) tvLimitVal.setText(limitLabelFor(ProfileState.getThermalAlertLimit(this)));

        View bgKeepAlive = findViewById(R.id.card_bg_keepalive);
        if (bgKeepAlive != null) {
            bgKeepAlive.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                new Thread(() -> {
                    boolean hasPriv = com.ilmi.termon.core.RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady();
                    if (hasPriv) {
                        com.ilmi.termon.core.ShizukuBridge.whitelistBatteryAndBackground(SettingsActivity.this);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Background battery whitelist applied", "Whitelist baterai latar belakang diterapkan"), Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }).start();
                String[][] oemTargets = {
                    {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                    {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
                    {"com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity"},
                    {"com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"},
                    {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"}
                };
                boolean opened = false;
                for (String[] t : oemTargets) {
                    try {
                        android.content.Intent oi = new android.content.Intent();
                        oi.setComponent(new android.content.ComponentName(t[0], t[1]));
                        startActivity(oi);
                        opened = true;
                        break;
                    } catch (Throwable ignored) {}
                }
                if (!opened) {
                    try {
                        android.content.Intent bi = new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        bi.setData(android.net.Uri.parse("package:" + getPackageName()));
                        startActivity(bi);
                    } catch (Throwable ignored) {}
                }
            });
        }

        final TextView tvBootAnim = findViewById(R.id.tvBootAnimStatus);
        final View bootAnimCard = findViewById(R.id.card_boot_anim);
        tvBootAnimRef = tvBootAnim;
        Runnable refreshBootAnimStatus = () -> new Thread(() -> {
            boolean rooted = com.ilmi.termon.core.RootHandler.isRooted();
            int fps = com.ilmi.termon.utils.BootAnimationManager.resolveTargetFps(SettingsActivity.this);
            String st;
            if (!rooted) {
                st = Lang.t(SettingsActivity.this, "Root only · Custom photo / ZIP (Magisk / KernelSU)", "Khusus Root · Foto / ZIP kustom (Magisk / KernelSU)");
            } else if (com.ilmi.termon.utils.BootAnimationManager.isSamsungQmgDevice()) {
                st = Lang.t(SettingsActivity.this, "Not supported on Samsung (.qmg)", "Tidak didukung di Samsung (.qmg)");
            } else if (com.ilmi.termon.utils.BootAnimationManager.isInstalled()) {
                String srcLabel = com.ilmi.termon.utils.BootAnimationManager.getInstalledSource(SettingsActivity.this);
                int instFps = com.ilmi.termon.utils.BootAnimationManager.getInstalledFps(SettingsActivity.this);
                st = ("ZIP kustom".equals(srcLabel) || "Custom ZIP".equals(srcLabel))
                    ? (Lang.t(SettingsActivity.this, "Active · ", "Aktif · ") + srcLabel + " (Systemless)")
                    : (Lang.t(SettingsActivity.this, "Active · ", "Aktif · ") + srcLabel + " (" + instFps + "fps)");
            } else {
                st = Lang.t(SettingsActivity.this, "Off · Default, photo, or ZIP (", "Nonaktif · Bawaan, foto, atau ZIP (") + fps + "fps)";
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (tvBootAnim != null) tvBootAnim.setText(st);
            });
        }).start();
        refreshBootAnimStatusRef = refreshBootAnimStatus;

        bootPhotoLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) return;
            if (tvBootAnimRef != null) tvBootAnimRef.setText(Lang.t(this, "Rendering animation from photo...", "Merender animasi dari foto..."));
            new Thread(() -> {
                String res = com.ilmi.termon.utils.BootAnimationManager.installFromPhoto(SettingsActivity.this, uri);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(SettingsActivity.this, res, Toast.LENGTH_LONG).show();
                    if (refreshBootAnimStatusRef != null) refreshBootAnimStatusRef.run();
                });
            }).start();
        });

        bootZipLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) return;
            if (tvBootAnimRef != null) tvBootAnimRef.setText(Lang.t(this, "Validating & installing ZIP...", "Memvalidasi & memasang ZIP..."));
            new Thread(() -> {
                String res = com.ilmi.termon.utils.BootAnimationManager.installFromZip(SettingsActivity.this, uri);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(SettingsActivity.this, res, Toast.LENGTH_LONG).show();
                    if (refreshBootAnimStatusRef != null) refreshBootAnimStatusRef.run();
                });
            }).start();
        });

        refreshBootAnimStatus.run();
        if (bootAnimCard != null) {
            bootAnimCard.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                new Thread(() -> {
                    boolean rooted = com.ilmi.termon.core.RootHandler.isRooted();
                    boolean isQmg = rooted && com.ilmi.termon.utils.BootAnimationManager.isSamsungQmgDevice();
                    boolean installed = rooted && !isQmg && com.ilmi.termon.utils.BootAnimationManager.isInstalled();
                    int fps = com.ilmi.termon.utils.BootAnimationManager.resolveTargetFps(SettingsActivity.this);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (!rooted) {
                            Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Boot Animation requires Root access (Magisk / KernelSU / APatch)", "Boot Animation butuh akses Root (Magisk / KernelSU / APatch)"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (isQmg) {
                            Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Samsung devices use .qmg format (not supported)", "Perangkat Samsung memakai format .qmg (tidak didukung)"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String[] opts = installed
                            ? new String[]{
                                Lang.t(SettingsActivity.this, "Termon Default (by ilmi · ", "Bawaan Termon (by ilmi · ") + fps + "fps)",
                                Lang.t(SettingsActivity.this, "Choose Custom Photo / Image", "Pilih Foto / Gambar Sendiri"),
                                Lang.t(SettingsActivity.this, "Choose Custom bootanimation.zip", "Pilih File bootanimation.zip Sendiri"),
                                Lang.t(SettingsActivity.this, "Restore Stock Boot Animation", "Kembalikan Boot Animation Bawaan HP")
                            }
                            : new String[]{
                                Lang.t(SettingsActivity.this, "Termon Default (by ilmi · ", "Bawaan Termon (by ilmi · ") + fps + "fps)",
                                Lang.t(SettingsActivity.this, "Choose Custom Photo / Image", "Pilih Foto / Gambar Sendiri"),
                                Lang.t(SettingsActivity.this, "Choose Custom bootanimation.zip", "Pilih File bootanimation.zip Sendiri")
                            };
                        BottomSheetHelper.showOptions(
                            SettingsActivity.this,
                            Lang.t(SettingsActivity.this, "Systemless Boot Animation", "Boot Animation Systemless"),
                            Lang.t(SettingsActivity.this, "Install Termon's default animation, turn your own photo into a Boot Animation, or pick a bootanimation.zip file.", "Pasang animasi bawaan Termon, ubah foto sendiri jadi Boot Animation, atau pilih file bootanimation.zip."),
                            opts,
                            -1,
                            idx -> {
                                if (idx == 0) {
                                    if (tvBootAnim != null) tvBootAnim.setText(Lang.t(SettingsActivity.this, "Rendering ", "Merender frame ") + fps + "fps...");
                                    new Thread(() -> {
                                        String res = com.ilmi.termon.utils.BootAnimationManager.install(SettingsActivity.this);
                                        runOnUiThread(() -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            Toast.makeText(SettingsActivity.this, res, Toast.LENGTH_LONG).show();
                                            refreshBootAnimStatus.run();
                                        });
                                    }).start();
                                } else if (idx == 1) {
                                    try {
                                        bootPhotoLauncher.launch("image/*");
                                    } catch (ActivityNotFoundException e) {
                                        Toast.makeText(this, Lang.t(this, "File picker unavailable", "Pemilih berkas tidak tersedia"), Toast.LENGTH_SHORT).show();
                                    }
                                } else if (idx == 2) {
                                    try {
                                        bootZipLauncher.launch("application/zip");
                                    } catch (ActivityNotFoundException e) {
                                        Toast.makeText(this, Lang.t(this, "File picker unavailable", "Pemilih berkas tidak tersedia"), Toast.LENGTH_SHORT).show();
                                    }
                                } else if (idx == 3 && installed) {
                                    if (tvBootAnim != null) tvBootAnim.setText(Lang.t(SettingsActivity.this, "Removing module...", "Menghapus Module..."));
                                    new Thread(() -> {
                                        String res = com.ilmi.termon.utils.BootAnimationManager.uninstall(SettingsActivity.this);
                                        runOnUiThread(() -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            Toast.makeText(SettingsActivity.this, res, Toast.LENGTH_LONG).show();
                                            refreshBootAnimStatus.run();
                                        });
                                    }).start();
                                }
                            }
                        );
                    });
                }).start();
            });
        }

        View limitCard = findViewById(R.id.card_thermal_limit);
        if (limitCard != null) {
            limitCard.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                int cur = ProfileState.getThermalAlertLimit(this);
                int sel = 1;
                for (int i = 0; i < LIMIT_VALS.length; i++) {
                    if (LIMIT_VALS[i] == cur) { sel = i; break; }
                }
                String[] limitLabels = getLimitLabels();
                BottomSheetHelper.showOptions(
                    this,
                    Lang.t(this, "Thermal Alert Limit", "Batas Peringatan Suhu"),
                    Lang.t(this, "A warning notification appears when CPU temperature exceeds this limit while monitoring is active.", "Notifikasi peringatan muncul saat suhu CPU melewati batas ini selama layanan pemantau aktif."),
                    limitLabels,
                    sel,
                    idx -> {
                        ProfileState.setThermalAlertLimit(this, LIMIT_VALS[idx]);
                        if (tvLimitVal != null) tvLimitVal.setText(limitLabels[idx]);
                    }
                );
            });
        }

        View secNetCard = findViewById(R.id.card_security_network);
        if (secNetCard != null) {
            secNetCard.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                startActivity(new Intent(this, SecurityNetworkActivity.class));
                overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
            });
        }

        View diagCard = findViewById(R.id.card_device_diagnostics);
        if (diagCard != null) {
            diagCard.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                startActivity(new Intent(this, StatsActivity.class));
                overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
            });
        }

        importLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            this::onImportResult
        );

        switchSmartBehavior = findViewById(R.id.switch_smart_behavior);
        switchBgOptimizer = findViewById(R.id.switch_bg_optimizer);
        loadPrefs();

        switchSmartBehavior.setOnCheckedChangeListener((btn, checked) -> {
            if (bindingPrefs) return;
            ProfileState.setSmartModeEnabled(this, checked);
            AgentBrain.setEnabled(checked);
            ProfileState.syncAllSurfaces(this);
        });

        View cardSmart = findViewById(R.id.card_smart_behavior);
        cardSmart.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            switchSmartBehavior.setChecked(!switchSmartBehavior.isChecked());
        });

        switchBgOptimizer.setOnCheckedChangeListener((btn, checked) -> {
            if (bindingPrefs) return;
            if (checked && !com.ilmi.termon.core.RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                bindingPrefs = true;
                switchBgOptimizer.setChecked(false);
                bindingPrefs = false;
                Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for Background Optimization", "Aktifkan Shizuku atau Root untuk Optimasi Latar Belakang"), Toast.LENGTH_SHORT).show();
                return;
            }
            com.ilmi.termon.core.DailyPerfEngine.setAntiFcEnabled(this, checked);
            com.ilmi.termon.core.DailyPerfEngine.setKillOnScreenOffEnabled(this, checked);
            getSharedPreferences(PREFS_BEHAVIOR, MODE_PRIVATE).edit().putBoolean(KEY_BG_OPTIMIZER, checked).apply();
        });

        View cardBg = findViewById(R.id.card_bg_optimizer);
        cardBg.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!com.ilmi.termon.core.RootHandler.isRooted() && !com.ilmi.termon.core.ShizukuBridge.isReady()) {
                Toast.makeText(this, Lang.t(this, "Enable Shizuku or Root for Background Optimization", "Aktifkan Shizuku atau Root untuk Optimasi Latar Belakang"), Toast.LENGTH_SHORT).show();
                return;
            }
            switchBgOptimizer.setChecked(!switchBgOptimizer.isChecked());
        });

        View cardAi = findViewById(R.id.card_ai_settings);
        cardAi.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            startActivity(new Intent(this, AISettingsActivity.class));
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        });

        View cardLogs = findViewById(R.id.card_logs);
        cardLogs.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            startActivity(new Intent(this, LogsActivity.class));
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        });

        View cardProfiles = findViewById(R.id.card_profiles);
        cardProfiles.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            startActivity(new Intent(this, ProfilesActivity.class));
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        });

        View cardExport = findViewById(R.id.card_export_logs);
        AnimationHelper.attachPressScale(cardExport);
        cardExport.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            new Thread(() -> {
                File file = null;
                try {
                    file = BackupManager.exportLogs(SettingsActivity.this);
                } catch (Throwable ignored) {}
                final File exported = file;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (exported != null) {
                        HapticFeedback.success(v);
                        try {
                            BackupManager.shareFile(SettingsActivity.this, exported);
                        } catch (Throwable e) {
                            Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Failed to share backup file", "Gagal membagikan file Backup"), Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Failed to export logs", "Gagal mengekspor Log"), Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        });

        View cardBackup = findViewById(R.id.card_backup);
        AnimationHelper.attachPressScale(cardBackup);
        cardBackup.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            String[] opts = {Lang.t(this, "Export Settings", "Ekspor Pengaturan"), Lang.t(this, "Import Settings", "Impor Pengaturan")};
            BottomSheetHelper.showOptions(
                this,
                Lang.t(this, "Settings Backup", "Backup Pengaturan"),
                Lang.t(this, "Save or restore your Termon configuration.", "Simpan atau pulihkan konfigurasi Termon."),
                opts,
                -1,
                which -> {
                    if (which == 0) {
                        new Thread(() -> {
                            File file = null;
                            try {
                                file = BackupManager.exportSettings(SettingsActivity.this);
                            } catch (Throwable ignored) {}
                            final File exported = file;
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                if (exported != null) {
                                    HapticFeedback.success(cardBackup);
                                    try {
                                        BackupManager.shareFile(SettingsActivity.this, exported);
                                    } catch (Throwable e) {
                                        Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Failed to share backup file", "Gagal membagikan file Backup"), Toast.LENGTH_SHORT).show();
                                    }
                                } else {
                                    Toast.makeText(SettingsActivity.this, Lang.t(SettingsActivity.this, "Failed to export settings", "Gagal mengekspor pengaturan"), Toast.LENGTH_SHORT).show();
                                }
                            });
                        }).start();
                    } else {
                        try {
                            importLauncher.launch("*/*");
                        } catch (ActivityNotFoundException e) {
                            Toast.makeText(this, Lang.t(this, "File picker unavailable", "Pemilih berkas tidak tersedia"), Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            );
        });
    }

    private String limitLabelFor(int val) {
        String[] labels = getLimitLabels();
        for (int i = 0; i < LIMIT_VALS.length; i++) {
            if (LIMIT_VALS[i] == val) return labels[i];
        }
        return val + "°C";
    }

    private void loadPrefs() {
        SharedPreferences prefs = getSharedPreferences(PREFS_BEHAVIOR, MODE_PRIVATE);
        boolean smartEnabled = ProfileState.isSmartModeEnabled(this);
        boolean hasPriv = com.ilmi.termon.core.RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady();
        boolean bgEnabled = hasPriv && prefs.getBoolean(KEY_BG_OPTIMIZER, true);
        bindingPrefs = true;
        switchSmartBehavior.setChecked(smartEnabled);
        switchBgOptimizer.setChecked(bgEnabled);
        bindingPrefs = false;
        switchBgOptimizer.setAlpha(hasPriv ? 1f : 0.55f);
        AgentBrain.setEnabled(smartEnabled);
        if (tvThemeVal != null) tvThemeVal.setText(ProfileState.getThemeLabel(ProfileState.getThemeMode(this)));
        if (tvLimitVal != null) tvLimitVal.setText(limitLabelFor(ProfileState.getThermalAlertLimit(this)));
    }

    @Override
    protected void onStart() {
        super.onStart();
        ProfileState.registerListener(this, profilePrefsListener);
    }

    @Override
    protected void onStop() {
        ProfileState.unregisterListener(this, profilePrefsListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadPrefs();
        if (refreshBootAnimStatusRef != null) refreshBootAnimStatusRef.run();
    }

    private void onImportResult(Uri uri) {
        if (uri != null) {
            new Thread(() -> {
                boolean success = BackupManager.importSettings(SettingsActivity.this, uri);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        if (success) {
                            loadPrefs();
                        }
                        Toast.makeText(SettingsActivity.this, success ? R.string.imported : R.string.import_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
