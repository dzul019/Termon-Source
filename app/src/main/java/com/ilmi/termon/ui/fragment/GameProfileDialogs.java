package com.ilmi.termon.ui.fragment;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.ilmi.termon.R;
import com.ilmi.termon.core.GameDetector;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.service.TermonAccessibilityService;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.ui.BottomSheetHelper;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class GameProfileDialogs {

    private static boolean isContextAlive(Context ctx) {
        if (ctx == null) return false;
        Context cur = ctx;
        while (cur instanceof ContextWrapper) {
            if (cur instanceof Activity) {
                Activity act = (Activity) cur;
                return !act.isFinishing() && !act.isDestroyed();
            }
            cur = ((ContextWrapper) cur).getBaseContext();
        }
        return true;
    }

    public static boolean hasUsageStatsPerm(Context ctx) {
        try {
            AppOpsManager aom = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (aom == null) return false;
            int mode = aom.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openPermCheckDialog(Context ctx, int panelMaxHz, Handler handler, Runnable onUpdated) {
        if (ctx == null) return;
        boolean rooted = RootHandler.isRooted();
        boolean shz = ShizukuBridge.isReady();
        boolean ovl = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
        boolean usage = hasUsageStatsPerm(ctx);
        boolean a11y = TermonAccessibilityService.isReady();
        String msg = "• Akses Sistem: " + (rooted ? "Root Aktif (Penuh)" : (shz ? "Shizuku Aktif (Parsial)" : "Belum Aktif"))
            + "\n• Overlay Sidebar: " + (ovl ? "Diizinkan" : "Belum Diizinkan")
            + "\n• Usage Access (Deteksi Game): " + (usage ? "Diizinkan" : "Belum Diizinkan")
            + "\n• Aksesibilitas (Anti-Kill): " + (a11y ? "Aktif" : "Mati")
            + "\n• Maks Refresh Rate Layar: " + panelMaxHz + " Hz";
        boolean canFix = !ovl || !usage || shz || rooted;
        BottomSheetHelper.showConfirm(
            ctx,
            "Status Izin & Kemampuan HP",
            msg,
            canFix ? "Perbaiki Otomatis" : "Tutup",
            false,
            canFix ? () -> {
                if (rooted || shz) {
                    new Thread(() -> {
                        ShizukuBridge.whitelistBatteryAndBackground(ctx);
                        if (handler != null && onUpdated != null) handler.post(onUpdated);
                    }).start();
                }
                if (!ovl && Build.VERSION.SDK_INT >= 23) {
                    try {
                        ctx.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.getPackageName())));
                    } catch (Throwable ignored) {}
                } else if (!usage) {
                    try {
                        ctx.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                    } catch (Throwable ignored) {}
                }
            } : null
        );
    }

    private static List<ApplicationInfo> listInstalledGames(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<ApplicationInfo> games = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
            if (GameDetector.isGamePackage(ctx, ai.packageName)) games.add(ai);
        }
        Collections.sort(games, (a, b) -> String.valueOf(pm.getApplicationLabel(a)).compareToIgnoreCase(String.valueOf(pm.getApplicationLabel(b))));
        return games;
    }

    private static BottomSheetDialog createThemedSheet(Context ctx, String title, String subtitle, LinearLayout outListBox) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int colCard = ContextCompat.getColor(ctx, R.color.card);
        int colText = ContextCompat.getColor(ctx, R.color.text);
        int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
        int colStroke = ContextCompat.getColor(ctx, R.color.stroke);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Math.round(18 * d), Math.round(10 * d), Math.round(18 * d), Math.round(22 * d));
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(colCard);
        float r = 22 * d;
        sheetBg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        root.setBackground(sheetBg);

        View handle = new View(ctx);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Math.round(38 * d), Math.round(4 * d));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Math.round(14 * d);
        handle.setLayoutParams(hlp);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(colStroke);
        hbg.setCornerRadius(4 * d);
        handle.setBackground(hbg);
        root.addView(handle);

        TextView hdr = new TextView(ctx);
        hdr.setText(title);
        hdr.setTextColor(colText);
        hdr.setTextSize(16.5f);
        hdr.setTypeface(null, Typeface.BOLD);
        root.addView(hdr);

        TextView sub = new TextView(ctx);
        sub.setText(subtitle);
        sub.setTextColor(colSec);
        sub.setTextSize(12f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Math.round(3 * d);
        slp.bottomMargin = Math.round(14 * d);
        sub.setLayoutParams(slp);
        root.addView(sub);

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(outListBox);
        int maxH = Math.round(360 * d);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sv.setLayoutParams(svlp);
        root.addView(sv);

        BottomSheetDialog dlg = new BottomSheetDialog(ctx);
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dlg.setOnShowListener(di -> {
            View sheet = dlg.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
            if (sv.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = sv.getLayoutParams();
                lp.height = maxH;
                sv.setLayoutParams(lp);
            }
        });
        return dlg;
    }

    public static void openGameDeckDialog(Context ctx, int panelMaxHz, Runnable onUpdated) {
        if (!isContextAlive(ctx)) return;
        PackageManager pm = ctx.getPackageManager();
        List<ApplicationInfo> games = listInstalledGames(ctx);
        if (games.isEmpty()) {
            Toast.makeText(ctx, "Belum ada game terdeteksi di perangkat ini", Toast.LENGTH_SHORT).show();
            return;
        }
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        BottomSheetDialog dlg = createThemedSheet(
            ctx,
            "Game Deck · Profil Otomatis",
            "Profil langsung aktif otomatis saat game dibuka dari layar utama.",
            listBox
        );

        for (ApplicationInfo ai : games) {
            String pkg = ai.packageName;
            String label = String.valueOf(pm.getApplicationLabel(ai));
            int colCard2 = ContextCompat.getColor(ctx, R.color.card2);
            int colStroke = ContextCompat.getColor(ctx, R.color.stroke);
            int colText = ContextCompat.getColor(ctx, R.color.text);
            int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
            int colAccent = ContextCompat.getColor(ctx, R.color.accent);
            int colOnAccent = ContextCompat.getColor(ctx, R.color.on_accent);

            LinearLayout cardRow = new LinearLayout(ctx);
            cardRow.setOrientation(LinearLayout.VERTICAL);
            cardRow.setPadding(Math.round(12 * d), Math.round(11 * d), Math.round(12 * d), Math.round(11 * d));
            GradientDrawable rbg = new GradientDrawable();
            rbg.setColor(colCard2);
            rbg.setCornerRadius(14 * d);
            rbg.setStroke(Math.round(1 * d), colStroke);
            cardRow.setBackground(rbg);
            LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            crlp.bottomMargin = Math.round(8 * d);
            cardRow.setLayoutParams(crlp);

            LinearLayout top = new LinearLayout(ctx);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = new ImageView(ctx);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Math.round(30 * d), Math.round(30 * d));
            ilp.rightMargin = Math.round(10 * d);
            iv.setLayoutParams(ilp);
            try { iv.setImageDrawable(pm.getApplicationIcon(ai)); } catch (Throwable ignored) {}
            top.addView(iv);

            TextView nameTv = new TextView(ctx);
            nameTv.setText(label);
            nameTv.setTextColor(colText);
            nameTv.setTextSize(13.5f);
            nameTv.setTypeface(null, Typeface.BOLD);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(nameTv);
            cardRow.addView(top);

            LinearLayout pillsRow = new LinearLayout(ctx);
            pillsRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams prl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prl.topMargin = Math.round(9 * d);
            pillsRow.setLayoutParams(prl);

            List<Integer> hzVals = new ArrayList<>();
            hzVals.add(0);
            hzVals.add(60);
            if (panelMaxHz >= 85) hzVals.add(90);
            if (panelMaxHz >= 115) hzVals.add(120);
            final TextView[] pillViews = new TextView[hzVals.size()];
            final Runnable[] refreshPills = new Runnable[1];
            refreshPills[0] = () -> {
                int curHz = ShizukuBridge.getSavedGameTargetHz(ctx, pkg);
                for (int idx = 0; idx < hzVals.size(); idx++) {
                    boolean act = (curHz == hzVals.get(idx));
                    TextView pv = pillViews[idx];
                    pv.setTextColor(act ? colOnAccent : colSec);
                    GradientDrawable pb = new GradientDrawable();
                    pb.setColor(act ? colAccent : ContextCompat.getColor(ctx, R.color.card));
                    pb.setCornerRadius(8 * d);
                    if (!act) pb.setStroke(Math.round(1 * d), colStroke);
                    pv.setBackground(pb);
                }
            };
            for (int idx = 0; idx < hzVals.size(); idx++) {
                final int hzVal = hzVals.get(idx);
                TextView pv = new TextView(ctx);
                pv.setText(hzVal == 0 ? "Auto" : (hzVal + " Hz"));
                pv.setTextSize(11f);
                pv.setTypeface(null, Typeface.BOLD);
                pv.setGravity(Gravity.CENTER);
                pv.setPadding(Math.round(6 * d), Math.round(6 * d), Math.round(6 * d), Math.round(6 * d));
                LinearLayout.LayoutParams pvl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (idx < hzVals.size() - 1) pvl.rightMargin = Math.round(6 * d);
                pv.setLayoutParams(pvl);
                pv.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    if (hzVal > 0 && !com.ilmi.termon.core.RootHandler.isRooted() && !ShizukuBridge.isReady()) {
                        android.widget.Toast.makeText(ctx, "Aktifkan Shizuku atau Root untuk kunci Refresh Rate", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ShizukuBridge.setSavedGameTargetHz(ctx, pkg, hzVal);
                    if (hzVal > 0) {
                        ctx.getSharedPreferences("termon_hz_prefs", Context.MODE_PRIVATE).edit().putInt("refresh_hz", hzVal).apply();
                        new Thread(() -> com.ilmi.termon.core.AdaptiveRefresh.setRate(hzVal)).start();
                    }
                    com.ilmi.termon.config.ProfileState.syncAllSurfaces(ctx);
                    refreshPills[0].run();
                    if (onUpdated != null) onUpdated.run();
                });
                pillViews[idx] = pv;
                pillsRow.addView(pv);
            }
            refreshPills[0].run();
            cardRow.addView(pillsRow);
            listBox.addView(cardRow);
        }
        if (isContextAlive(ctx)) { try { dlg.show(); } catch (Throwable ignored) {} }
    }

    private static void openGameDeckHzChoice(Context ctx, String pkg, String label, int panelMaxHz, Runnable onUpdated) {
        List<String> opts = new ArrayList<>();
        List<Integer> vals = new ArrayList<>();
        opts.add("Ikuti Sistem (Auto)"); vals.add(0);
        opts.add("Kunci 60 Hz (Stabil · Adem)"); vals.add(60);
        if (panelMaxHz >= 85) { opts.add("Target 90 Hz"); vals.add(90); }
        if (panelMaxHz >= 115) { opts.add("Target 120 Hz"); vals.add(120); }
        int curHz = ShizukuBridge.getSavedGameTargetHz(ctx, pkg);
        int selIdx = Math.max(0, vals.indexOf(curHz));
        BottomSheetHelper.showOptions(
            ctx,
            "Target Hz · " + label,
            "Otomatis diterapkan saat game ini dibuka.",
            opts.toArray(new String[0]),
            selIdx,
            which -> {
                if (which < 0 || which >= vals.size()) return;
                ShizukuBridge.setSavedGameTargetHz(ctx, pkg, vals.get(which));
                if (onUpdated != null) onUpdated.run();
            }
        );
    }

    public static void openGameResolutionDialog(Context ctx, Handler handler, Runnable onUpdated) {
        if (!isContextAlive(ctx)) return;
        PackageManager pm = ctx.getPackageManager();
        List<ApplicationInfo> games = listInstalledGames(ctx);
        if (games.isEmpty()) {
            Toast.makeText(ctx, "Belum ada game terdeteksi di perangkat ini", Toast.LENGTH_SHORT).show();
            return;
        }
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        BottomSheetDialog dlg = createThemedSheet(
            ctx,
            "Resolusi Game",
            "Pilih game lalu tentukan skala render. Buka ulang game agar perubahan langsung terlihat.",
            listBox
        );

        for (ApplicationInfo ai : games) {
            String pkg = ai.packageName;
            String label = String.valueOf(pm.getApplicationLabel(ai));
            float curScale = ShizukuBridge.getSavedGameResolution(ctx, pkg);
            String curTxt = curScale < 0.99f ? String.format(Locale.US, "%.2fx", curScale) : "Bawaan";

            LinearLayout row = buildGameRow(ctx, pm, ai, label, curTxt, curScale < 0.99f, d);
            row.setOnClickListener(rv -> {
                HapticFeedback.tap(rv);
                dlg.dismiss();
                openScaleChoiceForGame(ctx, pkg, label, handler, onUpdated);
            });
            listBox.addView(row);
        }
        if (isContextAlive(ctx)) { try { dlg.show(); } catch (Throwable ignored) {} }
    }

    private static void openScaleChoiceForGame(Context ctx, String pkg, String label, Handler handler, Runnable onUpdated) {
        String[] labels = {"Bawaan (100%)", "0.75x (Tajam · Ringan)", "0.65x (Seimbang · Anti Lag)", "0.50x (Maksimal Ringan)"};
        float[] vals = {1.0f, 0.75f, 0.65f, 0.50f};
        float cur = ShizukuBridge.getSavedGameResolution(ctx, pkg);
        int selIdx = 0;
        for (int i = 1; i < vals.length; i++) {
            if (Math.abs(cur - vals[i]) < 0.04f) selIdx = i;
        }
        BottomSheetHelper.showOptions(
            ctx,
            "Resolusi · " + label,
            "Skala lebih rendah meringankan beban GPU di area berat.",
            labels,
            selIdx,
            which -> {
                if (which < 0 || which >= vals.length) return;
                float chosen = vals[which];
                new Thread(() -> {
                    String err = ShizukuBridge.setPerGameResolutionWithVerify(ctx, pkg, chosen);
                    if (handler != null) {
                        handler.post(() -> {
                            if (onUpdated != null) onUpdated.run();
                            if (err != null && !err.isEmpty()) {
                                Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (chosen < 0.99f) {
                                BottomSheetHelper.showConfirm(
                                    ctx,
                                    "Resolusi " + String.format(Locale.US, "%.2fx", chosen) + " Diterapkan",
                                    "Buka ulang " + label + " sekarang supaya resolusi baru langsung aktif?",
                                    "Buka Ulang Game",
                                    false,
                                    () -> new Thread(() -> ShizukuBridge.relaunchGamePackage(ctx, pkg)).start()
                                );
                            }
                        });
                    }
                }).start();
            }
        );
    }

    private static LinearLayout buildGameRow(Context ctx, PackageManager pm, ApplicationInfo ai, String label, String pillTxt, boolean active, float d) {
        int colCard2 = ContextCompat.getColor(ctx, R.color.card2);
        int colStroke = ContextCompat.getColor(ctx, R.color.stroke);
        int colText = ContextCompat.getColor(ctx, R.color.text);
        int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
        int colAccent = ContextCompat.getColor(ctx, R.color.accent);
        int colOnAccent = ContextCompat.getColor(ctx, R.color.on_accent);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(12 * d), Math.round(11 * d), Math.round(12 * d), Math.round(11 * d));
        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(colCard2);
        rowBg.setCornerRadius(14 * d);
        rowBg.setStroke(Math.round(1 * d), active ? colAccent : colStroke);
        row.setBackground(rowBg);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = Math.round(8 * d);
        row.setLayoutParams(rlp);

        ImageView iv = new ImageView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Math.round(34 * d), Math.round(34 * d));
        ilp.rightMargin = Math.round(11 * d);
        iv.setLayoutParams(ilp);
        try { iv.setImageDrawable(pm.getApplicationIcon(ai)); } catch (Throwable ignored) {}
        row.addView(iv);

        TextView nameTv = new TextView(ctx);
        nameTv.setText(label);
        nameTv.setTextColor(colText);
        nameTv.setTextSize(13.5f);
        nameTv.setTypeface(null, Typeface.BOLD);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(nameTv);

        TextView pill = new TextView(ctx);
        pill.setText(pillTxt);
        pill.setTextColor(active ? colOnAccent : colSec);
        pill.setTextSize(11f);
        pill.setTypeface(null, Typeface.BOLD);
        pill.setPadding(Math.round(10 * d), Math.round(4 * d), Math.round(10 * d), Math.round(4 * d));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(active ? colAccent : ContextCompat.getColor(ctx, R.color.card));
        pbg.setCornerRadius(8 * d);
        if (!active) pbg.setStroke(Math.round(1 * d), colStroke);
        pill.setBackground(pbg);
        row.addView(pill);

        AnimationHelper.attachPressScale(row);
        return row;
    }
}
