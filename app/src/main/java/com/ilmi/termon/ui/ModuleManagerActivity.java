package com.ilmi.termon.ui;

import android.content.res.ColorStateList;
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
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.ilmi.termon.R;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.TermonModuleManager;
import com.ilmi.termon.ui.widget.TermonSwitch;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.ArrayList;
import java.util.List;

public class ModuleManagerActivity extends AppCompatActivity {
    private final java.util.concurrent.ExecutorService bgExec = java.util.concurrent.Executors.newFixedThreadPool(2);
    private void runBg(Runnable r) {
        try { if (!bgExec.isShutdown()) bgExec.execute(r); } catch (Throwable ignored) {}
    }
    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { bgExec.shutdownNow(); } catch (Throwable ignored) {}
    }
    private TextView tvStatusPill, tvBootLog;
    private MaterialButton btnPrimaryAction, btnUninstall;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        overridePendingTransition(R.anim.fade_scale_in, R.anim.fade_scale_out);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        setContentView(root);

        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });

        int pad = dp(16);
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(pad, dp(12), pad, dp(10));

        FrameLayout backBtn = new FrameLayout(this);
        backBtn.setBackgroundResource(R.drawable.bg_termon_icon_badge);
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bblp.rightMargin = dp(12);
        backBtn.setLayoutParams(bblp);
        TextView backArrow = new TextView(this);
        backArrow.setText("←");
        backArrow.setTextColor(ContextCompat.getColor(this, R.color.text));
        backArrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        backArrow.setGravity(Gravity.CENTER);
        backBtn.addView(backArrow);
        AnimationHelper.attachPressScale(backBtn);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ttl = new TextView(this);
        ttl.setText("Modul Systemless");
        ttl.setTextColor(ContextCompat.getColor(this, R.color.text));
        ttl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        ttl.setTypeface(null, Typeface.BOLD);
        titleCol.addView(ttl);
        TextView sub = new TextView(this);
        sub.setText("Jembatan Magisk / KernelSU / APatch");
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        titleCol.addView(sub);
        topBar.addView(titleCol);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, dp(4), pad, dp(24));

        MaterialCardView hero = createCard();
        LinearLayout heroBody = new LinearLayout(this);
        heroBody.setOrientation(LinearLayout.VERTICAL);
        heroBody.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout heroBadge = new FrameLayout(this);
        heroBadge.setBackgroundResource(R.drawable.bg_termon_icon_badge);
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(dp(42), dp(42));
        hblp.rightMargin = dp(12);
        heroBadge.setLayoutParams(hblp);
        ImageView heroIc = new ImageView(this);
        heroIc.setImageResource(R.drawable.ic_sec_firewall);
        heroIc.setColorFilter(ContextCompat.getColor(this, R.color.text));
        FrameLayout.LayoutParams hilp = new FrameLayout.LayoutParams(dp(20), dp(20));
        hilp.gravity = Gravity.CENTER;
        heroIc.setLayoutParams(hilp);
        heroBadge.addView(heroIc);
        heroTop.addView(heroBadge);

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hilpInfo = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hilpInfo.rightMargin = dp(8);
        heroInfo.setLayoutParams(hilpInfo);
        TextView modName = new TextView(this);
        modName.setText("termon_bridge v" + TermonModuleManager.MODULE_VERSION);
        modName.setTextColor(ContextCompat.getColor(this, R.color.text));
        modName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        modName.setTypeface(null, Typeface.BOLD);
        modName.setMaxLines(2);
        modName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroInfo.addView(modName);
        TextView modMeta = new TextView(this);
        modMeta.setText("Nol modifikasi /system · Aman anti-bootloop");
        modMeta.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        modMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        heroInfo.addView(modMeta);
        heroTop.addView(heroInfo);

        tvStatusPill = new TextView(this);
        tvStatusPill.setText("MEMERIKSA");
        tvStatusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvStatusPill.setTypeface(null, Typeface.BOLD);
        tvStatusPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        tvStatusPill.setMaxLines(1);
        tvStatusPill.setSingleLine(true);
        heroTop.addView(tvStatusPill);
        heroBody.addView(heroTop);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(14);
        btnRow.setLayoutParams(brlp);

        btnPrimaryAction = new MaterialButton(this);
        btnPrimaryAction.setText("Pasang Modul");
        btnPrimaryAction.setAllCaps(false);
        btnPrimaryAction.setCornerRadius(dp(12));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnPrimaryAction.setLayoutParams(pblp);
        AnimationHelper.attachPressScale(btnPrimaryAction);
        btnPrimaryAction.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!rooted) return;
            btnPrimaryAction.setEnabled(false);
            runBg(() -> {
                TermonModuleManager.installOrUpdateModule(this);
                refreshStateAsync();
            });
        });
        btnRow.addView(btnPrimaryAction);

        btnUninstall = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnUninstall.setText("Copot");
        btnUninstall.setAllCaps(false);
        btnUninstall.setCornerRadius(dp(12));
        btnUninstall.setVisibility(View.GONE);
        LinearLayout.LayoutParams ublp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ublp.leftMargin = dp(8);
        btnUninstall.setLayoutParams(ublp);
        AnimationHelper.attachPressScale(btnUninstall);
        btnUninstall.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (!rooted) return;
            btnUninstall.setEnabled(false);
            runBg(() -> {
                TermonModuleManager.uninstallModule();
                refreshStateAsync();
            });
        });
        btnRow.addView(btnUninstall);
        heroBody.addView(btnRow);

        LinearLayout safeRow = new LinearLayout(this);
        safeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = dp(8);
        safeRow.setLayoutParams(srlp);

        MaterialButton btnResetKernel = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnResetKernel.setText("Reset Kernel");
        btnResetKernel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnResetKernel.setPadding(dp(8), 0, dp(8), 0);
        btnResetKernel.setMinWidth(0);
        btnResetKernel.setMinimumWidth(0);
        btnResetKernel.setMaxLines(1);
        btnResetKernel.setSingleLine(true);
        btnResetKernel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btnResetKernel.setAllCaps(false);
        btnResetKernel.setCornerRadius(dp(12));
        LinearLayout.LayoutParams rklp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        btnResetKernel.setLayoutParams(rklp);
        AnimationHelper.attachPressScale(btnResetKernel);
        btnResetKernel.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            btnResetKernel.setEnabled(false);
            runBg(() -> {
                boolean ok = TermonModuleManager.resetKernelToFactory(this);
                runOnUiThread(() -> {
                    btnResetKernel.setEnabled(true);
                    android.widget.Toast.makeText(this, ok ? "Kernel & refresh rate dikembalikan ke bawaan pabrik" : "Butuh Root atau Shizuku aktif", android.widget.Toast.LENGTH_SHORT).show();
                });
                refreshStateAsync();
            });
        });
        safeRow.addView(btnResetKernel);

        MaterialButton btnShizuku = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        boolean shzReadyBtn = com.ilmi.termon.core.ShizukuBridge.isReady();
        btnShizuku.setText(shzReadyBtn ? "Shizuku" : "Izin Shizuku");
        btnShizuku.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnShizuku.setPadding(dp(8), 0, dp(8), 0);
        btnShizuku.setMinWidth(0);
        btnShizuku.setMinimumWidth(0);
        if (shzReadyBtn && !rooted) {
            btnShizuku.setIconResource(R.drawable.ic_badge_partial);
            btnShizuku.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            btnShizuku.setIconSize(dp(14));
            btnShizuku.setIconPadding(dp(4));
            btnShizuku.setIconTint(null);
        }
        btnShizuku.setMaxLines(1);
        btnShizuku.setSingleLine(true);
        btnShizuku.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btnShizuku.setAllCaps(false);
        btnShizuku.setCornerRadius(dp(12));
        LinearLayout.LayoutParams sklp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        sklp.leftMargin = dp(8);
        btnShizuku.setLayoutParams(sklp);
        AnimationHelper.attachPressScale(btnShizuku);
        btnShizuku.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            if (com.ilmi.termon.core.ShizukuBridge.isReady()) {
                runBg(() -> {
                    com.ilmi.termon.core.ShizukuBridge.whitelistBatteryAndBackground(this);
                    com.ilmi.termon.core.ShizukuBridge.reviveAccessibility(this);
                    runOnUiThread(() -> android.widget.Toast.makeText(this, "Shizuku aktif: whitelist baterai & aksesibilitas disinkronkan", android.widget.Toast.LENGTH_SHORT).show());
                });
            } else if (com.ilmi.termon.core.ShizukuBridge.requestPermission()) {
                android.widget.Toast.makeText(this, "Setujui popup izin Shizuku di layar", android.widget.Toast.LENGTH_SHORT).show();
            } else {
                android.widget.Toast.makeText(this, "Buka & jalankan aplikasi Shizuku dulu (Wireless Debugging)", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        safeRow.addView(btnShizuku);

        heroBody.addView(safeRow);
        hero.addView(heroBody);
        content.addView(hero);

        TextView secLabel = new TextView(this);
        secLabel.setText("PILAR MODUL AKTIF");
        secLabel.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        secLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        secLabel.setTypeface(null, Typeface.BOLD);
        secLabel.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams sllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sllp.topMargin = dp(8);
        sllp.bottomMargin = dp(8);
        secLabel.setLayoutParams(sllp);
        content.addView(secLabel);

        MaterialCardView pillarsCard = createCard();
        LinearLayout pillarsList = new LinearLayout(this);
        pillarsList.setOrientation(LinearLayout.VERTICAL);
        pillarsList.setPadding(dp(16), dp(6), dp(16), dp(6));

        addPillarRow(pillarsList, R.drawable.ic_sec_perm, "Izin & Anti-OOM Otomatis", "Beri izin sistem & jaga Termon kebal kill (-900)", TermonModuleManager.KEY_PERM, true, true);
        addPillarRow(pillarsList, R.drawable.ic_tel_cpu, "Jembatan Performa & Daya", "Sinkron mode Game, CPU & Limit Cas ke kernel", TermonModuleManager.KEY_PERF, true, true);
        addPillarRow(pillarsList, R.drawable.ic_sec_dns, "Blokir Iklan Tanpa VPN", "Bind-mount hosts systemless tanpa ikon VPN", TermonModuleManager.KEY_HOSTS, false, true);
        addPillarRow(pillarsList, R.drawable.ic_sec_port, "Penguat Jaringan (TCP BBR)", "Aktifkan BBR, fq_codel & fastopen di kernel", TermonModuleManager.KEY_NET, true, true);
        addPillarRow(pillarsList, R.drawable.ic_sec_sideload, "Karantina & Hapus Spyware", "Putus proses & hapus aman aplikasi berisiko", TermonModuleManager.KEY_SPY, true, false);
        pillarsCard.addView(pillarsList);
        content.addView(pillarsCard);

        MaterialCardView logCard = createCard();
        LinearLayout logBody = new LinearLayout(this);
        logBody.setOrientation(LinearLayout.VERTICAL);
        logBody.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView logTtl = new TextView(this);
        logTtl.setText("LOG BOOT & PENGAMAN BOOT-LOOP");
        logTtl.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        logTtl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        logTtl.setTypeface(null, Typeface.BOLD);
        logTtl.setLetterSpacing(0.08f);
        logBody.addView(logTtl);

        tvBootLog = new TextView(this);
        tvBootLog.setText("Memeriksa status modul...");
        tvBootLog.setTextColor(ContextCompat.getColor(this, R.color.text));
        tvBootLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvBootLog.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lglp.topMargin = dp(6);
        tvBootLog.setLayoutParams(lglp);
        logBody.addView(tvBootLog);
        logCard.addView(logBody);
        content.addView(logCard);

        scroll.addView(content);
        root.addView(scroll);

        AnimationHelper.welcomePage(content);
        refreshStateAsync();
    }

    private MaterialCardView createCard() {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.card));
        card.setStrokeColor(ContextCompat.getColor(this, R.color.stroke));
        card.setStrokeWidth(dp(1));
        card.setRadius(dp(16));
        card.setCardElevation(0f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(12);
        card.setLayoutParams(clp);
        return card;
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
        tvD.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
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
            div.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(0.7f)));
            parent.addView(div);
        }
    }

    private void refreshStateAsync() {
        runBg(() -> {
            final boolean r = RootHandler.isRooted();
            final boolean inst = r && TermonModuleManager.isModuleInstalled();
            final String log = inst ? TermonModuleManager.readLastBootLog() : (r ? "Siap dipasang tanpa menyentuh partisi /system." : "Butuh akses Root (Magisk / KernelSU / APatch) untuk memasang modul.");
            runOnUiThread(() -> {
                rooted = r;
                installed = inst;
                GradientDrawable pillBg = new GradientDrawable();
                pillBg.setCornerRadius(dp(10));
                if (!r) {
                    tvStatusPill.setText("PERLU ROOT");
                    tvStatusPill.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                    pillBg.setColor(0x1A94A3B8);
                    btnPrimaryAction.setText("Akses Root Belum Aktif");
                    btnPrimaryAction.setEnabled(false);
                    btnPrimaryAction.setAlpha(0.55f);
                    btnUninstall.setVisibility(View.GONE);
                } else if (inst) {
                    tvStatusPill.setText("AKTIF v" + TermonModuleManager.MODULE_VERSION);
                    tvStatusPill.setTextColor(ContextCompat.getColor(this, R.color.blue));
                    pillBg.setColor(0x2410B981);
                    btnPrimaryAction.setText("Perbarui Modul");
                    btnPrimaryAction.setEnabled(true);
                    btnPrimaryAction.setAlpha(1f);
                    btnUninstall.setVisibility(View.VISIBLE);
                    btnUninstall.setEnabled(true);
                } else {
                    tvStatusPill.setText("BELUM TERPASANG");
                    tvStatusPill.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                    pillBg.setColor(0x1A94A3B8);
                    btnPrimaryAction.setText("Pasang Modul");
                    btnPrimaryAction.setEnabled(true);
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
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.fade_scale_in, R.anim.fade_scale_out);
    }
}
