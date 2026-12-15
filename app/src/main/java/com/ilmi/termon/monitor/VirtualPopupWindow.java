package com.ilmi.termon.monitor;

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
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.ilmi.termon.BuildConfig;
import com.ilmi.termon.core.AntiFpsDropEngine;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import com.ilmi.termon.utils.HapticFeedback;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public class VirtualPopupWindow {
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

    private LinearLayout rootCard;
    private TextureView textureView;
    private float mapScale = 1f;
    private float mapOffX = 0f;
    private float mapOffY = 0f;
    private WindowManager.LayoutParams wmParams;
    private VirtualDisplay localVirtualDisplay;
    private Surface renderSurface;
    private IPopupUserService remoteService;
    private Shizuku.UserServiceArgs userServiceArgs;
    private boolean boundRemote = false;
    private int displayId = -1;
    private boolean closed = false;
    private long touchDownUptime = 0L;

    public static boolean open(Context ctx, WindowManager wm, String pkg, String label, Rect bounds, int overlayType) {
        if (ctx == null || wm == null || pkg == null || pkg.isEmpty()) return false;
        dismiss();
        boolean canPriv = RootHandler.isRooted() || ShizukuBridge.isReady();
        if (!canPriv) {
            Toast.makeText(ctx, "Aktifkan Shizuku atau Root untuk membuka aplikasi pop-up", Toast.LENGTH_SHORT).show();
            return AntiFpsDropEngine.launchFullscreenApp(ctx, pkg);
        }
        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> AntiFpsDropEngine.onActiveAppOpened(appCtx, pkg)).start();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            final Rect targetBounds = bounds != null ? bounds : AntiFpsDropEngine.computeFreeformBounds(appCtx);
            new Thread(() -> {
                boolean ok = AntiFpsDropEngine.launchFreeformApp(appCtx, pkg, targetBounds);
                if (!ok) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        VirtualPopupWindow popup = new VirtualPopupWindow(appCtx, wm, pkg, label);
                        activePopup = popup;
                        popup.show(overlayType);
                    });
                }
            }).start();
            return true;
        }
        VirtualPopupWindow popup = new VirtualPopupWindow(ctx, wm, pkg, label);
        activePopup = popup;
        return popup.show(overlayType);
    }

    public static void dismiss() {
        VirtualPopupWindow cur = activePopup;
        activePopup = null;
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
        return dp(49);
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
        this.winW = Math.min(sw - dp(16), targetContentW);
        this.winH = Math.min(sh - dp(48), targetContentH + chromeH);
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

    private TextView makeHeaderBtn(String txt, int textColor) {
        TextView b = new TextView(ctx);
        b.setText(txt);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setTypeface(null, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(box(0xFF1C2028, 0x2CFFFFFF, 8f));
        return b;
    }

    private static final class CornerGripView extends View {
        private final boolean rightSide;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();
        private boolean active = false;

        CornerGripView(Context ctx, boolean rightSide, float strokePx) {
            super(ctx);
            this.rightSide = rightSide;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(strokePx);
            paint.setColor(0xB8E6ECF4);
        }

        void setActive(boolean active) {
            if (this.active != active) {
                this.active = active;
                paint.setColor(active ? 0xFFFFFFFF : 0xB8E6ECF4);
                invalidate();
            }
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
    }

    @SuppressLint("ClickableViewAccessibility")
    private View.OnTouchListener makeResizeTouchListener(final CornerGripView grip, final boolean rightSide) {
        return new View.OnTouchListener() {
            private float startRawX, startRawY;
            private int startW, startH, startX, startY, sw, sh, chromeH, minContentW, maxContentW;
            private long lastUpdateMs = 0L;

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
                        minContentW = dp(170);
                        maxContentW = Math.max(minContentW, Math.min(sw - dp(16), Math.round((sh - dp(48) - chromeH) * windowAspect)));
                        startRawX = e.getRawX();
                        startRawY = e.getRawY();
                        startW = winW;
                        startH = winH;
                        startX = wmParams.x;
                        startY = wmParams.y;
                        lastUpdateMs = 0L;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        long now = SystemClock.uptimeMillis();
                        if (now - lastUpdateMs < 16L) return true;
                        float dx = e.getRawX() - startRawX;
                        float dy = e.getRawY() - startRawY;
                        float effDx = rightSide ? dx : -dx;
                        float deltaW = Math.abs(effDx) >= Math.abs(dy * windowAspect) ? effDx : (dy * windowAspect);
                        int newW = Math.max(minContentW, Math.min(maxContentW, startW + Math.round(deltaW)));
                        int newH = Math.round(newW / windowAspect) + chromeH;
                        if (newH > sh - dp(40)) {
                            newH = sh - dp(40);
                            newW = Math.max(minContentW, Math.round((newH - chromeH) * windowAspect));
                        }
                        if (Math.abs(newW - winW) < 4 && Math.abs(newH - winH) < 4) return true;
                        int newX = rightSide ? startX : (startX + (startW - newW));
                        newX = Math.max(dp(4), Math.min(sw - newW - dp(4), newX));
                        int newY = Math.max(dp(20), Math.min(sh - dp(56), startY));
                        if (newY + newH > sh - dp(8)) {
                            newY = Math.max(dp(20), sh - newH - dp(8));
                        }
                        winW = newW;
                        winH = newH;
                        wmParams.width = winW;
                        wmParams.height = winH;
                        wmParams.x = newX;
                        wmParams.y = newY;
                        lastUpdateMs = now;
                        try { wm.updateViewLayout(rootCard, wmParams); } catch (Throwable ignored) {}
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
        header.setPadding(dp(7), dp(4), dp(7), dp(4));
        header.setBackgroundColor(0xFF13161B);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        TextView btnBack = makeHeaderBtn("‹", 0xFFE6ECF4);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(28), dp(24));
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
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(titleTv);

        TextView btnOpenApp = makeHeaderBtn("↗", 0xFFE6ECF4);
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(dp(28), dp(24));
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

        TextView btnClose = makeHeaderBtn("×", 0xFFE6ECF4);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(28), dp(24));
        btnClose.setLayoutParams(closeLp);
        btnClose.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            dismiss();
        });
        header.addView(btnClose);

        rootCard.addView(header);

        View topDiv = new View(ctx);
        topDiv.setBackgroundColor(0xFF252A34);
        topDiv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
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
        resizeFooter.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)));

        CornerGripView leftGrip = new CornerGripView(ctx, false, dp(1.8f));
        FrameLayout.LayoutParams lgLp = new FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        leftGrip.setLayoutParams(lgLp);
        leftGrip.setOnTouchListener(makeResizeTouchListener(leftGrip, false));
        resizeFooter.addView(leftGrip);

        View centerBar = new View(ctx);
        centerBar.setBackground(box(0x38E6ECF4, 0, 2f));
        FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(dp(28), dp(2), Gravity.CENTER);
        centerBar.setLayoutParams(cbLp);
        resizeFooter.addView(centerBar);

        CornerGripView rightGrip = new CornerGripView(ctx, true, dp(1.8f));
        FrameLayout.LayoutParams rgLp = new FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        rightGrip.setLayoutParams(rgLp);
        rightGrip.setOnTouchListener(makeResizeTouchListener(rightGrip, true));
        resizeFooter.addView(rightGrip);

        rootCard.addView(resizeFooter);

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        wmParams = new WindowManager.LayoutParams(
            winW,
            winH,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        wmParams.gravity = Gravity.TOP | Gravity.START;
        wmParams.x = Math.max(dp(8), (dm.widthPixels - winW) / 2);
        wmParams.y = Math.max(dp(36), (dm.heightPixels - winH) / 2);

        header.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy, sw, sh;
            private float tx, ty;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        DisplayMetrics liveDm = ctx.getResources().getDisplayMetrics();
                        sw = liveDm.widthPixels;
                        sh = liveDm.heightPixels;
                        ix = wmParams.x;
                        iy = wmParams.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        wmParams.x = Math.max(0, Math.min(sw - winW, ix + Math.round(e.getRawX() - tx)));
                        wmParams.y = Math.max(dp(20), Math.min(sh - dp(44), iy + Math.round(e.getRawY() - ty)));
                        try { if (rootCard != null) wm.updateViewLayout(rootCard, wmParams); } catch (Throwable ignored) {}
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

        try {
            wm.addView(rootCard, wmParams);
            return true;
        } catch (Throwable ignored) {
            closeInternal();
            return false;
        }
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
            remoteService = IPopupUserService.Stub.asInterface(binder);
            runIo(() -> {
                try {
                    int id = remoteService.createDisplay(renderSurface, vdW, vdH, vdDpi);
                    if (id > 0) {
                        displayId = id;
                        launchTargetOnActiveDisplay();
                    } else {
                        mainHandler.post(VirtualPopupWindow.this::startLocalVirtualDisplayFallback);
                    }
                } catch (Throwable ignored) {
                    mainHandler.post(VirtualPopupWindow.this::startLocalVirtualDisplayFallback);
                }
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remoteService = null;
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
                return;
            } catch (Throwable ignored) {}
        }
        startLocalVirtualDisplayFallback();
    }

    private void startLocalVirtualDisplayFallback() {
        if (closed || renderSurface == null) return;
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return;
            int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | (1 << 8);
            localVirtualDisplay = dm.createVirtualDisplay("TermonPopup", vdW, vdH, vdDpi, renderSurface, flags);
            if (localVirtualDisplay != null && localVirtualDisplay.getDisplay() != null) {
                displayId = localVirtualDisplay.getDisplay().getDisplayId();
                launchTargetOnActiveDisplay();
            }
        } catch (Throwable ignored) {}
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
        if (closed) return;
        closed = true;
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
        try {
            if (rootCard != null) {
                wm.removeView(rootCard);
                rootCard = null;
            }
        } catch (Throwable ignored) {}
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
