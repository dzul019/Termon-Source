package com.ilmi.termon.ui;

import android.animation.AnimatorSet;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.R;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.StealthAdBlocker;
import com.ilmi.termon.core.TermonModuleManager;
import com.ilmi.termon.perception.NetworkMonitor;
import com.ilmi.termon.security.KernelSecurityAuditor;
import com.ilmi.termon.security.SecurityScanner;
import com.ilmi.termon.security.SecurityToolkit;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.ArrayList;
import java.util.List;

public class SecurityNetworkActivity extends AppCompatActivity {
    private final java.util.concurrent.ExecutorService bgExec = java.util.concurrent.Executors.newFixedThreadPool(2);
    private void runBg(Runnable r) {
        try { if (!bgExec.isShutdown()) bgExec.execute(r); } catch (Throwable ignored) {}
    }
    private void runUi(Runnable r) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) r.run();
        });
    }
    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (secDotPulse != null) {
            secDotPulse.cancel();
            secDotPulse = null;
        }
        try { bgExec.shutdownNow(); } catch (Throwable ignored) {}
    }
    private static final String[] AUDIT_STEPS = {
        "Berkas mencurigakan",
        "Proses latar belakang",
        "Skrip mulai otomatis",
        "Aplikasi & izin berisiko tinggi",
        "Layanan aksesibilitas & admin",
        "Proteksi sistem & port lokal"
    };

    private TextView tvSummary, tvDetail, tvRootModeChip, tvScanPhase, tvScanBadge, tvScanSummaryBox, tvAdblockSub, tvPingResult, tvSecurityScore, tvScoreBreakdown;
    private TextView tabSecAll, tabSecPrivacy, tabSecNetwork, tabSecRoot;
    private View sectionAudit, sectionNetwork, sectionRoot, skeletonSecurity, secNetRootView, secStatusDot;
    private AnimatorSet secDotPulse;
    private boolean firstRevealDone = false;
    private LinearLayout scanChecklistContainer;
    private ProgressBar scanProgressBar;
    private MaterialButton btnScanMalware, btnCleanThreats;
    private View btnScanPorts, btnAuditPermissions, btnAuditSideloadCa, btnAddWhitelist, btnPingTest, btnOpenPrivateDns;
    private SwitchMaterial switchAdblock;
    private final TextView[] stepIcons = new TextView[AUDIT_STEPS.length];
    private final TextView[] stepLabels = new TextView[AUDIT_STEPS.length];
    private final TextView[] stepStates = new TextView[AUDIT_STEPS.length];
    private boolean binding = false;
    private boolean scanning = false;
    private String lastAuditContext = "";

    private ActivityResultLauncher<String> exifPhotoPicker;
    private ActivityResultLauncher<String> shaFilePicker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_security_network);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return androidx.core.view.WindowInsetsCompat.CONSUMED;
            });
        }

        exifPhotoPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) return;
            Toast.makeText(this, "Membersihkan metadata EXIF...", Toast.LENGTH_SHORT).show();
            runBg(() -> {
                String res = SecurityToolkit.stripPhotoExif(this, uri);
                runUi(() -> BottomSheetHelper.showConfirm(this, "Hapus Info Foto", res, "Tutup", false, null));
            });
        });

        shaFilePicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) return;
            Toast.makeText(this, "Menghitung SHA-256...", Toast.LENGTH_SHORT).show();
            runBg(() -> {
                String res = SecurityToolkit.computeSha256(this, uri);
                runUi(() -> BottomSheetHelper.showConfirm(this, "Checksum SHA-256", res != null ? res : "Gagal membaca berkas.", "Salin", false, () -> {
                    if (res != null) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("sha256", res));
                            Toast.makeText(this, "SHA-256 disalin", Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
            });
        });

        overridePendingTransition(R.anim.tab_enter_left, R.anim.tab_exit_right);
        NetworkMonitor.getInstance().init(this);
        skeletonSecurity = findViewById(R.id.skeleton_security);
        secNetRootView = findViewById(R.id.secNetRoot);
        ViewGroup root = (ViewGroup) secNetRootView;
        AnimationHelper.attachInteractiveTree(root);

        View backBtn = findViewById(R.id.btnBackSecNet);
        if (backBtn != null) {
            AnimationHelper.attachPressScale(backBtn);
            backBtn.setOnClickListener(v -> finish());
        }

        tvSummary = findViewById(R.id.tvSecNetSummary);
        tvDetail = findViewById(R.id.tvSecNetDetail);
        tvRootModeChip = findViewById(R.id.tvRootModeChip);
        tvScanPhase = findViewById(R.id.tvScanPhase);
        tvScanBadge = findViewById(R.id.tvScanBadge);
        tvScanSummaryBox = findViewById(R.id.tvScanSummaryBox);
        tvAdblockSub = findViewById(R.id.tvAdblockSub);
        tvPingResult = findViewById(R.id.tvPingResult);
        tvSecurityScore = findViewById(R.id.tvSecurityScore);
        tvScoreBreakdown = null;
        scanChecklistContainer = findViewById(R.id.scanChecklistContainer);
        scanProgressBar = findViewById(R.id.scanProgressBar);

        tabSecAll = findViewById(R.id.tabSecAll);
        tabSecPrivacy = findViewById(R.id.tabSecPrivacy);
        tabSecNetwork = findViewById(R.id.tabSecNetwork);
        tabSecRoot = findViewById(R.id.tabSecRoot);
        sectionAudit = findViewById(R.id.sectionAudit);
        sectionNetwork = findViewById(R.id.sectionNetwork);
        sectionRoot = findViewById(R.id.sectionRoot);

        btnScanMalware = findViewById(R.id.btnScanMalware);
        btnScanPorts = findViewById(R.id.btnScanPorts);
        btnCleanThreats = findViewById(R.id.btnCleanThreats);
        btnAddWhitelist = findViewById(R.id.btnAddWhitelist);
        btnAuditPermissions = findViewById(R.id.btnAuditPermissions);
        btnAuditSideloadCa = findViewById(R.id.btnAuditSideloadCa);
        btnPingTest = findViewById(R.id.btnPingTest);
        
        btnOpenPrivateDns = findViewById(R.id.btnOpenPrivateDns);
        AnimationHelper.attachPressScale(btnScanMalware);
        AnimationHelper.attachPressScale(btnCleanThreats);
        AnimationHelper.attachPressScale(btnScanPorts);
        AnimationHelper.attachPressScale(btnAddWhitelist);
        AnimationHelper.attachPressScale(btnAuditPermissions);
        AnimationHelper.attachPressScale(btnAuditSideloadCa);
        AnimationHelper.attachPressScale(btnPingTest);
        AnimationHelper.attachPressScale(btnOpenPrivateDns);
        
        switchAdblock = findViewById(R.id.switchSecAdblock);

        setupFilterTabs();
        setupPrivacyTools();
        setupRootTools();

        
        refreshSummary();

        boolean rootedAd = com.ilmi.termon.core.RootHandler.isRooted();
        binding = true;
        switchAdblock.setChecked(rootedAd && StealthAdBlocker.isEnabled(this));
        switchAdblock.setAlpha(rootedAd ? 1f : 0.55f);
        binding = false;
        tvAdblockSub.setText(rootedAd
            ? ("Daftar blokir: " + StealthAdBlocker.getBlockedDomainCount() + " host iklan")
            : "Perlu Root · Gunakan Private DNS di menu Jaringan untuk blokir iklan tanpa Root");

        switchAdblock.setOnCheckedChangeListener((v, checked) -> {
            if (binding) return;
            HapticFeedback.tap(v);
            if (!com.ilmi.termon.core.RootHandler.isRooted()) {
                binding = true;
                switchAdblock.setChecked(false);
                binding = false;
                Toast.makeText(this, "Blokir Iklan Host memerlukan akses Root (pakai Private DNS untuk non-root)", Toast.LENGTH_SHORT).show();
                return;
            }
            runBg(() -> {
                boolean ok = StealthAdBlocker.setEnabled(this, checked);
                runUi(() -> {
                    if (!ok && checked) {
                        binding = true;
                        switchAdblock.setChecked(false);
                        binding = false;
                    }
                    String msg = checked
                        ? (ok ? "Blokir Iklan Host Aktif" : "Gagal mengaktifkan Blokir Iklan Host")
                        : "Blokir Iklan Host Nonaktif";
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    refreshSummary();
                });
            });
        });

        btnAddWhitelist.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!RootHandler.isRooted()) {
                Toast.makeText(this, "Whitelist Host memerlukan akses Root", Toast.LENGTH_SHORT).show();
                return;
            }
            BottomSheetHelper.showInput(
                this,
                "Tambah Whitelist Domain",
                "Domain yang masuk whitelist tidak akan diblokir oleh Blokir Iklan Host.",
                "contoh: ads.example.com",
                "Simpan",
                dom -> {
                    String clean = dom != null ? dom.trim().toLowerCase(java.util.Locale.US) : "";
                    if (!clean.matches("^[a-z0-9.-]+\\.[a-z]{2,}$") || clean.contains("..")) {
                        Toast.makeText(this, "Format domain tidak valid", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    runBg(() -> {
                        StealthAdBlocker.addWhitelist(this, clean);
                        runUi(() -> Toast.makeText(this, "Ditambahkan ke whitelist: " + clean, Toast.LENGTH_SHORT).show());
                    });
                }
            );
        });

        btnScanMalware.setOnClickListener(v -> {
            if (scanning) return;
            HapticFeedback.tap(v);
            runDeepSecurityScan();
        });

        btnCleanThreats.setOnClickListener(v -> {
            if (scanning) return;
            HapticFeedback.tap(v);
            if (!RootHandler.isRooted()) {
                Toast.makeText(this, "Pembersihan ancaman sistem memerlukan akses Root", Toast.LENGTH_SHORT).show();
                return;
            }
            scanning = true;
            setScanControlsEnabled(false);
            updateScanBadge("MEMBERSIHKAN", R.color.orange);
            tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Menjalankan pembersihan ancaman (Root)...");
            scanProgressBar.setVisibility(View.VISIBLE);
            scanProgressBar.setIndeterminate(true);
            runBg(() -> {
                String res = SecurityScanner.remediateAll(this);
                runUi(() -> {
                    scanning = false;
                    setScanControlsEnabled(true);
                    scanProgressBar.setIndeterminate(false);
                    AnimationHelper.animateProgress(scanProgressBar, 100);
                    btnCleanThreats.setVisibility(View.GONE);
                    updateScanBadge("SELESAI", R.color.accent);
                    tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Pembersihan selesai");
                    tvScanSummaryBox.setVisibility(View.VISIBLE);
                    tvScanSummaryBox.setText(res != null ? res.trim() : "Pembersihan ancaman selesai.");
                });
            });
        });

        btnScanPorts.setOnClickListener(v -> {
            if (scanning) return;
            HapticFeedback.tap(v);
            runPortScan();
        });

        if (btnAuditPermissions != null) {
            btnAuditPermissions.setOnClickListener(v -> {
                if (scanning) return;
                HapticFeedback.tap(v);
                runPrivacyPermissionAudit();
            });
        }

        if (btnAuditSideloadCa != null) {
            btnAuditSideloadCa.setOnClickListener(v -> {
                if (scanning) return;
                HapticFeedback.tap(v);
                runSideloadAndCaAudit();
            });
        }

        

        if (btnOpenPrivateDns != null) {
            btnOpenPrivateDns.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                boolean canAutoDns = com.ilmi.termon.core.RootHandler.isRooted() || com.ilmi.termon.core.ShizukuBridge.isReady();
                String[] dnsOpts = canAutoDns
                    ? new String[]{
                        "AdGuard DNS (dns.adguard-dns.com · Blokir Iklan)",
                        "Cloudflare (one.one.one.one · Cepat)",
                        "Quad9 (dns.quad9.net · Anti Malware)",
                        "Matikan Private DNS (Kembali Otomatis)"
                    }
                    : new String[]{
                        "Salin AdGuard DNS (dns.adguard-dns.com) & Buka Setelan",
                        "Salin Cloudflare (one.one.one.one) & Buka Setelan",
                        "Salin Quad9 (dns.quad9.net) & Buka Setelan"
                    };
                String curDnsMode = "";
                String curDnsHost = "";
                try {
                    String m = Settings.Global.getString(getContentResolver(), "private_dns_mode");
                    String h = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
                    if (m != null) curDnsMode = m.trim().toLowerCase(java.util.Locale.US);
                    if (h != null) curDnsHost = h.trim().toLowerCase(java.util.Locale.US);
                } catch (Throwable ignored) {}
                int curDnsIdx = -1;
                String activeDnsLabel;
                if ("hostname".equals(curDnsMode) && !curDnsHost.isEmpty()) {
                    activeDnsLabel = curDnsHost;
                    if (canAutoDns) {
                        if (curDnsHost.contains("adguard")) curDnsIdx = 0;
                        else if (curDnsHost.contains("one.one.one.one") || curDnsHost.contains("cloudflare")) curDnsIdx = 1;
                        else if (curDnsHost.contains("quad9")) curDnsIdx = 2;
                    }
                } else if ("off".equals(curDnsMode)) {
                    activeDnsLabel = "Nonaktif";
                    if (canAutoDns) curDnsIdx = 3;
                } else {
                    activeDnsLabel = "Otomatis";
                    if (canAutoDns) curDnsIdx = 3;
                }
                String dnsSub = canAutoDns
                    ? ("Aktif di HP: " + activeDnsLabel + " · Terapkan otomatis via Root/Shizuku.")
                    : ("Aktif di HP: " + activeDnsLabel + " · Pilih host DNS lalu tempel di menu DNS Pribadi Android.");
                BottomSheetHelper.showOptions(this, "Private DNS (Blokir Iklan)", dnsSub, dnsOpts, curDnsIdx, idx -> {
                    if (canAutoDns && idx == 3) {
                        runBg(() -> {
                            String cmd = "settings put global private_dns_mode opportunistic 2>/dev/null";
                            if (RootHandler.isRooted()) {
                                RootHandler.executeCommand(cmd);
                            } else {
                                com.ilmi.termon.core.ShizukuBridge.exec(cmd);
                            }
                            String after = null;
                            try { after = Settings.Global.getString(getContentResolver(), "private_dns_mode"); } catch (Throwable ignored) {}
                            boolean ok = after == null || "opportunistic".equalsIgnoreCase(after.trim()) || "off".equalsIgnoreCase(after.trim());
                            runUi(() -> {
                                Toast.makeText(this, ok ? "Private DNS dikembalikan ke Otomatis" : "Gagal mengubah Private DNS", Toast.LENGTH_SHORT).show();
                                refreshSummary();
                            });
                        });
                        return;
                    }
                    String host = idx == 1 ? "one.one.one.one" : (idx == 2 ? "dns.quad9.net" : "dns.adguard-dns.com");
                    if (canAutoDns) {
                        runBg(() -> {
                            String cmd = "settings put global private_dns_specifier " + host + " 2>/dev/null; settings put global private_dns_mode hostname 2>/dev/null";
                            if (com.ilmi.termon.core.RootHandler.isRooted()) {
                                com.ilmi.termon.core.RootHandler.executeCommand(cmd);
                            } else {
                                com.ilmi.termon.core.ShizukuBridge.exec(cmd);
                            }
                            String afterMode = null;
                            String afterHost = null;
                            try {
                                afterMode = Settings.Global.getString(getContentResolver(), "private_dns_mode");
                                afterHost = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
                            } catch (Throwable ignored) {}
                            boolean ok = "hostname".equalsIgnoreCase(afterMode != null ? afterMode.trim() : "")
                                && host.equalsIgnoreCase(afterHost != null ? afterHost.trim() : "");
                            runUi(() -> {
                                Toast.makeText(this, ok ? ("Private DNS aktif: " + host) : "Gagal menerapkan Private DNS", Toast.LENGTH_LONG).show();
                                refreshSummary();
                            });
                        });
                        return;
                    }
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("private_dns", host));
                    Toast.makeText(this, host + " disalin, tempel di DNS Pribadi", Toast.LENGTH_LONG).show();
                    try {
                        startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                    } catch (Throwable ignored) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                });
            });
        }

        

        btnPingTest.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            btnPingTest.setEnabled(false);
            tvPingResult.setText("Mengukur latensi ke 1.1.1.1 dan 8.8.8.8...");
            runBg(() -> {
                NetworkMonitor nm = NetworkMonitor.getInstance();
                long p1 = nm.pingHost("1.1.1.1");
                long p2 = nm.pingHost("8.8.8.8");
                boolean online = nm.isInternetReachable();
                String res = "Status Internet: " + (online ? "Terhubung" : "Offline")
                    + "\nCloudflare (1.1.1.1): " + formatPing(p1)
                    + "\nGoogle DNS (8.8.8.8): " + formatPing(p2);
                runUi(() -> {
                    btnPingTest.setEnabled(true);
                    tvPingResult.setText(res);
                    lastAuditContext = res;
                    refreshSummary();
                });
            });
        });
    }

    private void setupFilterTabs() {
        TextView[] tabs = {tabSecAll, tabSecPrivacy, tabSecNetwork, tabSecRoot};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            if (tabs[i] == null) continue;
            AnimationHelper.attachPressScale(tabs[i]);
            tabs[i].setOnClickListener(v -> {
                HapticFeedback.tap(v);
                AnimationHelper.popView(v);
                selectFilterTab(idx);
            });
        }
        selectFilterTab(0);
    }

    private void selectFilterTab(int idx) {
        TextView[] tabs = {tabSecAll, tabSecPrivacy, tabSecNetwork, tabSecRoot};
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] == null) continue;
            boolean active = (i == idx);
            tabs[i].setBackgroundResource(active ? R.drawable.active_pill_bg : 0);
            tabs[i].setTextColor(ContextCompat.getColor(this, active ? R.color.on_accent : R.color.text_secondary));
            tabs[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setAlpha(1f);
        }
        if (sectionAudit != null) sectionAudit.setVisibility(idx == 0 || idx == 1 ? View.VISIBLE : View.GONE);
        if (sectionNetwork != null) sectionNetwork.setVisibility(idx == 0 || idx == 2 ? View.VISIBLE : View.GONE);
        if (sectionRoot != null) sectionRoot.setVisibility(idx == 0 || idx == 3 ? View.VISIBLE : View.GONE);

        if (firstRevealDone) {
            View target = idx == 1 ? sectionAudit : (idx == 2 ? sectionNetwork : (idx == 3 ? sectionRoot : secNetRootView));
            if (target instanceof ViewGroup) {
                AnimationHelper.welcomePage((ViewGroup) target);
            }
        }
    }

    private void setupPrivacyTools() {
        View rowExif = findViewById(R.id.rowStripExif);
        if (rowExif != null) {
            AnimationHelper.attachPressScale(rowExif);
            rowExif.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                exifPhotoPicker.launch("image/*");
            });
        }

        View rowUrlHash = findViewById(R.id.rowCheckUrlHash);
        if (rowUrlHash != null) {
            AnimationHelper.attachPressScale(rowUrlHash);
            rowUrlHash.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                String[] opts = {"Periksa Tautan (Phishing / Redirect)", "Hitung SHA-256 Berkas (APK / ZIP)"};
                BottomSheetHelper.showOptions(this, "Pemeriksa Tautan & Berkas", "Pilih jenis pemeriksaan lokal:", opts, -1, idx -> {
                    if (idx == 0) {
                        BottomSheetHelper.showInput(this, "Cek Keamanan Tautan", "Tempel URL untuk memeriksa HTTPS, pemendek link, dan indikator phishing.", "https://contoh.com", "Periksa", url -> {
                            String res = SecurityToolkit.analyzeUrl(url);
                            lastAuditContext = res;
                            BottomSheetHelper.showConfirm(this, "Hasil Cek Tautan", res, "Tutup", false, null);
                        });
                    } else {
                        shaFilePicker.launch("*/*");
                    }
                });
            });
        }

        View rowClip = findViewById(R.id.rowClearClipboard);
        if (rowClip != null) {
            AnimationHelper.attachPressScale(rowClip);
            rowClip.setOnClickListener(v -> {
                HapticFeedback.success(v);
                boolean ok = SecurityToolkit.clearClipboard(this);
                Toast.makeText(this, ok ? "Clipboard berhasil dibersihkan" : "Gagal membersihkan clipboard", Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void setupRootTools() {
        if (sectionRoot != null && !com.ilmi.termon.core.RootHandler.isRooted()) {
            sectionRoot.setAlpha(0.60f);
        }
        View rowFw = findViewById(R.id.rowRootFirewall);
        if (rowFw != null) {
            AnimationHelper.attachPressScale(rowFw);
            rowFw.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!RootHandler.isRooted()) {
                    Toast.makeText(this, "Firewall Per-Aplikasi memerlukan akses Root", Toast.LENGTH_SHORT).show();
                    return;
                }
                openFirewallPicker();
            });
        }

        View rowConn = findViewById(R.id.rowRootLiveConn);
        if (rowConn != null) {
            AnimationHelper.attachPressScale(rowConn);
            rowConn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!RootHandler.isRooted()) {
                    Toast.makeText(this, "Koneksi Aktif memerlukan akses Root", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, "Membaca koneksi aktif...", Toast.LENGTH_SHORT).show();
                runBg(() -> {
                    String res = SecurityToolkit.getLiveConnectionsRoot();
                    lastAuditContext = res;
                    runUi(() -> BottomSheetHelper.showConfirm(this, "Koneksi Aktif (Root)", res, "Tutup", false, null));
                });
            });
        }

        View rowMagisk = findViewById(R.id.rowRootMagisk);
        if (rowMagisk != null) {
            AnimationHelper.attachPressScale(rowMagisk);
            rowMagisk.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                startActivity(new Intent(this, ModuleManagerActivity.class));
            });
        }

        View rowKernel = findViewById(R.id.rowRootKernelAudit);
        if (rowKernel != null) {
            AnimationHelper.attachPressScale(rowKernel);
            rowKernel.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!com.ilmi.termon.core.RootHandler.isRooted()) {
                    Toast.makeText(this, "Perlu akses Root untuk audit mendalam kernel & partisi", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, "Memindai kernel, modul & partisi /system...", Toast.LENGTH_SHORT).show();
                runBg(() -> {
                    KernelSecurityAuditor.DeepAuditReport rep = KernelSecurityAuditor.runFullAudit(this);
                    StringBuilder sb = new StringBuilder();
                    for (KernelSecurityAuditor.AuditItem it : rep.items) {
                        sb.append("[").append(it.status).append("] ").append(it.title).append("\n").append(it.evidence).append("\n\n");
                    }
                    final String txt = sb.length() > 0 ? sb.toString().trim() : "Tidak ada anomali kernel/partisi terdeteksi.";
                    runUi(() -> BottomSheetHelper.showConfirm(this, "Audit Kernel & Partisi (Root)", txt, "Tutup", false, null));
                });
            });
        }

        View rowQuarantine = findViewById(R.id.rowRootQuarantine);
        if (rowQuarantine != null) {
            AnimationHelper.attachPressScale(rowQuarantine);
            rowQuarantine.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                if (!RootHandler.isRooted()) {
                    Toast.makeText(this, "Karantina Aplikasi memerlukan akses Root", Toast.LENGTH_SHORT).show();
                    return;
                }
                openQuarantinePicker();
            });
        }
    }

    private void openFirewallPicker() {
        runBg(() -> {
            List<SecurityToolkit.AppEntry> apps = SecurityToolkit.listUserAppsForFirewall(this);
            runUi(() -> {
                if (apps.isEmpty()) {
                    Toast.makeText(this, "Tidak ada aplikasi pengguna ditemukan", Toast.LENGTH_SHORT).show();
                    return;
                }
                int limit = Math.min(40, apps.size());
                String[] labels = new String[limit];
                for (int i = 0; i < limit; i++) {
                    SecurityToolkit.AppEntry a = apps.get(i);
                    labels[i] = (a.blocked ? "[DIBLOKIR] " : "") + a.label;
                }
                BottomSheetHelper.showOptions(this, "Firewall Per-Aplikasi (Root)", "Ketuk aplikasi untuk memblokir atau membuka akses internet di perangkat.", labels, -1, idx -> {
                    if (idx < 0 || idx >= limit) return;
                    SecurityToolkit.AppEntry chosen = apps.get(idx);
                    boolean nextBlock = !chosen.blocked;
                    runBg(() -> {
                        boolean ok = SecurityToolkit.toggleAppFirewall(this, chosen.uid, nextBlock);
                        runUi(() -> Toast.makeText(
                            this,
                            ok ? (chosen.label + (nextBlock ? " diblokir dari internet" : " diizinkan ke internet"))
                               : "Butuh akses Root untuk menerapkan Firewall",
                            Toast.LENGTH_SHORT
                        ).show());
                    });
                });
            });
        });
    }

    private void openQuarantinePicker() {
        runBg(() -> {
            List<SecurityToolkit.AppEntry> apps = SecurityToolkit.listUserAppsForFirewall(this);
            runUi(() -> {
                if (apps.isEmpty()) return;
                int limit = Math.min(40, apps.size());
                String[] labels = new String[limit];
                for (int i = 0; i < limit; i++) labels[i] = apps.get(i).label;
                BottomSheetHelper.showOptions(this, "Karantina Aplikasi (Root)", "Pilih aplikasi untuk dibekukan (suspend) atau diaktifkan lagi.", labels, -1, idx -> {
                    if (idx < 0 || idx >= limit) return;
                    SecurityToolkit.AppEntry chosen = apps.get(idx);
                    String[] acts = {"Bekukan (Suspend)", "Aktifkan Kembali (Unsuspend)", "Hapus Aman (--user 0)"};
                    BottomSheetHelper.showOptions(this, chosen.label, chosen.packageName, acts, -1, actIdx -> {
                        if (actIdx == 2) {
                            BottomSheetHelper.showConfirm(
                                this,
                                "Hapus " + chosen.label + "?",
                                "Paket " + chosen.packageName + " akan dihentikan paksa dan dihapus untuk pengguna saat ini tanpa menyentuh partisi sistem.",
                                "Hapus",
                                true,
                                () -> runBg(() -> {
                                    boolean ok = TermonModuleManager.quarantineOrRemoveApp(chosen.packageName, true);
                                    runUi(() -> Toast.makeText(
                                        this,
                                        ok ? (chosen.label + " dihapus aman") : "Paket sistem dilindungi",
                                        Toast.LENGTH_SHORT
                                    ).show());
                                })
                            );
                            return;
                        }
                        boolean suspend = actIdx == 0;
                        runBg(() -> {
                            boolean ok = SecurityToolkit.setAppSuspendedRoot(chosen.packageName, suspend);
                            runUi(() -> Toast.makeText(
                                this,
                                ok ? (chosen.label + (suspend ? " berhasil dibekukan" : " diaktifkan kembali"))
                                   : "Butuh akses Root untuk karantina aplikasi",
                                Toast.LENGTH_SHORT
                            ).show());
                        });
                    });
                });
            });
        });
    }

    private void runSideloadAndCaAudit() {
        scanning = true;
        setScanControlsEnabled(false);
        scanProgressBar.setVisibility(View.VISIBLE);
        scanProgressBar.setIndeterminate(true);
        updateScanBadge("MEMINDAI", R.color.blue);
        tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Memeriksa aplikasi sideload, mode debug & sertifikat CA...");

        runBg(() -> {
            String res = SecurityToolkit.auditSideloadAndCa(this);
            lastAuditContext = res;
            boolean warn = res.contains("WASPADA");
            runUi(() -> {
                scanning = false;
                setScanControlsEnabled(true);
                scanProgressBar.setIndeterminate(false);
                AnimationHelper.animateProgress(scanProgressBar, 100);
                tvScanSummaryBox.setVisibility(View.VISIBLE);
                tvScanSummaryBox.setText(res);
                updateScanBadge(warn ? "WASPADA" : "SELESAI", warn ? R.color.red : R.color.accent);
                tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Audit Sideload & Sertifikat CA selesai");
                AnimationHelper.pulse(tvScanBadge);
            });
        });
    }

    private void buildChecklistRows() {
        scanChecklistContainer.setVisibility(View.VISIBLE);
        scanChecklistContainer.removeAllViews();
        int padV = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5, getResources().getDisplayMetrics()));
        int iconW = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20, getResources().getDisplayMetrics()));
        for (int i = 0; i < AUDIT_STEPS.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, padV, 0, padV);

            TextView icon = new TextView(this);
            icon.setLayoutParams(new LinearLayout.LayoutParams(iconW, ViewGroup.LayoutParams.WRAP_CONTENT));
            icon.setText("•");
            icon.setTextColor(ContextCompat.getColor(this, R.color.text_tertiary));
            icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            icon.setTypeface(null, Typeface.BOLD);

            TextView label = new TextView(this);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            label.setText(AUDIT_STEPS[i]);
            label.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

            TextView state = new TextView(this);
            state.setText("Menunggu");
            state.setTextColor(ContextCompat.getColor(this, R.color.text_tertiary));
            state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);

            row.addView(icon);
            row.addView(label);
            row.addView(state);
            scanChecklistContainer.addView(row);

            stepIcons[i] = icon;
            stepLabels[i] = label;
            stepStates[i] = state;
        }
    }

    private void setStepState(int idx, String iconChar, String stateText, int iconColorRes, int labelColorRes, boolean bold) {
        if (idx < 0 || idx >= AUDIT_STEPS.length || stepIcons[idx] == null) return;
        stepIcons[idx].setText(iconChar);
        stepIcons[idx].setTextColor(ContextCompat.getColor(this, iconColorRes));
        stepLabels[idx].setTextColor(ContextCompat.getColor(this, labelColorRes));
        stepLabels[idx].setTypeface(null, bold ? Typeface.BOLD : Typeface.NORMAL);
        stepStates[idx].setText(stateText);
        stepStates[idx].setTextColor(ContextCompat.getColor(this, iconColorRes));
    }

    private void runDeepSecurityScan() {
        scanning = true;
        setScanControlsEnabled(false);
        btnCleanThreats.setVisibility(View.GONE);
        tvScanSummaryBox.setVisibility(View.GONE);
        scanProgressBar.setVisibility(View.VISIBLE);
        scanProgressBar.setIndeterminate(true);
        updateScanBadge("AUDIT", R.color.blue);
        tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Memeriksa sistem, izin, dan jaringan...");

        runBg(() -> {
            KernelSecurityAuditor.DeepAuditReport report = KernelSecurityAuditor.runFullAudit(this);
            StringBuilder aiCtx = new StringBuilder();
            aiCtx.append("Skor Audit: ").append(report.score).append("/100 (")
                .append(report.rooted ? "Root" : "Non-Root").append(")\n");
            for (KernelSecurityAuditor.AuditItem it : report.items) {
                aiCtx.append("- [").append(it.status).append("] ").append(it.title).append(": ").append(it.evidence).append("\n");
            }
            lastAuditContext = aiCtx.toString().trim();

            runUi(() -> {
                scanning = false;
                setScanControlsEnabled(true);
                scanProgressBar.setIndeterminate(false);
                AnimationHelper.animateProgress(scanProgressBar, 100);

                if (tvSecurityScore != null) {
                    AnimationHelper.animateNumber(tvSecurityScore, 0, report.score, "/100");
                }
                if (tvScoreBreakdown != null) {
                    tvScoreBreakdown.setText(
                        "Kernel " + (report.kernelIssues == 0 ? "OK" : report.kernelIssues + " isu")
                        + " · Proses " + (report.processIssues == 0 ? "OK" : report.processIssues + " isu")
                        + " · Jaringan " + (report.networkIssues == 0 ? "OK" : report.networkIssues + " isu")
                        + " · Privasi " + (report.privacyIssues == 0 ? "OK" : report.privacyIssues + " isu")
                    );
                }

                renderForensicItems(report.items);

                boolean clean = report.score >= 85;
                updateScanBadge(clean ? "AMAN" : (report.score >= 65 ? "TINJAU" : "WASPADA"),
                    clean ? R.color.accent : (report.score >= 65 ? R.color.orange : R.color.red));
                tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Audit selesai (" + (report.rooted ? "Mode Root" : "Mode Non-Root") + ") · Ketuk item untuk bukti teknis");
                btnCleanThreats.setVisibility((report.rooted && (report.processIssues > 0 || report.networkIssues > 0)) ? View.VISIBLE : View.GONE);
                AnimationHelper.pulse(tvScanBadge);
            });
        });
    }

    private void renderForensicItems(List<KernelSecurityAuditor.AuditItem> items) {
        scanChecklistContainer.setVisibility(View.VISIBLE);
        scanChecklistContainer.removeAllViews();
        int padV = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6, getResources().getDisplayMetrics()));
        int iconW = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 22, getResources().getDisplayMetrics()));
        for (KernelSecurityAuditor.AuditItem item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, padV, 0, padV);

            boolean isOk = "AMAN".equals(item.status) || "INFO".equals(item.status);
            boolean isWarn = "WASPADA".equals(item.status);
            int colRes = isWarn ? R.color.red : ("TINJAU".equals(item.status) ? R.color.orange : R.color.accent);

            TextView icon = new TextView(this);
            icon.setLayoutParams(new LinearLayout.LayoutParams(iconW, ViewGroup.LayoutParams.WRAP_CONTENT));
            icon.setText(isOk ? "✓" : "!");
            icon.setTextColor(ContextCompat.getColor(this, colRes));
            icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            icon.setTypeface(null, Typeface.BOLD);

            TextView label = new TextView(this);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            label.setText(item.title);
            label.setTextColor(ContextCompat.getColor(this, R.color.text));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

            TextView state = new TextView(this);
            state.setText(item.status);
            state.setTextColor(ContextCompat.getColor(this, colRes));
            state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            state.setTypeface(null, Typeface.BOLD);

            row.addView(icon);
            row.addView(label);
            row.addView(state);
            AnimationHelper.attachPressScale(row);
            row.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                BottomSheetHelper.showConfirm(
                    this,
                    item.category + " · " + item.title,
                    "Status: " + item.status + "\n\nBukti teknis:\n" + item.evidence,
                    "Tutup",
                    false,
                    null
                );
            });
            scanChecklistContainer.addView(row);
        }
    }

    private void runPortScan() {
        scanning = true;
        setScanControlsEnabled(false);
        btnCleanThreats.setVisibility(View.GONE);
        scanProgressBar.setVisibility(View.VISIBLE);
        scanProgressBar.setIndeterminate(false);
        scanProgressBar.setProgress(35);
        updateScanBadge("MEMINDAI", R.color.blue);
        tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Memeriksa 15 port lokal berisiko...");
        setStepState(5, "›", "Memeriksa...", R.color.blue, R.color.text, true);

        runBg(() -> {
            List<SecurityScanner.PortInfo> ports = SecurityScanner.scanPorts(this);
            List<SecurityScanner.PortInfo> openList = new ArrayList<>();
            int checked = ports != null ? ports.size() : 0;
            if (ports != null) {
                for (SecurityScanner.PortInfo p : ports) {
                    if ("LISTENING".equals(p.status)) {
                        openList.add(p);
                    }
                }
            }
            try { Thread.sleep(160); } catch (InterruptedException ignored) {}

            StringBuilder sb = new StringBuilder();
            if (openList.isEmpty()) {
                sb.append("Semua ").append(checked).append(" port berisiko (SSH, ADB-WiFi, Frida, Backdoor) dalam kondisi tertutup.");
            } else {
                sb.append("Ditemukan ").append(openList.size()).append(" port berisiko dalam status terbuka:");
                for (SecurityScanner.PortInfo p : openList) {
                    sb.append("\n• Port ").append(p.port).append(" (").append(p.protocol).append(") · ").append(p.service);
                }
            }
            final String out = sb.toString().trim();
            lastAuditContext = out;
            final boolean isClean = openList.isEmpty();
            runUi(() -> {
                scanning = false;
                setScanControlsEnabled(true);
                AnimationHelper.animateProgress(scanProgressBar, 100);
                setStepState(5, isClean ? "✓" : "!", isClean ? "Aman" : openList.size() + " terbuka", isClean ? R.color.accent : R.color.red, R.color.text, !isClean);
                tvScanSummaryBox.setVisibility(View.VISIBLE);
                tvScanSummaryBox.setText(out);
                if (isClean) {
                    updateScanBadge("AMAN", R.color.accent);
                    tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Pemindaian port selesai · 0 port berisiko");
                } else {
                    updateScanBadge("WASPADA", R.color.red);
                    tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Ditemukan " + openList.size() + " port berisiko terbuka");
                    if (RootHandler.isRooted()) btnCleanThreats.setVisibility(View.VISIBLE);
                }
                AnimationHelper.pulse(tvScanBadge);
                BottomSheetHelper.showConfirm(SecurityNetworkActivity.this, isClean ? "Port Lokal Aman" : "Port Berisiko Terbuka", out, "Tutup", false, null);
            });
        });
    }

    private void setScanControlsEnabled(boolean enabled) {
        if (btnScanMalware != null) btnScanMalware.setEnabled(enabled);
        if (btnScanPorts != null) btnScanPorts.setEnabled(enabled);
        if (btnAuditPermissions != null) btnAuditPermissions.setEnabled(enabled);
        if (btnAuditSideloadCa != null) btnAuditSideloadCa.setEnabled(enabled);
        if (btnCleanThreats != null) btnCleanThreats.setEnabled(enabled);
    }

    private void updateScanBadge(String label, int colorRes) {
        if (tvScanBadge == null) return;
        tvScanBadge.setVisibility(View.VISIBLE);
        tvScanBadge.setText(label);
        tvScanBadge.setTextColor(ContextCompat.getColor(this, colorRes));
    }

    private String formatPing(long ms) {
        if (ms < 0) return "Timeout";
        String qual = ms <= 50 ? "Sangat Baik" : (ms <= 120 ? "Baik" : "Tinggi");
        return ms + " ms (" + qual + ")";
    }

    private void refreshSummary() {
        runBg(() -> {
            NetworkMonitor nm = NetworkMonitor.getInstance();
            String connType = nm.isWifiEnabled() ? "Wi-Fi" : (nm.isMobileDataEnabled() ? "Data Seluler" : "Offline");
            String vpn = nm.isVpnActive() ? "Aktif" : "Tidak Aktif";
            String ip = nm.getLocalIp();
            if (ip == null || ip.isEmpty()) ip = "-";
            boolean rooted = SecurityToolkit.isRootAvailable();
            boolean ad = rooted && StealthAdBlocker.isEnabled(this);
            final String sum = "Koneksi: " + connType + " · AdBlocker " + (ad ? "Aktif" : "Nonaktif");
            final String det = "IP Lokal: " + ip + " · VPN: " + vpn;
            runUi(() -> {
                if (tvSummary != null) tvSummary.setText(sum);
                if (tvDetail != null) tvDetail.setText(det);
                if (tvRootModeChip != null) {
                    tvRootModeChip.setText(rooted ? "ROOT" : "STANDAR");
                    tvRootModeChip.setTextColor(ContextCompat.getColor(this, rooted ? R.color.accent : R.color.text_secondary));
                }
                if (!firstRevealDone && skeletonSecurity != null && secNetRootView != null) {
                    firstRevealDone = true;
                    AnimationHelper.crossFade(skeletonSecurity, secNetRootView);
                    if (secNetRootView instanceof ViewGroup) {
                        AnimationHelper.welcomePage((ViewGroup) secNetRootView);
                    }
                }
            });
        });
    }

    private void runPrivacyPermissionAudit() {
        scanning = true;
        setScanControlsEnabled(false);
        btnCleanThreats.setVisibility(View.GONE);
        scanProgressBar.setVisibility(View.VISIBLE);
        scanProgressBar.setIndeterminate(false);
        AnimationHelper.animateProgress(scanProgressBar, 30);
        updateScanBadge("MEMINDAI", R.color.blue);
        tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Mengaudit izin kamera, mikrofon, lokasi & SMS...");
        setStepState(3, "›", "Memeriksa...", R.color.blue, R.color.text, true);

        runBg(() -> {
            List<String> riskyApps = new ArrayList<>();
            int scannedApps = 0;
            try {
                android.content.pm.PackageManager pm = getPackageManager();
                List<android.content.pm.PackageInfo> pkgs = pm.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS);
                String selfPkg = getPackageName();
                for (android.content.pm.PackageInfo pi : pkgs) {
                    if (pi.packageName == null || pi.packageName.equals(selfPkg)) continue;
                    if (pi.applicationInfo != null && (pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    scannedApps++;
                    if (pi.requestedPermissions == null) continue;
                    boolean cam = false, mic = false, loc = false, sms = false, call = false;
                    for (String perm : pi.requestedPermissions) {
                        if ("android.permission.CAMERA".equals(perm)) cam = true;
                        else if ("android.permission.RECORD_AUDIO".equals(perm)) mic = true;
                        else if ("android.permission.ACCESS_FINE_LOCATION".equals(perm)) loc = true;
                        else if ("android.permission.READ_SMS".equals(perm)) sms = true;
                        else if ("android.permission.READ_CALL_LOG".equals(perm)) call = true;
                    }
                    int score = (cam ? 1 : 0) + (mic ? 1 : 0) + (loc ? 1 : 0) + (sms ? 2 : 0) + (call ? 2 : 0);
                    if (score >= 4) {
                        CharSequence lbl = pi.applicationInfo != null ? pi.applicationInfo.loadLabel(pm) : pi.packageName;
                        String name = lbl != null ? lbl.toString() : pi.packageName;
                        List<String> tags = new ArrayList<>();
                        if (cam) tags.add("Kamera");
                        if (mic) tags.add("Mikrofon");
                        if (loc) tags.add("Lokasi");
                        if (sms) tags.add("SMS");
                        if (call) tags.add("Log Panggilan");
                        riskyApps.add(name + " (" + String.join(", ", tags) + ")");
                    }
                }
            } catch (Exception ignored) {}

            final int total = scannedApps;
            StringBuilder sb = new StringBuilder();
            if (riskyApps.isEmpty()) {
                sb.append("Selesai memeriksa ").append(total).append(" aplikasi pengguna.\nTidak ditemukan aplikasi dengan kombinasi izin pengawasan berisiko tinggi.");
            } else {
                sb.append("Diperiksa ").append(total).append(" aplikasi · ").append(riskyApps.size()).append(" meminta izin sensitif gabungan:\n");
                int max = Math.min(10, riskyApps.size());
                for (int i = 0; i < max; i++) {
                    sb.append("\n• ").append(riskyApps.get(i));
                }
                if (riskyApps.size() > max) sb.append("\n...dan ").append(riskyApps.size() - max).append(" aplikasi lainnya.");
            }
            final String out = sb.toString().trim();
            lastAuditContext = out;
            final boolean isClean = riskyApps.isEmpty();
            runUi(() -> {
                scanning = false;
                setScanControlsEnabled(true);
                AnimationHelper.animateProgress(scanProgressBar, 100);
                setStepState(3, isClean ? "✓" : "!", isClean ? "Aman" : riskyApps.size() + " izin", isClean ? R.color.accent : R.color.orange, R.color.text, !isClean);
                tvScanSummaryBox.setVisibility(View.VISIBLE);
                tvScanSummaryBox.setText(out);
                updateScanBadge(isClean ? "AMAN" : "TINJAU", isClean ? R.color.accent : R.color.orange);
                tvScanPhase.setVisibility(View.VISIBLE); tvScanPhase.setText("Audit privasi selesai · " + total + " aplikasi diperiksa");
                AnimationHelper.pulse(tvScanBadge);
            });
        });
    }

    private void runDnsSslAudit() {
        
        tvPingResult.setText("Memeriksa Private DNS, resolusi IP, dan enkripsi TLS...");
        runBg(() -> {
            String pDnsMode = "otomatis/nonaktif";
            String pDnsHost = "-";
            try {
                String m = android.provider.Settings.Global.getString(getContentResolver(), "private_dns_mode");
                String h = android.provider.Settings.Global.getString(getContentResolver(), "private_dns_specifier");
                if (m != null && !m.isEmpty()) pDnsMode = m;
                if (h != null && !h.isEmpty()) pDnsHost = h;
            } catch (Exception ignored) {}

            String dnsIp = "Gagal";
            try {
                dnsIp = java.net.InetAddress.getByName("one.one.one.one").getHostAddress();
            } catch (Exception ignored) {}

            String tlsInfo = "Gagal terhubung";
            try {
                javax.net.ssl.SSLSocketFactory sf = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                try (javax.net.ssl.SSLSocket sock = (javax.net.ssl.SSLSocket) sf.createSocket()) {
                    sock.connect(new java.net.InetSocketAddress("1.1.1.1", 443), 5000);
                    sock.setSoTimeout(5000);
                    sock.startHandshake();
                    javax.net.ssl.SSLSession sess = sock.getSession();
                    tlsInfo = sess.getProtocol() + " (Aman)";
                }
            } catch (Exception e) {
                tlsInfo = "Gagal: " + e.getClass().getSimpleName();
            }

            final String res = "Private DNS : " + pDnsMode + ("hostname".equals(pDnsMode) ? (" (" + pDnsHost + ")") : "")
                + "\nResolusi DNS: one.one.one.one -> " + dnsIp
                + "\nEnkripsi TLS: " + tlsInfo;
            lastAuditContext = res;
            runUi(() -> {
                
                tvPingResult.setText(res);
                refreshSummary();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSummary();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.tab_enter_left, R.anim.tab_exit_right);
    }
}
