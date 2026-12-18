package com.ilmi.termon.monitor;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.ilmi.termon.BuildConfig;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.utils.Lang;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public class VirtualPopupWindow {
    private static final Object POPUP_LOCK = new Object();
    private static final Handler STATIC_MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final PathInterpolator ENTER_SPRING = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private static final PathInterpolator EXIT_EASE = new PathInterpolator(0.4f, 0.0f, 1.0f, 1.0f);
    private static volatile VirtualPopupWindow activePopup;

    private final Context ctx;
    private final WindowManager wm;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();
    private final String pkg;
    private final String label;
    private final float windowAspect = 0.60f;
    private final int vdW;
    private final int vdH;
    private final int vdDpi;
    private int winW;
    private int winH;

    private volatile LinearLayout rootCard;
    private volatile TextureView textureView;
    private float mapScale = 1f;
    private float mapOffX = 0f;
    private float mapOffY = 0f;
    private WindowManager.LayoutParams wmParams;
    private volatile boolean windowAdded = false;
    private volatile VirtualDisplay localVirtualDisplay;
    private volatile Surface renderSurface;
    private volatile IPopupUserService remoteService;
    private Shizuku.UserServiceArgs userServiceArgs;
    private volatile boolean boundRemote = false;
    private volatile int displayId = -1;
    private volatile boolean closed = false;
    private long touchDownUptime = 0L;
    private static final java.util.concurrent.atomic.AtomicLong OPEN_GEN = new java.util.concurrent.atomic.AtomicLong(0L);

    public static boolean open(Context ctx, WindowManager wm, String pkg, String label, Rect bounds, int overlayType) {
        if (ctx == null || wm == null || pkg == null || pkg.isEmpty()) return false;
        dismiss();
        final long gen = OPEN_GEN.incrementAndGet();
        boolean canPriv = RootHandler.isRooted() || ShizukuBridge.isReady();
        final Context appCtx = ctx.getApplicationContext();
        if (!canPriv) {
            STATIC_MAIN_HANDLER.post(() -> Toast.makeText(appCtx, Lang.t(appCtx, "Enable Shizuku or Root to open pop-up apps", "Aktifkan Shizuku atau Root untuk membuka aplikasi pop-up"), Toast.LENGTH_SHORT).show());
            return AntiFpsDropEngine.launchFullscreenApp(ctx, pkg);
        }
        new Thread(() -> AntiFpsDropEngine.onActiveAppOpened(appCtx, pkg)).start();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            final Rect targetBounds = bounds != null ? bounds : AntiFpsDropEngine.computeFreeformBounds(appCtx);
            new Thread(() -> {
                boolean ok = AntiFpsDropEngine.launchFreeformApp(appCtx, pkg, targetBounds);
                if (!ok) {
                    STATIC_MAIN_HANDLER.post(() -> {
                        if (OPEN_GEN.get() != gen) return;
                        VirtualPopupWindow popup = new VirtualPopupWindow(appCtx, wm, pkg, label);
                        VirtualPopupWindow prev;
                        synchronized (POPUP_LOCK) {
                            prev = activePopup;
                            activePopup = popup;
                        }
                        if (prev != null && prev != popup) prev.closeInternal();
                        popup.show(overlayType);
                    });
                }
            }).start();
            return true;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            VirtualPopupWindow popup = new VirtualPopupWindow(ctx, wm, pkg, label);
            VirtualPopupWindow prev;
            synchronized (POPUP_LOCK) {
                prev = activePopup;
                activePopup = popup;
            }
            if (prev != null && prev != popup) prev.closeInternal();
            return popup.show(overlayType);
        }
        STATIC_MAIN_HANDLER.post(() -> {
            if (OPEN_GEN.get() != gen) return;
            VirtualPopupWindow popup = new VirtualPopupWindow(appCtx, wm, pkg, label);
            VirtualPopupWindow prev;
            synchronized (POPUP_LOCK) {
                prev = activePopup;
                activePopup = popup;
            }
            if (prev != null && prev != popup) prev.closeInternal();
            popup.show(overlayType);
        });
        return true;
    }

    public static void dismiss() {
        OPEN_GEN.incrementAndGet();
        VirtualPopupWindow cur;
        synchronized (POPUP_LOCK) {
            cur = activePopup;
            activePopup = null;
        }
        if (cur != null) cur.closeInternal();
    }

    private VirtualPopupWindow(Context ctx, WindowManager wm, String pkg, String label) {
        this.ctx = ctx.getApplicationContext();
        this.wm = wm;
        this.pkg = pkg;
        this.label = (label != null && !label.isEmpty()) ? label : pkg;
        DisplayMetrics dm = this.ctx.getResources().getDisplayMetrics();
        Point real = new Point();
        try {
            wm.getDefaultDisplay().getRealSize(real);
        } catch (Throwable ignored) {
            real.x = dm.widthPixels;
            real.y = dm.heightPixels;
        }
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        int shortSide = Math.min(real.x > 0 ? real.x : sw, real.y > 0 ? real.y : sh);

        computeDefaultWindowSize();

        int baseW = Math.max(540, Math.min(720, shortSide)) & ~1;
        int baseH = Math.max(900, Math.round(baseW / this.windowAspect)) & ~1;
        this.vdW = baseW;
        this.vdH = baseH;
        this.vdDpi = Math.max(240, Math.round(dm.densityDpi * ((float) baseW / (float) Math.max(1, shortSide))));
    }

    private int chromeHeightPx() {
        return dp(40) + dp(1) + dp(22) + dp(2);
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

    private void computeDefaultWindowSize() {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        boolean land = sw > sh;
        int chromeH = chromeHeightPx();
        int targetContentW;
        int targetContentH;
        if (land) {
            targetContentH = Math.round(sh * 0.82f) - chromeH;
            targetContentW = Math.round(targetContentH * windowAspect);
            int maxW = Math.round(sw * 0.48f);
            if (targetContentW > maxW) {
                targetContentW = maxW;
                targetContentH = Math.round(targetContentW / windowAspect);
            }
        } else {
            targetContentW = Math.round(sw * 0.80f);
            targetContentH = Math.round(targetContentW / windowAspect);
            int maxH = Math.round(sh * 0.66f) - chromeH;
            if (targetContentH > maxH) {
                targetContentH = maxH;
                targetContentW = Math.round(targetContentH * windowAspect);
            }
        }
        int minW = dp(200);
        if (targetContentW < minW) {
            targetContentW = minW;
            targetContentH = Math.round(targetContentW / windowAspect);
        }
        this.winW = Math.max(dp(120), Math.min(sw - dp(16), targetContentW));
        this.winH = Math.max(dp(120), Math.min(sh - dp(48), targetContentH + chromeH));
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    private GradientDrawable box(int fill, int stroke, float rDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(rDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    @SuppressLint("ClickableViewAccessibility")
    private static final int ICON_BACK = 0;
    private static final int ICON_EXPAND = 1;
    private static final int ICON_CLOSE = 2;

    private static final class HeaderIconButton extends View {
        private final int iconType;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float strokePx;

        HeaderIconButton(Context ctx, int iconType, int bgColor, int iconColor, float strokePx) {
            super(ctx);
            this.iconType = iconType;
            this.strokePx = strokePx;
            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(bgColor);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setColor(iconColor);
            iconPaint.setStrokeWidth(strokePx);
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            canvas.drawCircle(cx, cy, r, bgPaint);
            float u = r * 0.36f;
            if (iconType == ICON_BACK) {
                float ox = u * 0.16f;
                canvas.drawLine(cx + u * 0.55f - ox, cy - u, cx - u * 0.45f - ox, cy, iconPaint);
                canvas.drawLine(cx - u * 0.45f - ox, cy, cx + u * 0.55f - ox, cy + u, iconPaint);
            } else if (iconType == ICON_EXPAND) {
                float l = cx - u * 0.85f;
                float t = cy - u * 0.85f;
                float ri = cx + u * 0.85f;
                float b = cy + u * 0.85f;
                float head = u * 0.92f;
                canvas.drawLine(l, b, ri, t, iconPaint);
                canvas.drawLine(ri - head, t, ri, t, iconPaint);
                canvas.drawLine(ri, t, ri, t + head, iconPaint);
            } else {
                float d = u * 0.82f;
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, iconPaint);
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, iconPaint);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            try { animate().cancel(); } catch (Throwable ignored) {}
            super.onDetachedFromWindow();
        }
    }

    private View makeHeaderBtn(int iconType, int bgColor, int iconColor) {
        HeaderIconButton b = new HeaderIconButton(ctx, iconType, bgColor, iconColor, dp(1.65f));
        b.setClickable(true);
        b.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.88f).scaleY(0.88f).alpha(0.72f).setDuration(80L).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140L).setInterpolator(ENTER_SPRING).start();
            }
            return false;
        });
        return b;
    }

    private static final class CornerGripView extends View {
        private static final int COL_IDLE = 0xB8E6ECF4;
        private static final int COL_ACTIVE = 0xFFFFFFFF;
        private static final ArgbEvaluator ARGB_EVAL = new ArgbEvaluator();
        private final boolean rightSide;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();
        private final float baseStrokePx;
        private boolean active = false;
        private float activeFrac = 0f;
        private ValueAnimator activeAnim;

        CornerGripView(Context ctx, boolean rightSide, float strokePx) {
            super(ctx);
            this.rightSide = rightSide;
            this.baseStrokePx = strokePx;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(strokePx);
            paint.setColor(COL_IDLE);
        }

        void setActive(boolean active) {
            if (this.active == active) return;
            this.active = active;
            if (activeAnim != null) {
                activeAnim.cancel();
            }
            activeAnim = ValueAnimator.ofFloat(activeFrac, active ? 1f : 0f);
            activeAnim.setDuration(140L);
            activeAnim.setInterpolator(ENTER_SPRING);
            activeAnim.addUpdateListener(a -> {
                activeFrac = (float) a.getAnimatedValue();
                paint.setColor((int) ARGB_EVAL.evaluate(activeFrac, COL_IDLE, COL_ACTIVE));
                paint.setStrokeWidth(baseStrokePx * (1f + 0.35f * activeFrac));
                invalidate();
            });
            activeAnim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float pad = paint.getStrokeWidth() * 1.4f;
            float r = Math.min(w, h) * 0.56f;
            if (rightSide) {
                arcRect.set(w - pad - r * 2f, h - pad - r * 2f, w - pad, h - pad);
                canvas.drawArc(arcRect, 8f, 74f, false, paint);
            } else {
                arcRect.set(pad, h - pad - r * 2f, pad + r * 2f, h - pad);
                canvas.drawArc(arcRect, 98f, 74f, false, paint);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (activeAnim != null) {
                activeAnim.cancel();
                activeAnim = null;
            }
            super.onDetachedFromWindow();
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private View.OnTouchListener makeResizeTouchListener(final CornerGripView grip, final boolean rightSide) {
        return new View.OnTouchListener() {
            private float startRawX, startRawY;
            private int startW, startH, startX, startY, sw, sh, chromeH, minContentW, maxContentW, minTopY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (closed || wmParams == null || rootCard == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        HapticFeedback.tap(v);
                        grip.setActive(true);
                        DisplayMetrics liveDm = ctx.getResources().getDisplayMetrics();
                        sw = liveDm.widthPixels;
                        sh = liveDm.heightPixels;
                        chromeH = chromeHeightPx();
                        minTopY = Math.max(dp(12), getTopSafeInset() + dp(4));
                        minContentW = dp(170);
                        maxContentW = Math.max(minContentW, Math.min(sw - dp(16), Math.round((sh - minTopY - dp(16) - chromeH) * windowAspect)));
                        startRawX = e.getRawX();
                        startRawY = e.getRawY();
                        startW = winW;
                        startH = winH;
                        startX = wmParams.x;
                        startY = wmParams.y;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - startRawX;
                        float dy = e.getRawY() - startRawY;
                        float effDx = rightSide ? dx : -dx;
                        float deltaW = Math.abs(effDx) >= Math.abs(dy * windowAspect) ? effDx : (dy * windowAspect);
                        int newW = Math.max(minContentW, Math.min(maxContentW, startW + Math.round(deltaW)));
                        int newH = Math.round(newW / windowAspect) + chromeH;
                        if (newH > sh - minTopY - dp(8)) {
                            newH = sh - minTopY - dp(8);
                            newW = Math.max(minContentW, Math.round((newH - chromeH) * windowAspect));
                        }
                        if (newW == winW && newH == winH) return true;
                        int newX = rightSide ? startX : (startX + (startW - newW));
                        newX = Math.max(dp(4), Math.min(sw - newW - dp(4), newX));
                        int newY = Math.max(minTopY, Math.min(sh - dp(56), startY));
                        if (newY + newH > sh - dp(8)) {
                            newY = Math.max(minTopY, sh - newH - dp(8));
                        }
                        winW = newW;
                        winH = newH;
                        wmParams.width = winW;
                        wmParams.height = winH;
                        wmParams.x = newX;
                        wmParams.y = newY;
                        try { if (rootCard != null && rootCard.isAttachedToWindow()) wm.updateViewLayout(rootCard, wmParams); } catch (Throwable ignored) {}
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        grip.setActive(false);
                        mainHandler.post(() -> {
                            if (!closed && textureView != null) {
                                applyTextureTransform(textureView.getWidth(), textureView.getHeight());
                            }
                        });
                        return true;
                }
                return false;
            }
        };
    }

    @SuppressLint("ClickableViewAccessibility")
    private boolean show(int overlayType) {
        rootCard = new LinearLayout(ctx);
        rootCard.setOrientation(LinearLayout.VERTICAL);
        rootCard.setBackground(box(0xFA0A0B0E, 0xFF2B303B, 14f));
        rootCard.setPadding(dp(1), dp(1), dp(1), dp(1));
        rootCard.setClipToOutline(true);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), 0, dp(8), 0);
        header.setBackgroundColor(0xFF111318);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        View btnBack = makeHeaderBtn(ICON_BACK, 0x16FFFFFF, 0xFFE2E8F0);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        backLp.rightMargin = dp(7);
        btnBack.setLayoutParams(backLp);
        btnBack.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            dispatchKey(KeyEvent.KEYCODE_BACK);
        });
        header.addView(btnBack);

        ImageView iconView = new ImageView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(16), dp(16));
        ilp.rightMargin = dp(6);
        iconView.setLayoutParams(ilp);
        try {
            Drawable d = ctx.getPackageManager().getApplicationIcon(pkg);
            iconView.setImageDrawable(d);
        } catch (Throwable ignored) {}
        header.addView(iconView);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(label);
        titleTv.setTextColor(0xFFF4F6F9);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(titleTv);

        View btnOpenApp = makeHeaderBtn(ICON_EXPAND, 0x16FFFFFF, 0xFFE2E8F0);
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        openLp.leftMargin = dp(6);
        openLp.rightMargin = dp(6);
        btnOpenApp.setLayoutParams(openLp);
        btnOpenApp.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            String target = pkg;
            dismiss();
            AntiFpsDropEngine.launchFullscreenApp(ctx, target);
        });
        header.addView(btnOpenApp);

        View btnClose = makeHeaderBtn(ICON_CLOSE, 0x26EF4444, 0xFFFCA5A5);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        btnClose.setLayoutParams(closeLp);
        btnClose.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            dismiss();
        });
        header.addView(btnClose);

        rootCard.addView(header);

        View topDiv = new View(ctx);
        topDiv.setBackgroundColor(0x18FFFFFF);
        topDiv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        rootCard.addView(topDiv);

        FrameLayout contentWrap = new FrameLayout(ctx);
        contentWrap.setBackgroundColor(0xFF090A0C);
        contentWrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextureView tv = new TextureView(ctx);
        this.textureView = tv;
        tv.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (closed) return;
            int nw = r - l;
            int nh = b - t;
            if (nw > 0 && nh > 0 && (nw != (orr - ol) || nh != (ob - ot))) {
                SurfaceTexture curSt = tv.getSurfaceTexture();
                if (curSt != null) {
                    try { curSt.setDefaultBufferSize(vdW, vdH); } catch (Throwable ignored) {}
                }
                applyTextureTransform(nw, nh);
            }
        });
        contentWrap.addView(tv);

        rootCard.addView(contentWrap);

        FrameLayout resizeFooter = new FrameLayout(ctx);
        resizeFooter.setBackgroundColor(0xFF13161B);
        resizeFooter.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));

        CornerGripView leftGrip = new CornerGripView(ctx, false, dp(2f));
        FrameLayout.LayoutParams lgLp = new FrameLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        leftGrip.setLayoutParams(lgLp);
        leftGrip.setOnTouchListener(makeResizeTouchListener(leftGrip, false));
        resizeFooter.addView(leftGrip);

        View centerBar = new View(ctx);
        centerBar.setBackground(box(0x38E6ECF4, 0, 2f));
        FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(dp(30), dp(2.5f), Gravity.CENTER);
        centerBar.setLayoutParams(cbLp);
        resizeFooter.addView(centerBar);

        CornerGripView rightGrip = new CornerGripView(ctx, true, dp(2f));
        FrameLayout.LayoutParams rgLp = new FrameLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        rightGrip.setLayoutParams(rgLp);
        rightGrip.setOnTouchListener(makeResizeTouchListener(rightGrip, true));
        resizeFooter.addView(rightGrip);

        rootCard.addView(resizeFooter);

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int topSafe = Math.max(dp(16), getTopSafeInset() + dp(6));
        wmParams = new WindowManager.LayoutParams(
            winW,
            winH,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            wmParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        wmParams.gravity = Gravity.TOP | Gravity.START;
        wmParams.x = Math.max(dp(8), (dm.widthPixels - winW) / 2);
        wmParams.y = Math.max(topSafe, (dm.heightPixels - winH) / 2);

        header.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy, sw, sh, minTopY;
            private float tx, ty;
            private boolean dragging;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        DisplayMetrics liveDm = ctx.getResources().getDisplayMetrics();
                        sw = liveDm.widthPixels;
                        sh = liveDm.heightPixels;
                        minTopY = Math.max(dp(12), getTopSafeInset() + dp(4));
                        ix = wmParams.x;
                        iy = wmParams.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        if (!dragging && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) {
                            dragging = true;
                        }
                        if (!dragging) return true;
                        wmParams.x = Math.max(0, Math.min(sw - winW, ix + Math.round(dx)));
                        wmParams.y = Math.max(minTopY, Math.min(sh - dp(44), iy + Math.round(dy)));
                        try { if (rootCard != null && rootCard.isAttachedToWindow()) wm.updateViewLayout(rootCard, wmParams); } catch (Throwable ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        dragging = false;
                        return true;
                }
                return false;
            }
        });

        tv.setOnTouchListener((v, e) -> {
            if (closed || displayId <= 0 || v.getWidth() <= 0 || v.getHeight() <= 0) return true;
            final float sc = mapScale > 0.01f ? mapScale : ((float) v.getWidth() / Math.max(1, vdW));
            final float vx = Math.max(0f, Math.min(vdW - 1f, (e.getX() - mapOffX) / sc));
            final float vy = Math.max(0f, Math.min(vdH - 1f, (e.getY() - mapOffY) / sc));
            final int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                touchDownUptime = SystemClock.uptimeMillis();
            }
            final long downT = touchDownUptime > 0L ? touchDownUptime : SystemClock.uptimeMillis();
            final long nowT = SystemClock.uptimeMillis();
            final int dId = displayId;
            final IPopupUserService svc = remoteService;
            if (closed || ioExec.isShutdown()) return true;
            if (svc != null) {
                try {
                    ioExec.execute(() -> {
                        try {
                            svc.injectMotion(dId, act, vx, vy, downT, nowT);
                        } catch (Throwable ignored) {}
                    });
                } catch (Throwable ignored) {}
            } else if (act == MotionEvent.ACTION_UP) {
                final int tx = Math.round(vx);
                final int ty = Math.round(vy);
                try {
                    ioExec.execute(() -> runFallbackShell("input -d " + dId + " tap " + tx + " " + ty + " >/dev/null 2>&1"));
                } catch (Throwable ignored) {}
            }
            return true;
        });

        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
                if (closed) return;
                surfaceTexture.setDefaultBufferSize(vdW, vdH);
                applyTextureTransform(width, height);
                renderSurface = new Surface(surfaceTexture);
                bindShizukuOrFallback();
            }
            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
                if (closed) return;
                if (st != null) {
                    try { st.setDefaultBufferSize(vdW, vdH); } catch (Throwable ignored) {}
                }
                applyTextureTransform(w, h);
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });

        rootCard.setAlpha(0f);
        rootCard.setScaleX(0.92f);
        rootCard.setScaleY(0.92f);

        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                wm.addView(rootCard, wmParams);
                windowAdded = true;
                rootCard.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(ENTER_SPRING).start();
                return true;
            } catch (Throwable ignored) {
                closeInternal();
                return false;
            }
        }
        final LinearLayout cardToAdd = rootCard;
        final WindowManager.LayoutParams lpToAdd = wmParams;
        mainHandler.post(() -> {
            if (closed || cardToAdd == null || lpToAdd == null) return;
            try {
                wm.addView(cardToAdd, lpToAdd);
                windowAdded = true;
                cardToAdd.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(ENTER_SPRING).start();
            } catch (Throwable ignored) {
                closeInternal();
            }
        });
        return true;
    }

    private void applyTextureTransform(int viewW, int viewH) {
        if (textureView == null || viewW <= 0 || viewH <= 0 || vdW <= 0 || vdH <= 0) return;
        try {
            SurfaceTexture st = textureView.getSurfaceTexture();
            if (st != null) {
                st.setDefaultBufferSize(vdW, vdH);
            }
            float scale = Math.min((float) viewW / vdW, (float) viewH / vdH);
            float scaledW = vdW * scale;
            float scaledH = vdH * scale;
            float dx = (viewW - scaledW) * 0.5f;
            float dy = (viewH - scaledH) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scaledW / viewW, scaledH / viewH, 0f, 0f);
            m.postTranslate(dx, dy);
            textureView.setTransform(m);
            textureView.invalidate();
            mapScale = scale;
            mapOffX = dx;
            mapOffY = dy;
        } catch (Throwable ignored) {}
    }

    private void runIo(Runnable r) {
        if (closed || r == null || ioExec.isShutdown()) return;
        try {
            ioExec.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private void dispatchKey(final int keyCode) {
        final int dId = displayId;
        if (dId <= 0) return;
        final IPopupUserService svc = remoteService;
        runIo(() -> {
            if (svc != null) {
                try {
                    svc.injectKey(dId, keyCode);
                    return;
                } catch (Throwable ignored) {}
            }
            runFallbackShell("input -d " + dId + " keyevent " + keyCode + " >/dev/null 2>&1");
        });
    }

    private void runFallbackShell(String cmd) {
        if (RootHandler.isRooted()) {
            RootHandler.executeCommand(cmd);
        } else if (ShizukuBridge.isReady()) {
            ShizukuBridge.exec(cmd);
        }
    }

    private final ServiceConnection remoteConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (closed || binder == null || renderSurface == null) return;
            final IPopupUserService svcRef = IPopupUserService.Stub.asInterface(binder);
            remoteService = svcRef;
            runIo(() -> {
                try {
                    Surface sRef = renderSurface;
                    if (closed || svcRef == null || sRef == null) return;
                    int id = svcRef.createDisplay(sRef, vdW, vdH, vdDpi);
                    if (closed) {
                        if (id > 0) {
                            try { svcRef.releaseDisplay(); } catch (Throwable ignored2) {}
                        }
                        return;
                    }
                    if (id > 0) {
                        displayId = id;
                        launchTargetOnActiveDisplay();
                    } else {
                        mainHandler.post(VirtualPopupWindow.this::startLocalVirtualDisplayFallback);
                    }
                } catch (Throwable ignored) {
                    if (!closed) {
                        mainHandler.post(VirtualPopupWindow.this::startLocalVirtualDisplayFallback);
                    }
                }
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remoteService = null;
            displayId = -1;
            if (!closed) {
                mainHandler.post(() -> {
                    if (closed) return;
                    try {
                        Toast.makeText(ctx, Lang.t(ctx, "Shizuku disconnected, pop-up window closed", "Shizuku terputus, jendela pop-up ditutup"), Toast.LENGTH_SHORT).show();
                    } catch (Throwable ignored) {}
                    closeInternal();
                });
            }
        }
    };

    private void bindShizukuOrFallback() {
        if (ShizukuBridge.isReady()) {
            try {
                userServiceArgs = new Shizuku.UserServiceArgs(new ComponentName(ctx.getPackageName(), PopupUserService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("popup_vd")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE);
                Shizuku.bindUserService(userServiceArgs, remoteConn);
                boundRemote = true;
                mainHandler.postDelayed(() -> {
                    if (!closed && displayId <= 0 && remoteService == null && localVirtualDisplay == null) {
                        try {
                            Toast.makeText(ctx, Lang.t(ctx, "Failed to connect pop-up window", "Gagal menghubungkan jendela pop-up"), Toast.LENGTH_SHORT).show();
                        } catch (Throwable ignored) {}
                        closeInternal();
                    }
                }, 4500L);
                return;
            } catch (Throwable ignored) {}
        }
        startLocalVirtualDisplayFallback();
    }

    private void startLocalVirtualDisplayFallback() {
        if (closed || renderSurface == null) return;
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    | (1 << 8);
                localVirtualDisplay = dm.createVirtualDisplay("TermonPopup", vdW, vdH, vdDpi, renderSurface, flags);
                if (localVirtualDisplay != null && localVirtualDisplay.getDisplay() != null) {
                    displayId = localVirtualDisplay.getDisplay().getDisplayId();
                    launchTargetOnActiveDisplay();
                    return;
                }
            }
        } catch (Throwable ignored) {}
        if (!closed) {
            mainHandler.post(() -> {
                if (closed) return;
                try {
                    Toast.makeText(ctx, Lang.t(ctx, "Device does not support pop-up without Shizuku", "Perangkat tidak mendukung pop-up tanpa Shizuku"), Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {}
                closeInternal();
            });
        }
    }

    private void launchTargetOnActiveDisplay() {
        final int dId = displayId;
        if (dId <= 0) return;
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        final String comp = (launch != null && launch.getComponent() != null)
            ? launch.getComponent().flattenToShortString()
            : "";
        if (!comp.matches("^[a-zA-Z0-9._/$]+$")) return;
        final IPopupUserService svc = remoteService;
        runIo(() -> {
            if (svc != null) {
                try {
                    if (svc.launchApp(dId, comp)) return;
                } catch (Throwable ignored) {}
            }
            if (comp != null && comp.matches("^[a-zA-Z0-9._/$]+$")) {
                runFallbackShell(String.format(Locale.US, "am start --display %d -n '%s' >/dev/null 2>&1", dId, comp));
            }
        });
    }

    private void closeInternal() {
        synchronized (POPUP_LOCK) {
            if (closed) return;
            closed = true;
            if (activePopup == this) {
                activePopup = null;
            }
        }
        final int closingDisplayId = displayId;
        displayId = -1;
        final IPopupUserService svc = remoteService;
        remoteService = null;
        final VirtualDisplay localVd = localVirtualDisplay;
        localVirtualDisplay = null;
        final Surface surf = renderSurface;
        renderSurface = null;
        final boolean wasBound = boundRemote;
        boundRemote = false;
        final Shizuku.UserServiceArgs args = userServiceArgs;
        textureView = null;
        final LinearLayout cardToRemove = rootCard;
        rootCard = null;
        if (cardToRemove != null) {
            Runnable removeTask = () -> {
                if (!windowAdded) return;
                windowAdded = false;
                try {
                    cardToRemove.animate().cancel();
                    if (cardToRemove.isAttachedToWindow()) {
                        cardToRemove.animate()
                            .alpha(0f)
                            .scaleX(0.92f)
                            .scaleY(0.92f)
                            .setDuration(140L)
                            .setInterpolator(EXIT_EASE)
                            .withEndAction(() -> {
                                try { wm.removeViewImmediate(cardToRemove); } catch (Throwable ignored) {}
                            })
                            .start();
                    } else {
                        wm.removeViewImmediate(cardToRemove);
                    }
                } catch (Throwable ignored) {
                    try { wm.removeViewImmediate(cardToRemove); } catch (Throwable ignored2) {}
                }
            };
            if (Looper.myLooper() == Looper.getMainLooper()) {
                removeTask.run();
            } else {
                mainHandler.post(removeTask);
            }
        }
        try { ioExec.shutdownNow(); } catch (Throwable ignored) {}
        Thread cleanup = new Thread(() -> {
            if (svc != null) {
                try { svc.releaseDisplay(); } catch (Throwable ignored) {}
            }
            if (localVd != null) {
                try { localVd.setSurface(null); } catch (Throwable ignored) {}
                if (closingDisplayId > 0) {
                    runFallbackShell(String.format(Locale.US,
                        "dumpsys activity activities 2>/dev/null | awk -v d='displayId=%d' '/Display #/{inD=0} index($0,d)>0{inD=1} inD && /Task/{if(match($0,/#[0-9]+/)) print substr($0,RSTART+1,RLENGTH-1)}' | while read tid; do [ -n \"$tid\" ] && cmd activity task remove \"$tid\" 2>/dev/null || am task remove \"$tid\" 2>/dev/null; done; true",
                        closingDisplayId));
                    try { Thread.sleep(70L); } catch (Throwable ignored) {}
                }
                try { localVd.release(); } catch (Throwable ignored) {}
            }
            if (surf != null) {
                try { surf.release(); } catch (Throwable ignored) {}
            }
            if (wasBound && args != null) {
                try { Shizuku.unbindUserService(args, remoteConn, true); } catch (Throwable ignored) {}
            }
        }, "termon-popup-close");
        cleanup.setDaemon(true);
        cleanup.start();
    }
}
