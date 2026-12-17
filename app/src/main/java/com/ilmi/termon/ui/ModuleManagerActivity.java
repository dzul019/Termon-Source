package com.ilmi.termon.ui;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.google.android.material.button.MaterialButton;
import com.ilmi.termon.R;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.core.TermonModuleManager;
import com.ilmi.termon.ui.widget.TermonSwitch;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.ArrayList;
import java.util.List;

public class ModuleManagerActivity extends AppCompatActivity {
    private final java.util.concurrent.ExecutorService bgExec = java.util.concurrent.Executors.newFixedThreadPool(2);
    private TextView tvStatusPill, tvBootLog;
    private MaterialButton btnPrimaryAction, btnUninstall, btnResetKernel, btnShizuku;
    private ProgressBar moduleActionProgress;

    private static class PillarBinding {
        final TermonSwitch sw;
        final String prefKey;
        final boolean defVal;

        PillarBinding(TermonSwitch sw, String prefKey, boolean defVal) {
            this.sw = sw;
            this.prefKey = prefKey;
            this.defVal = defVal;
        }
    }

    private final List<PillarBinding> pillarSwitches = new ArrayList<>();
    private boolean rooted = false;
    private boolean installed = false;
    private boolean syncing = false;
    private boolean busyAction = false;

    private void runBg(Runnable r) {
        try {
            if (!bgExec.isShutdown()) bgExec.execute(r);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_module_manager);

        View root = findViewById(R.id.moduleRootContainer);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (root != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return androidx.core.view.WindowInsetsCompat.CONSUMED;
            });
        }

        View btnBack = findViewById(R.id.btnBack);
        if (btnBack != null) {
            AnimationHelper.attachPressScale(btnBack);
            btnBack.setOnClickListener(v -> finish());
        }

        TextView tvModName = findViewById(R.id.tvModName);
        if (tvModName != null) {
            tvModName.setText("termon_bridge v" + TermonModuleManager.MODULE_VERSION);
        }

        tvStatusPill = findViewById(R.id.tvStatusPill);
        tvBootLog = findViewById(R.id.tvBootLog);
        moduleActionProgress = findViewById(R.id.moduleActionProgress);
        btnPrimaryAction = findViewById(R.id.btnPrimaryAction);
        btnUninstall = findViewById(R.id.btnUninstall);
        btnResetKernel = findViewById(R.id.btnResetKernel);
        btnShizuku = findViewById(R.id.btnShizuku);

        btnPrimaryAction.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!rooted || busyAction) return;
            final boolean wasInstalled = installed;
            setBusy(true);
            runBg(() -> {
                boolean ok = TermonModuleManager.installOrUpdateModule(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    if (ok) {
                        HapticFeedback.success(v);
                        Toast.makeText(this, wasInstalled ? "Modul berhasil diperbarui" : "Modul berhasil dipasang", Toast.LENGTH_SHORT).show();
                    } else {
                        HapticFeedback.error(v);
                        Toast.makeText(this, wasInstalled ? "Gagal memperbarui modul" : "Gagal memasang modul", Toast.LENGTH_SHORT).show();
                    }
                });
                refreshStateAsync();
            });
        });

        btnUninstall.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!rooted || busyAction) return;
            setBusy(true);
            runBg(() -> {
                boolean ok = TermonModuleManager.uninstallModule();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    if (ok) {
                        HapticFeedback.success(v);
                        Toast.makeText(this, "Modul berhasil dicopot", Toast.LENGTH_SHORT).show();
                    } else {
                        HapticFeedback.error(v);
                        Toast.makeText(this, "Gagal mencopot modul", Toast.LENGTH_SHORT).show();
                    }
                });
                refreshStateAsync();
            });
        });

        btnResetKernel.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (busyAction) return;
            setBusy(true);
            runBg(() -> {
                boolean ok = TermonModuleManager.resetKernelToFactory(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false);
                    Toast.makeText(this, ok ? "Kernel & refresh rate dikembalikan ke bawaan pabrik" : "Butuh Root atau Shizuku aktif", Toast.LENGTH_SHORT).show();
                });
                refreshStateAsync();
            });
        });

        updateShizukuButton();
        btnShizuku.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (busyAction) return;
            if (ShizukuBridge.isReady()) {
                setBusy(true);
                runBg(() -> {
                    boolean wlOk = ShizukuBridge.whitelistBatteryAndBackground(this);
                    boolean accOk = ShizukuBridge.reviveAccessibility(this);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        setBusy(false);
                        String msg;
                        if (wlOk && accOk) {
                            HapticFeedback.success(v);
                            msg = "Whitelist baterai & aksesibilitas disinkronkan";
                        } else if (wlOk) {
                            msg = "Whitelist baterai aktif; sinkronisasi aksesibilitas gagal";
                        } else if (accOk) {
                            msg = "Aksesibilitas disinkronkan; whitelist baterai gagal";
                        } else {
                            HapticFeedback.error(v);
                            msg = "Sinkronisasi Shizuku gagal dijalankan";
                        }
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    });
                });
            } else if (ShizukuBridge.requestPermission()) {
                Toast.makeText(this, "Setujui popup izin Shizuku di layar", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Buka & jalankan aplikasi Shizuku dulu (Wireless Debugging)", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout pillarsList = findViewById(R.id.pillarsList);
        if (pillarsList != null) {
            addPillarRow(pillarsList, R.drawable.ic_sec_perm, "Izin & Anti-OOM Otomatis", "Beri izin sistem & jaga Termon kebal kill (-900)", TermonModuleManager.KEY_PERM, true, true);
            addPillarRow(pillarsList, R.drawable.ic_tel_cpu, "Jembatan Performa & Daya", "Sinkron mode Game, CPU & Limit Cas ke kernel", TermonModuleManager.KEY_PERF, true, true);
            addPillarRow(pillarsList, R.drawable.ic_sec_dns, "Blokir Iklan Tanpa VPN", "Bind-mount hosts systemless tanpa ikon VPN", TermonModuleManager.KEY_HOSTS, false, true);
            addPillarRow(pillarsList, R.drawable.ic_sec_port, "Penguat Jaringan (TCP BBR)", "Aktifkan BBR, fq_codel & fastopen di kernel", TermonModuleManager.KEY_NET, true, false);
        }

        ViewGroup content = findViewById(R.id.moduleContentContainer);
        if (content != null) {
            AnimationHelper.welcomePage(content);
        }
        refreshStateAsync();
    }

    private void updateShizukuButton() {
        if (btnShizuku == null) return;
        boolean shzReadyBtn = ShizukuBridge.isReady();
        btnShizuku.setText(shzReadyBtn ? "Shizuku" : "Izin Shizuku");
        if (shzReadyBtn && !rooted) {
            btnShizuku.setIconResource(R.drawable.ic_badge_partial);
            btnShizuku.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            btnShizuku.setIconSize(dp(14));
            btnShizuku.setIconPadding(dp(4));
            btnShizuku.setIconTint(null);
        } else {
            btnShizuku.setIcon(null);
        }
    }

    private void setBusy(boolean busy) {
        busyAction = busy;
        if (moduleActionProgress != null) {
            moduleActionProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        if (btnPrimaryAction != null) btnPrimaryAction.setEnabled(!busy && rooted);
        if (btnUninstall != null) btnUninstall.setEnabled(!busy && rooted && installed);
        if (btnResetKernel != null) btnResetKernel.setEnabled(!busy);
        if (btnShizuku != null) btnShizuku.setEnabled(!busy);
    }

    private void addPillarRow(LinearLayout parent, int iconRes, String title, String desc, final String prefKey, boolean defVal, boolean dividerAfter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        FrameLayout badge = new FrameLayout(this);
        badge.setBackgroundResource(R.drawable.bg_termon_icon_badge);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(36), dp(36));
        blp.rightMargin = dp(12);
        badge.setLayoutParams(blp);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(ContextCompat.getColor(this, R.color.text));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(18), dp(18));
        ilp.gravity = Gravity.CENTER;
        iv.setLayoutParams(ilp);
        badge.addView(iv);
        row.addView(badge);

        LinearLayout txtCol = new LinearLayout(this);
        txtCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(10);
        txtCol.setLayoutParams(tlp);
        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(ContextCompat.getColor(this, R.color.text));
        tvT.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvT.setTypeface(null, Typeface.BOLD);
        txtCol.addView(tvT);
        TextView tvD = new TextView(this);
        tvD.setText(desc);
        tvD.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        tvD.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        txtCol.addView(tvD);
        row.addView(txtCol);

        TermonSwitch sw = new TermonSwitch(this);
        sw.setChecked(false);
        sw.setEnabled(false);
        sw.setAlpha(0.55f);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncing) return;
            HapticFeedback.tap(buttonView);
            runBg(() -> {
                TermonModuleManager.setFlagEnabled(this, prefKey, isChecked);
                String log = TermonModuleManager.readLastBootLog();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (tvBootLog != null) tvBootLog.setText(log);
                });
            });
        });
        pillarSwitches.add(new PillarBinding(sw, prefKey, defVal));
        row.addView(sw);
        parent.addView(row);

        if (dividerAfter) {
            View div = new View(this);
            div.setBackgroundColor(ContextCompat.getColor(this, R.color.stroke));
            div.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));
            parent.addView(div);
        }
    }

    private void refreshStateAsync() {
        runBg(() -> {
            final boolean r = RootHandler.isRooted();
            final boolean inst = r && TermonModuleManager.isModuleInstalled();
            final String log = inst
                ? TermonModuleManager.readLastBootLog()
                : (r ? "Siap dipasang tanpa menyentuh partisi /system." : "Butuh akses Root (Magisk / KernelSU / APatch) untuk memasang modul.");
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                rooted = r;
                installed = inst;
                updateShizukuButton();

                int okColor = ContextCompat.getColor(this, R.color.positive);
                int mutedColor = ContextCompat.getColor(this, R.color.text_secondary);
                GradientDrawable pillBg = new GradientDrawable();
                pillBg.setCornerRadius(dp(10));

                if (!r) {
                    tvStatusPill.setText("Perlu Root");
                    tvStatusPill.setTextColor(mutedColor);
                    pillBg.setColor(ColorUtils.setAlphaComponent(mutedColor, 32));
                    btnPrimaryAction.setText("Akses Root Belum Aktif");
                    btnPrimaryAction.setEnabled(false);
                    btnPrimaryAction.setAlpha(0.55f);
                    btnUninstall.setVisibility(View.GONE);
                } else if (inst) {
                    tvStatusPill.setText("Aktif v" + TermonModuleManager.MODULE_VERSION);
                    tvStatusPill.setTextColor(okColor);
                    pillBg.setColor(ColorUtils.setAlphaComponent(okColor, 36));
                    btnPrimaryAction.setText("Perbarui Modul");
                    btnPrimaryAction.setEnabled(!busyAction);
                    btnPrimaryAction.setAlpha(1f);
                    btnUninstall.setVisibility(View.VISIBLE);
                    btnUninstall.setEnabled(!busyAction);
                } else {
                    tvStatusPill.setText("Belum Terpasang");
                    tvStatusPill.setTextColor(mutedColor);
                    pillBg.setColor(ColorUtils.setAlphaComponent(mutedColor, 32));
                    btnPrimaryAction.setText("Pasang Modul");
                    btnPrimaryAction.setEnabled(!busyAction);
                    btnPrimaryAction.setAlpha(1f);
                    btnUninstall.setVisibility(View.GONE);
                }
                tvStatusPill.setBackground(pillBg);
                tvBootLog.setText(log);

                boolean pillarsActive = r && inst;
                syncing = true;
                for (PillarBinding b : pillarSwitches) {
                    b.sw.setEnabled(pillarsActive);
                    b.sw.setAlpha(pillarsActive ? 1f : 0.55f);
                    b.sw.setChecked(pillarsActive && TermonModuleManager.isFlagEnabled(this, b.prefKey, b.defVal));
                }
                syncing = false;
            });
        });
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStateAsync();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { bgExec.shutdownNow(); } catch (Throwable ignored) {}
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
