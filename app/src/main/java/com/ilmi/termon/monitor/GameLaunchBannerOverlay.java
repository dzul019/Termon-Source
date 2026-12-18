package com.ilmi.termon.monitor;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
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
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.utils.Lang;
import java.util.Locale;

public class GameLaunchBannerOverlay {
    private static final PathInterpolator SPRING = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private static final PathInterpolator EXIT_EASE = new PathInterpolator(0.4f, 0.0f, 1.0f, 1.0f);
    private final Context ctx;
    private final WindowManager wm;
    private final Handler mainHandler;
    private View bannerView;
    private ValueAnimator shimmerAnim;
    private Runnable autoDismissTask;

    public GameLaunchBannerOverlay(Context ctx, WindowManager wm, Handler mainHandler) {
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

    private GradientDrawable pillBg(int fill, int stroke, float rDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(rDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    public void dismiss() {
        if (autoDismissTask != null && mainHandler != null) {
            mainHandler.removeCallbacks(autoDismissTask);
            autoDismissTask = null;
        }
        if (shimmerAnim != null) {
            try { shimmerAnim.cancel(); } catch (Throwable ignored) {}
            shimmerAnim = null;
        }
        try {
            if (bannerView != null) {
                bannerView.animate().cancel();
                if (bannerView.isAttachedToWindow()) {
                    wm.removeView(bannerView);
                }
                bannerView = null;
            }
        } catch (Throwable ignored) {
            bannerView = null;
        }
    }

    public void show(String pkg, int modeSlot, boolean isRooted, int cpuPctNow, int ramPctNow, int overlayType) {
        if (pkg == null || pkg.isEmpty() || wm == null) return;
        dismiss();
        try {
            PackageManager pm = ctx.getPackageManager();
            String appName = pkg;
            Drawable appIcon = null;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null) appName = cs.toString();
                appIcon = pm.getApplicationIcon(ai);
            } catch (Throwable ignored) {}

            final int accent = ProfileState.getModeOverlayAccentColor(modeSlot);
            final String modeName = modeSlot == ProfileState.SLOT_TURBO ? "TURBO"
                : (modeSlot == ProfileState.SLOT_COOL ? Lang.t(ctx, "ECO", "HEMAT")
                : (modeSlot == ProfileState.SLOT_BALANCED ? Lang.t(ctx, "BALANCED", "SEIMBANG") : "SMART"));
            float savedRes = ShizukuBridge.getSavedGameResolution(ctx, pkg);
            int savedHz = ShizukuBridge.getSavedGameTargetHz(ctx, pkg);
            String badgeTxt = savedRes < 0.99f
                ? String.format(Locale.US, "%.2fx", savedRes)
                : (savedHz > 0 ? (savedHz + "Hz") : (ramPctNow > 0 ? ("RAM " + ramPctNow + "%") : modeName));

            final LinearLayout capsule = new LinearLayout(ctx) {
                private final Path clipP = new Path();
                private final Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Paint edgeP = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Paint sweepP = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Matrix sweepMat = new Matrix();
                private final LinearGradient sweepGrad;
                private float sweepFrac = -0.35f;
                {
                    setWillNotDraw(false);
                    borderP.setStyle(Paint.Style.STROKE);
                    borderP.setStrokeWidth(dp(1.1f));
                    borderP.setColor(0x28FFFFFF);
                    edgeP.setStyle(Paint.Style.STROKE);
                    edgeP.setStrokeWidth(dp(2.2f));
                    edgeP.setColor(accent);
                    sweepGrad = new LinearGradient(
                        -dp(42), 0f, dp(42), dp(48),
                        new int[]{0x00000000, (accent & 0x00FFFFFF) | 0x38000000, 0x00000000},
                        null, Shader.TileMode.CLAMP);
                    sweepP.setShader(sweepGrad);
                    shimmerAnim = ValueAnimator.ofFloat(-0.35f, 1.35f);
                    shimmerAnim.setDuration(900L);
                    shimmerAnim.addUpdateListener(a -> {
                        sweepFrac = (float) a.getAnimatedValue();
                        invalidate();
                    });
                }
                @Override
                protected void onAttachedToWindow() {
                    super.onAttachedToWindow();
                    if (shimmerAnim != null && !shimmerAnim.isStarted()) {
                        shimmerAnim.start();
                    }
                }
                @Override
                protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                    super.onSizeChanged(w, h, oldw, oldh);
                    float cut = dp(10);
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
                    float cut = dp(10);
                    int sc = canvas.save();
                    canvas.clipPath(clipP);
                    canvas.drawColor(0xF509090B);
                    sweepMat.setTranslate(w * sweepFrac, 0f);
                    sweepGrad.setLocalMatrix(sweepMat);
                    canvas.drawRect(0, 0, w, h, sweepP);
                    super.dispatchDraw(canvas);
                    canvas.restoreToCount(sc);
                    canvas.drawPath(clipP, borderP);
                    canvas.drawLine(0, cut, cut, 0, edgeP);
                    canvas.drawLine(w - cut, h, w, h - cut, edgeP);
                }
                @Override
                protected void onDetachedFromWindow() {
                    if (shimmerAnim != null) {
                        try { shimmerAnim.cancel(); } catch (Throwable ignored) {}
                        shimmerAnim = null;
                    }
                    try { animate().cancel(); } catch (Throwable ignored) {}
                    super.onDetachedFromWindow();
                }
            };
            capsule.setOrientation(LinearLayout.HORIZONTAL);
            capsule.setGravity(Gravity.CENTER_VERTICAL);
            capsule.setPadding(dp(12), dp(8), dp(12), dp(8));

            if (appIcon != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageDrawable(appIcon);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(26), dp(26));
                ilp.rightMargin = dp(9);
                iv.setLayoutParams(ilp);
                capsule.addView(iv);
            }

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tag = new TextView(ctx);
            tag.setText("GAME SPACE · " + modeName);
            tag.setTextColor(accent);
            tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            tag.setTypeface(null, Typeface.BOLD);
            tag.setLetterSpacing(0.08f);
            col.addView(tag);

            TextView title = new TextView(ctx);
            title.setText(appName + " · " + Lang.t(ctx, "Ready", "Siap"));
            title.setTextColor(0xFFFAFAFA);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            title.setTypeface(null, Typeface.BOLD);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(title);
            capsule.addView(col);

            TextView pill = new TextView(ctx);
            pill.setText(badgeTxt);
            pill.setTextColor(accent);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            pill.setTypeface(null, Typeface.BOLD);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                pill.setFontFeatureSettings("tnum");
            }
            pill.setPadding(dp(8), dp(3.5f), dp(8), dp(3.5f));
            pill.setBackground(pillBg(0xFF141417, (accent & 0x00FFFFFF) | 0x66000000, 6f));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.leftMargin = dp(8);
            pill.setLayoutParams(plp);
            capsule.addView(pill);

            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            int cardW = Math.min(dp(264), Math.max(dp(180), dm.widthPixels - dp(24)));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                cardW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            );
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = getTopSafeInset() + dp(12);
            capsule.setAlpha(0f);
            capsule.setScaleX(0.76f);
            capsule.setScaleY(0.86f);
            capsule.setTranslationY(-dp(22));
            bannerView = capsule;
            wm.addView(capsule, lp);
            GameSpaceAudio.playGameLaunchSound(ctx);
            capsule.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(240L).setInterpolator(SPRING).start();
            autoDismissTask = () -> {
                if (bannerView == capsule) {
                    capsule.animate()
                        .alpha(0f)
                        .scaleX(0.84f)
                        .translationY(-dp(18))
                        .setDuration(180L)
                        .setInterpolator(EXIT_EASE)
                        .withEndAction(this::dismiss)
                        .start();
                }
            };
            mainHandler.postDelayed(autoDismissTask, 2200L);
        } catch (Throwable ignored) {
            if (shimmerAnim != null) {
                try { shimmerAnim.cancel(); } catch (Throwable t) {}
                shimmerAnim = null;
            }
            bannerView = null;
        }
    }
}
