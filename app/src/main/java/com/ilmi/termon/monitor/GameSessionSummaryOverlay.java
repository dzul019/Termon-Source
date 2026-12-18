package com.ilmi.termon.monitor;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.ilmi.termon.utils.Lang;
import java.util.Locale;

public class GameSessionSummaryOverlay {
    private static final PathInterpolator SPRING = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private static final PathInterpolator EXIT_EASE = new PathInterpolator(0.4f, 0.0f, 1.0f, 1.0f);
    private static final int ACCENT = 0xFF10B981;
    private final Context ctx;
    private final WindowManager wm;
    private final Handler mainHandler;
    private View cardView;
    private Runnable autoDismissTask;
    private boolean dismissing = false;

    public GameSessionSummaryOverlay(Context ctx, WindowManager wm, Handler mainHandler) {
        this.ctx = ctx;
        this.wm = wm;
        this.mainHandler = mainHandler;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    private int getTopSafeInset() {
        int top = 0;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
                WindowInsets wi = wm.getCurrentWindowMetrics().getWindowInsets();
                top = Math.max(0, wi.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout() | WindowInsets.Type.statusBars()).top);
            }
        } catch (Throwable ignored) {}
        if (top <= 0) {
            try {
                int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
                if (resId > 0) top = ctx.getResources().getDimensionPixelSize(resId);
            } catch (Throwable ignored) {}
        }
        return top;
    }

    private GradientDrawable box(int fill, int stroke, float rDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(rDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    private void dismissAnimated() {
        if (autoDismissTask != null && mainHandler != null) {
            mainHandler.removeCallbacks(autoDismissTask);
            autoDismissTask = null;
        }
        final View cv = cardView;
        if (cv == null || dismissing) return;
        dismissing = true;
        cv.animate().cancel();
        cv.animate()
            .alpha(0f)
            .translationY(-dp(16))
            .setDuration(180L)
            .setInterpolator(EXIT_EASE)
            .withEndAction(this::dismiss)
            .start();
    }

    public void dismiss() {
        if (autoDismissTask != null && mainHandler != null) {
            mainHandler.removeCallbacks(autoDismissTask);
            autoDismissTask = null;
        }
        dismissing = false;
        try {
            if (cardView != null) {
                cardView.animate().cancel();
                if (cardView.isAttachedToWindow()) wm.removeView(cardView);
                cardView = null;
            }
        } catch (Throwable ignored) {
            cardView = null;
        }
    }

    public void show(String pkg, long durationMs, int avgFps, int minLow1, int peakCpuC, int peakBatC, int batDeltaPct, int overlayType) {
        if (ctx == null || wm == null || pkg == null || pkg.isEmpty()) return;
        dismiss();
        try {
            PackageManager pm = ctx.getPackageManager();
            String appName = pkg;
            Drawable icon = null;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null) appName = cs.toString();
                icon = pm.getApplicationIcon(ai);
            } catch (Throwable ignored) {}

            long totalSec = Math.max(1L, durationMs / 1000L);
            long mins = totalSec / 60L;
            long secs = totalSec % 60L;
            String secUnit = Lang.t(ctx, "s", "d");
            String durTxt = mins > 0 ? String.format(Locale.US, "%dm %02d%s", mins, secs, secUnit) : (secs + secUnit);

            final LinearLayout card = new LinearLayout(ctx) {
                private final Path clipP = new Path();
                private final Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Paint cornerP = new Paint(Paint.ANTI_ALIAS_FLAG);
                {
                    setWillNotDraw(false);
                    borderP.setStyle(Paint.Style.STROKE);
                    borderP.setStrokeWidth(dp(1.1f));
                    borderP.setColor(0x28FFFFFF);
                    cornerP.setStyle(Paint.Style.STROKE);
                    cornerP.setStrokeWidth(dp(2.2f));
                    cornerP.setColor(ACCENT);
                }
                @Override
                protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                    super.onSizeChanged(w, h, oldw, oldh);
                    float cut = dp(11);
                    clipP.reset();
                    clipP.moveTo(cut, 0);
                    clipP.lineTo(w - cut, 0);
                    clipP.lineTo(w, cut);
                    clipP.lineTo(w, h - cut);
                    clipP.lineTo(w - cut, h);
                    clipP.lineTo(cut, h);
                    clipP.lineTo(0, h - cut);
                    clipP.lineTo(0, cut);
                    clipP.close();
                }
                @Override
                protected void dispatchDraw(Canvas canvas) {
                    int w = getWidth();
                    int h = getHeight();
                    if (w <= 0 || h <= 0) return;
                    float cut = dp(11);
                    int sc = canvas.save();
                    canvas.clipPath(clipP);
                    canvas.drawColor(0xF609090B);
                    super.dispatchDraw(canvas);
                    canvas.restoreToCount(sc);
                    canvas.drawPath(clipP, borderP);
                    canvas.drawLine(0, cut, cut, 0, cornerP);
                    canvas.drawLine(w - cut, h, w, h - cut, cornerP);
                }
            };
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout header = new LinearLayout(ctx);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            if (icon != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageDrawable(icon);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), dp(28));
                ilp.rightMargin = dp(10);
                iv.setLayoutParams(ilp);
                header.addView(iv);
            }
            LinearLayout titleCol = new LinearLayout(ctx);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tag = new TextView(ctx);
            tag.setText(Lang.t(ctx, "SESSION SUMMARY · ", "RINGKASAN SESI · ") + durTxt);
            tag.setTextColor(ACCENT);
            tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            tag.setTypeface(null, Typeface.BOLD);
            tag.setLetterSpacing(0.08f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                tag.setFontFeatureSettings("tnum");
            }
            titleCol.addView(tag);
            TextView name = new TextView(ctx);
            name.setText(appName);
            name.setTextColor(0xFFFAFAFA);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            name.setTypeface(null, Typeface.BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(name);
            header.addView(titleCol);

            TextView closeBtn = new TextView(ctx);
            closeBtn.setText("×");
            closeBtn.setTextColor(0xFFA1A1AA);
            closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            closeBtn.setGravity(Gravity.CENTER);
            closeBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
            closeBtn.setOnClickListener(v -> dismissAnimated());
            header.addView(closeBtn);
            card.addView(header);

            LinearLayout grid = new LinearLayout(ctx);
            grid.setOrientation(LinearLayout.HORIZONTAL);
            grid.setPadding(dp(10), dp(8), dp(10), dp(8));
            grid.setBackground(box(0xFF111114, 0x1EFFFFFF, 7f));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            glp.topMargin = dp(8);
            grid.setLayoutParams(glp);

            addMetric(grid, "AVG FPS", avgFps > 0 ? String.valueOf(avgFps) : "--", ACCENT);
            addMetric(grid, "1% LOW", minLow1 > 0 ? String.valueOf(minLow1) : "--", 0xFFF59E0B);
            addMetric(grid, Lang.t(ctx, "PEAK", "PUNCAK"), (peakCpuC > 0 ? peakCpuC + "°" : "--") + "/" + (peakBatC > 0 ? peakBatC + "°" : "--"), 0xFFFAFAFA);
            String bStr = batDeltaPct > 0 ? ("-" + batDeltaPct + "%") : (batDeltaPct < 0 ? ("+" + (-batDeltaPct) + "%") : "0%");
            addMetric(grid, Lang.t(ctx, "BATTERY", "BATERAI"), bStr, 0xFF38BDF8);
            card.addView(grid);

            card.setOnClickListener(v -> dismissAnimated());

            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            int cardW = Math.min(dp(304), Math.max(dp(200), dm.widthPixels - dp(24)));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                cardW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            );
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = getTopSafeInset() + dp(14);

            card.setAlpha(0f);
            card.setTranslationY(-dp(20));
            wm.addView(card, lp);
            cardView = card;
            card.animate().alpha(1f).translationY(0f).setDuration(220L).setInterpolator(SPRING).start();
            autoDismissTask = () -> {
                if (cardView == card) {
                    dismissAnimated();
                }
            };
            mainHandler.postDelayed(autoDismissTask, 6000L);
        } catch (Throwable ignored) {}
    }

    private void addMetric(LinearLayout parent, String lbl, String val, int valColor) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView k = new TextView(ctx);
        k.setText(lbl);
        k.setTextColor(0xFF94A3B8);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        k.setTypeface(null, Typeface.BOLD);
        col.addView(k);
        TextView v = new TextView(ctx);
        v.setText(val);
        v.setTextColor(valColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        v.setTypeface(null, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            v.setFontFeatureSettings("tnum");
        }
        col.addView(v);
        parent.addView(col);
    }
}
