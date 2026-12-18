package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AnimatedTermonLogoView extends View {
    private static Bitmap[] cachedDarkPieces;
    private static Bitmap[] cachedRimPieces;
    private static Bitmap cachedUnifiedFull;
    private static Bitmap cachedOutlineMask;
    private static final ExecutorService LOGO_CACHE_EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static final int[] RIM_SWEEP_COLORS = {
        0x2854626F,
        0x648FA3B5,
        0xB8CBD8E6,
        0xE8EAF2FA,
        0xFFFFFFFF,
        0xE8EAF2FA,
        0xB8CBD8E6,
        0x648FA3B5,
        0x2854626F
    };

    private static final float[] RIM_SWEEP_POS = {
        0.00f, 0.22f, 0.36f, 0.45f, 0.50f, 0.55f, 0.64f, 0.78f, 1.00f
    };

    private static final int[] LOCK_SHEEN_COLORS = {
        0x00FFFFFF,
        0x24D8E8FA,
        0x6BEAF4FF,
        0x24D8E8FA,
        0x00FFFFFF
    };

    private static final float[] LOCK_SHEEN_POS = {
        0.00f, 0.28f, 0.50f, 0.72f, 1.00f
    };

    private static final float[] BODY_STARTS = {0.00f, 0.06f, 0.12f, 0.18f};
    private static final float BODY_SPAN = 0.54f;
    private static final float[][] BODY_DIRS = {
        {-0.15f, -0.09f},
        {0.00f, 0.15f},
        {0.14f, -0.08f},
        {0.11f, 0.14f}
    };

    private Bitmap[] darkPieces = new Bitmap[0];
    private Bitmap[] rimPieces = new Bitmap[0];
    private Bitmap unifiedFull;
    private Bitmap outlineMask;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint rimSweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint lockSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    private final RectF srcRect = new RectF();
    private final RectF dstRect = new RectF();
    private final Camera camera3D = new Camera();
    private final Matrix matrix3D = new Matrix();
    private final Matrix maskMatrix = new Matrix();
    private final Matrix sweepMatrix = new Matrix();
    private final Matrix sheenMatrix = new Matrix();

    private BitmapShader maskShader;
    private SweepGradient sweepGradient;
    private LinearGradient lockSheenGrad;

    private float progress = 1f;
    private float tiltX = 0f;
    private float tiltY = 0f;
    private float orbitPhase = 0f;
    private boolean userTouching = false;
    private boolean lightSurface = false;
    private boolean idleOrbitEnabled = true;
    private boolean pendingStartAnim = false;
    private long pendingStartDurationMs = 980L;

    private ValueAnimator introAnim;
    private ValueAnimator orbitAnim;
    private SpringAnimation springTiltX;
    private SpringAnimation springTiltY;

    public AnimatedTermonLogoView(Context context) {
        super(context);
        init(context);
    }

    public AnimatedTermonLogoView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AnimatedTermonLogoView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        lightSurface = (uiMode != Configuration.UI_MODE_NIGHT_YES);
        loadBitmaps(context);

        shadowPaint.setColorFilter(new PorterDuffColorFilter(0xFF0B111A, PorterDuff.Mode.SRC_ATOP));

        springTiltX = new SpringAnimation(new FloatValueHolder(0f))
            .setSpring(new SpringForce(0f).setStiffness(SpringForce.STIFFNESS_LOW).setDampingRatio(0.76f));
        springTiltX.addUpdateListener((anim, val, vel) -> {
            tiltX = val;
            invalidate();
        });
        springTiltY = new SpringAnimation(new FloatValueHolder(0f))
            .setSpring(new SpringForce(0f).setStiffness(SpringForce.STIFFNESS_LOW).setDampingRatio(0.76f));
        springTiltY.addUpdateListener((anim, val, vel) -> {
            tiltY = val;
            invalidate();
        });
    }

    public static void prewarmCache(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        LOGO_CACHE_EXEC.execute(() -> ensureCache(appCtx));
    }

    public static boolean isCacheReady() {
        synchronized (AnimatedTermonLogoView.class) {
            return cachedUnifiedFull != null && !cachedUnifiedFull.isRecycled()
                && cachedDarkPieces != null && cachedDarkPieces.length > 0
                && cachedRimPieces != null && cachedRimPieces.length > 0
                && cachedOutlineMask != null && !cachedOutlineMask.isRecycled();
        }
    }

    public static Bitmap getCachedUnifiedLogo() {
        synchronized (AnimatedTermonLogoView.class) {
            return cachedUnifiedFull != null && !cachedUnifiedFull.isRecycled() ? cachedUnifiedFull : null;
        }
    }

    public static Bitmap[] getCachedDarkPieces() {
        synchronized (AnimatedTermonLogoView.class) {
            return cachedDarkPieces != null ? cachedDarkPieces : new Bitmap[0];
        }
    }

    public static Bitmap[] getCachedRimPieces() {
        synchronized (AnimatedTermonLogoView.class) {
            return cachedRimPieces != null ? cachedRimPieces : new Bitmap[0];
        }
    }

    public static void loadCacheAsync(Context context, Runnable onReady) {
        if (context == null) return;
        if (isCacheReady()) {
            if (onReady != null) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    onReady.run();
                } else {
                    MAIN_HANDLER.post(onReady);
                }
            }
            return;
        }
        final Context appCtx = context.getApplicationContext();
        LOGO_CACHE_EXEC.execute(() -> {
            ensureCache(appCtx);
            if (onReady != null) {
                MAIN_HANDLER.post(onReady);
            }
        });
    }

    public static Bitmap getUnifiedLogo(Context context) {
        if (context == null) return null;
        ensureCache(context.getApplicationContext());
        return cachedUnifiedFull;
    }

    public static Bitmap[] getDarkPieces(Context context) {
        if (context == null) return new Bitmap[0];
        ensureCache(context.getApplicationContext());
        return cachedDarkPieces != null ? cachedDarkPieces : new Bitmap[0];
    }

    public static Bitmap[] getRimPieces(Context context) {
        if (context == null) return new Bitmap[0];
        ensureCache(context.getApplicationContext());
        return cachedRimPieces != null ? cachedRimPieces : new Bitmap[0];
    }

    public static void clearCache() {
        synchronized (AnimatedTermonLogoView.class) {
            cachedUnifiedFull = null;
            cachedOutlineMask = null;
            cachedDarkPieces = null;
            cachedRimPieces = null;
        }
    }

    private static void ensureCache(Context context) {
        synchronized (AnimatedTermonLogoView.class) {
            if (cachedUnifiedFull != null && !cachedUnifiedFull.isRecycled()
                && cachedDarkPieces != null && cachedDarkPieces.length > 0
                && cachedRimPieces != null && cachedRimPieces.length > 0
                && cachedOutlineMask != null && !cachedOutlineMask.isRecycled()) {
                return;
            }
            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = 2;
            Bitmap source = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_launcher_foreground, decodeOpts);
            if (source == null) return;
            int w = source.getWidth();
            int h = source.getHeight();
            Bitmap[] rawPieces = LogoPieceSplitter.split(source);
            cachedOutlineMask = buildOutlineMask(source);
            cachedDarkPieces = new Bitmap[rawPieces.length];
            cachedRimPieces = new Bitmap[rawPieces.length];
            for (int i = 0; i < rawPieces.length; i++) {
                cachedDarkPieces[i] = buildDarkMetallicPiece(rawPieces[i]);
                cachedRimPieces[i] = buildTexturedSilverRimPiece(rawPieces[i]);
                if (rawPieces[i] != null && !rawPieces[i].isRecycled()) rawPieces[i].recycle();
            }
            if (!source.isRecycled()) source.recycle();
            cachedUnifiedFull = buildUnifiedFullBitmap(cachedDarkPieces, cachedRimPieces, w, h);
        }
    }

    private void loadBitmaps(Context context) {
        if (context == null) return;
        boolean ready = false;
        synchronized (AnimatedTermonLogoView.class) {
            if (cachedUnifiedFull != null && !cachedUnifiedFull.isRecycled()
                && cachedDarkPieces != null && cachedDarkPieces.length > 0
                && cachedRimPieces != null && cachedRimPieces.length > 0
                && cachedOutlineMask != null && !cachedOutlineMask.isRecycled()) {
                unifiedFull = cachedUnifiedFull;
                darkPieces = cachedDarkPieces;
                rimPieces = cachedRimPieces;
                outlineMask = cachedOutlineMask;
                ready = true;
            }
        }
        if (ready) return;
        final Context appCtx = context.getApplicationContext();
        final WeakReference<AnimatedTermonLogoView> ref = new WeakReference<>(this);
        LOGO_CACHE_EXEC.execute(() -> {
            ensureCache(appCtx);
            AnimatedTermonLogoView view = ref.get();
            if (view == null) return;
            view.post(() -> {
                AnimatedTermonLogoView v = ref.get();
                if (v == null) return;
                synchronized (AnimatedTermonLogoView.class) {
                    if (cachedUnifiedFull != null && !cachedUnifiedFull.isRecycled()) {
                        v.unifiedFull = cachedUnifiedFull;
                        v.darkPieces = cachedDarkPieces != null ? cachedDarkPieces : new Bitmap[0];
                        v.rimPieces = cachedRimPieces != null ? cachedRimPieces : new Bitmap[0];
                        v.outlineMask = cachedOutlineMask;
                    }
                }
                if (v.getWidth() > 0 && v.getHeight() > 0) {
                    v.rebuildShaders(v.getWidth(), v.getHeight());
                }
                if (v.pendingStartAnim) {
                    long dur = v.pendingStartDurationMs;
                    v.pendingStartAnim = false;
                    v.startLogoAnimation(dur);
                } else {
                    v.invalidate();
                }
            });
        });
    }

    private static Bitmap buildDarkMetallicPiece(Bitmap piece) {
        int w = piece.getWidth();
        int h = piece.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        c.drawBitmap(piece, 0f, 0f, p);

        Paint matteGrad = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        matteGrad.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        matteGrad.setShader(new LinearGradient(
            w * 0.10f, h * 0.08f,
            w * 0.92f, h * 0.94f,
            new int[]{0xFF0A0F1A, 0xFF1B283C, 0xFF384E6B, 0xFF162030, 0xFF2D4059},
            new float[]{0.0f, 0.24f, 0.48f, 0.76f, 1.0f},
            Shader.TileMode.CLAMP
        ));
        c.drawRect(0f, 0f, w, h, matteGrad);

        Paint satinSheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        satinSheen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        satinSheen.setShader(new LinearGradient(
            w * 0.04f, h * 0.04f,
            w * 0.78f, h * 0.72f,
            new int[]{0x88E2EEFC, 0x448FA9C7, 0x14384E6B, 0x00000000},
            new float[]{0.0f, 0.28f, 0.60f, 1.0f},
            Shader.TileMode.CLAMP
        ));
        c.drawRect(0f, 0f, w, h, satinSheen);

        Paint bounceSheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        bounceSheen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        bounceSheen.setShader(new LinearGradient(
            w * 0.92f, h * 0.94f,
            w * 0.48f, h * 0.50f,
            new int[]{0x38B8CADB, 0x00000000},
            new float[]{0.0f, 1.0f},
            Shader.TileMode.CLAMP
        ));
        c.drawRect(0f, 0f, w, h, bounceSheen);
        return out;
    }

    private static Bitmap buildTexturedSilverRimPiece(Bitmap piece) {
        Bitmap rimMask = buildOutlineMask(piece);
        if (rimMask == null) return null;
        int w = rimMask.getWidth();
        int h = rimMask.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        c.drawBitmap(rimMask, 0f, 0f, p);
        rimMask.recycle();

        Paint silverGrad = new Paint(Paint.ANTI_ALIAS_FLAG);
        silverGrad.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        silverGrad.setShader(new LinearGradient(
            w * 0.08f, h * 0.08f,
            w * 0.92f, h * 0.92f,
            new int[]{0xFFFFFFFF, 0xFFE2ECF8, 0xFF94ADC8, 0xFFF1F7FE, 0xFFC2D4E8},
            new float[]{0.0f, 0.24f, 0.52f, 0.78f, 1.0f},
            Shader.TileMode.CLAMP
        ));
        c.drawRect(0f, 0f, w, h, silverGrad);
        return out;
    }

    private static Bitmap buildUnifiedFullBitmap(Bitmap[] bodies, Bitmap[] rims, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        rp.setAlpha(255);
        for (int i = 0; i < bodies.length; i++) {
            if (bodies[i] != null && !bodies[i].isRecycled()) {
                c.drawBitmap(bodies[i], 0f, 0f, bp);
            }
            if (i < rims.length && rims[i] != null && !rims[i].isRecycled()) {
                c.drawBitmap(rims[i], 0f, 0f, rp);
            }
        }
        return out;
    }

    private static Bitmap buildOutlineMask(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        int[] out = new int[w * h];
        int[] hDist = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int rCheck = Math.max(4, Math.min(8, Math.round(Math.min(w, h) * 0.012f)));
        int rSq = rCheck * rCheck;
        int inf = rCheck + 2;

        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            int d = inf;
            for (int x = 0; x < w; x++) {
                if (((px[rowOff + x] >>> 24) & 0xFF) <= 24) {
                    d = 0;
                } else if (d < inf) {
                    d++;
                }
                hDist[rowOff + x] = d;
            }
            d = inf;
            for (int x = w - 1; x >= 0; x--) {
                if (((px[rowOff + x] >>> 24) & 0xFF) <= 24) {
                    d = 0;
                } else if (d < inf) {
                    d++;
                }
                if (d < hDist[rowOff + x]) {
                    hDist[rowOff + x] = d;
                }
            }
        }

        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            for (int x = 0; x < w; x++) {
                int idx = rowOff + x;
                int a = (px[idx] >>> 24) & 0xFF;
                if (a <= 12) continue;
                int minDistSq = rSq + 1;
                if (x < rCheck || x >= w - rCheck || y < rCheck || y >= h - rCheck) {
                    minDistSq = 1;
                } else {
                    int hd0 = hDist[idx];
                    if (hd0 <= rCheck) {
                        minDistSq = hd0 * hd0;
                    }
                    for (int dy = 1; dy <= rCheck && dy * dy < minDistSq; dy++) {
                        int dy2 = dy * dy;
                        int hdUp = hDist[(y - dy) * w + x];
                        if (hdUp <= rCheck) {
                            int d2 = dy2 + hdUp * hdUp;
                            if (d2 < minDistSq) minDistSq = d2;
                        }
                        int hdDown = hDist[(y + dy) * w + x];
                        if (hdDown <= rCheck) {
                            int d2 = dy2 + hdDown * hdDown;
                            if (d2 < minDistSq) minDistSq = d2;
                        }
                    }
                }
                if (minDistSq <= rSq) {
                    float dist = (float) Math.sqrt(minDistSq);
                    float edgeWeight = Math.max(0f, Math.min(1f, (rCheck + 0.6f - dist) / 1.8f));
                    int outA = Math.round(a * edgeWeight);
                    if (outA > 0) out[idx] = (outA << 24) | 0x00FFFFFF;
                }
            }
        }
        Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        mask.setPixels(out, 0, w, 0, 0, w, h);
        return mask;
    }

    private void rebuildShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float pad = Math.min(w, h) * 0.06f;
        dstRect.set(pad, pad, w - pad, h - pad);

        if (outlineMask != null && !outlineMask.isRecycled()) {
            srcRect.set(0f, 0f, outlineMask.getWidth(), outlineMask.getHeight());
            maskShader = new BitmapShader(outlineMask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            maskMatrix.reset();
            maskMatrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL);
            maskShader.setLocalMatrix(maskMatrix);

            sweepGradient = new SweepGradient(w * 0.5f, h * 0.5f, RIM_SWEEP_COLORS, RIM_SWEEP_POS);
            rimSweepPaint.setShader(new ComposeShader(maskShader, sweepGradient, PorterDuff.Mode.SRC_IN));
        }

        if (unifiedFull != null && !unifiedFull.isRecycled()) {
            srcRect.set(0f, 0f, unifiedFull.getWidth(), unifiedFull.getHeight());
            BitmapShader unifiedMaskShader = new BitmapShader(unifiedFull, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            maskMatrix.reset();
            maskMatrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL);
            unifiedMaskShader.setLocalMatrix(maskMatrix);

            lockSheenGrad = new LinearGradient(
                -w * 0.48f, -h * 0.12f,
                w * 0.14f, h * 0.42f,
                LOCK_SHEEN_COLORS,
                LOCK_SHEEN_POS,
                Shader.TileMode.CLAMP
            );
            lockSheenPaint.setShader(new ComposeShader(unifiedMaskShader, lockSheenGrad, PorterDuff.Mode.SRC_IN));
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildShaders(w, h);
    }

    public void setIdleOrbitEnabled(boolean enabled) {
        this.idleOrbitEnabled = enabled;
        if (!enabled) {
            stopIdleOrbitAndRim();
            orbitPhase = 0f;
            invalidate();
        } else if (isAttachedToWindow() && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
            startIdleOrbitAndRim();
        }
    }

    public void prepareIntro() {
        if (introAnim != null) introAnim.cancel();
        pendingStartAnim = false;
        progress = 0f;
        invalidate();
    }

    public void startLogoAnimation(long durationMs) {
        if (introAnim != null) introAnim.cancel();
        if (unifiedFull == null || unifiedFull.isRecycled()) {
            pendingStartAnim = true;
            pendingStartDurationMs = durationMs;
            progress = 0f;
            loadBitmaps(getContext());
            return;
        }
        pendingStartAnim = false;
        long d = durationMs > 0L ? Math.min(Math.max(durationMs, 480L), 1800L) : 980L;
        progress = 0f;
        introAnim = ValueAnimator.ofFloat(0f, 1f);
        introAnim.setDuration(d);
        introAnim.setInterpolator(new LinearInterpolator());
        introAnim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        introAnim.start();
        if (idleOrbitEnabled) {
            startIdleOrbitAndRim();
        }
    }

    private void startIdleOrbitAndRim() {
        if (!idleOrbitEnabled || !AnimationHelper.animationsEnabled()) return;
        if (orbitAnim != null && orbitAnim.isRunning()) return;
        orbitAnim = ValueAnimator.ofFloat(0f, 1f);
        orbitAnim.setDuration(4600L);
        orbitAnim.setRepeatCount(ValueAnimator.INFINITE);
        orbitAnim.setInterpolator(new LinearInterpolator());
        orbitAnim.addUpdateListener(a -> {
            if (!idleOrbitEnabled || !isAttachedToWindow() || getWindowVisibility() != VISIBLE || getVisibility() != VISIBLE) {
                stopIdleOrbitAndRim();
                return;
            }
            orbitPhase = (float) a.getAnimatedValue();
            invalidate();
        });
        orbitAnim.start();
    }

    private void stopIdleOrbitAndRim() {
        if (orbitAnim != null) {
            orbitAnim.cancel();
            orbitAnim = null;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!idleOrbitEnabled) return super.onTouchEvent(event);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                userTouching = true;
                springTiltX.cancel();
                springTiltY.cancel();
                updateTiltFromTouch(event.getX(), event.getY(), w, h);
                return true;
            case MotionEvent.ACTION_MOVE:
                updateTiltFromTouch(event.getX(), event.getY(), w, h);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                userTouching = false;
                springTiltX.setStartValue(tiltX);
                springTiltY.setStartValue(tiltY);
                springTiltX.animateToFinalPosition(0f);
                springTiltY.animateToFinalPosition(0f);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void updateTiltFromTouch(float x, float y, float w, float h) {
        float nx = ((x / w) - 0.5f) * 2f;
        float ny = ((y / h) - 0.5f) * 2f;
        tiltY = Math.max(-22f, Math.min(22f, nx * 22f));
        tiltX = Math.max(-22f, Math.min(22f, -ny * 22f));
        invalidate();
    }

    private static float easeOutQuint(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        float inv = 1f - c;
        return 1f - inv * inv * inv * inv * inv;
    }

    private static float easeOutSpring(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        if (c >= 1f) return 1f;
        float inv = 1f - c;
        float base = 1f - inv * inv * inv * inv;
        float settle = (float) (Math.exp(-4.8 * c) * Math.sin(c * Math.PI * 1.35) * 0.045f);
        float blend = 1f - smoothstep(0.92f, 1.0f, c);
        return base + settle * blend;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - edge0) / (edge1 - edge0)));
        return t * t * (3f - 2f * t);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || unifiedFull == null || unifiedFull.isRecycled()) return;
        if ((sweepGradient == null && outlineMask != null) || lockSheenGrad == null) {
            rebuildShaders(w, h);
        }

        float rad = (float) (orbitPhase * Math.PI * 2.0);
        float idleRamp = smoothstep(0.62f, 1.0f, progress);
        float idleWeight = idleOrbitEnabled ? idleRamp : 0f;
        float idleRy = (float) Math.sin(rad) * 11.5f * idleWeight;
        float idleRx = (float) Math.cos(rad) * 6.5f * idleWeight;
        float breath = 1f + 0.024f * (float) Math.sin(rad) * idleWeight;

        float introEase = easeOutQuint(Math.min(1f, progress / 0.62f));
        float introScale = (0.91f + 0.09f * introEase) * breath;
        float introRy = (1f - introEase) * -14f;
        float introRx = (1f - introEase) * 8f;

        float rx = userTouching ? tiltX : (tiltX + idleRx + introRx);
        float ry = userTouching ? tiltY : (tiltY + idleRy + introRy);

        camera3D.save();
        camera3D.setLocation(0f, 0f, -15f);
        camera3D.rotateX(rx);
        camera3D.rotateY(ry);
        camera3D.getMatrix(matrix3D);
        camera3D.restore();
        matrix3D.preScale(introScale, introScale);
        matrix3D.preTranslate(-w * 0.5f, -h * 0.5f);
        matrix3D.postTranslate(w * 0.5f, h * 0.5f);

        canvas.save();
        canvas.concat(matrix3D);

        float extDx = -ry * 0.14f;
        float extDy = rx * 0.14f;
        if (lightSurface) {
            float shadowFade = smoothstep(0.32f, 0.72f, progress);
            if (shadowFade > 0.01f) {
                canvas.save();
                canvas.translate(extDx * 0.65f + 2.0f, extDy * 0.65f + 3.0f);
                shadowPaint.setAlpha(Math.round(24f * shadowFade));
                canvas.drawBitmap(unifiedFull, null, dstRect, shadowPaint);
                canvas.restore();
            }
        }

        if (darkPieces.length > 0) {
            float rimRampMax = 212f + 28f * idleRamp;
            for (int i = 0; i < darkPieces.length; i++) {
                Bitmap body = darkPieces[i];
                if (body == null || body.isRecycled()) continue;
                float bStart = i < BODY_STARTS.length ? BODY_STARTS[i] : (i * 0.06f);
                float bLocal = (progress - bStart) / BODY_SPAN;
                if (bLocal <= 0f) continue;
                float bClamped = Math.min(1f, bLocal);
                float bEase = easeOutSpring(bClamped);
                float dirX = i < BODY_DIRS.length ? BODY_DIRS[i][0] : 0f;
                float dirY = i < BODY_DIRS.length ? BODY_DIRS[i][1] : 0.07f;

                float asmX = (1f - bEase) * w * dirX;
                float asmY = (1f - bEase) * h * dirY;
                float phaseOff = rad + i * 1.35f;
                float floatY = (float) Math.sin(phaseOff) * h * 0.014f * idleWeight;
                float floatX = (float) Math.cos(phaseOff) * w * 0.008f * idleWeight;

                canvas.save();
                canvas.translate(asmX + floatX, asmY + floatY);
                bodyPaint.setAlpha(Math.round(255f * smoothstep(0f, 0.30f, bClamped)));
                canvas.drawBitmap(body, null, dstRect, bodyPaint);

                if (i < rimPieces.length && rimPieces[i] != null && !rimPieces[i].isRecycled()) {
                    float rimReveal = smoothstep(0.12f, 0.65f, bClamped);
                    if (rimReveal > 0.005f) {
                        canvas.save();
                        canvas.translate(-floatX * 0.25f, -floatY * 0.25f);
                        rimPaint.setAlpha(Math.round(rimRampMax * rimReveal));
                        canvas.drawBitmap(rimPieces[i], null, dstRect, rimPaint);
                        canvas.restore();
                    }
                }
                canvas.restore();
            }
        } else {
            bodyPaint.setAlpha(255);
            canvas.drawBitmap(unifiedFull, null, dstRect, bodyPaint);
        }

        if (progress > 0.48f && progress < 0.88f && lockSheenGrad != null) {
            float sT = (progress - 0.48f) / 0.40f;
            float sEase = easeOutQuint(sT);
            float env = (float) Math.sin(sT * Math.PI);
            sheenMatrix.setTranslate((sEase * 2.15f - 0.45f) * w, 0f);
            lockSheenGrad.setLocalMatrix(sheenMatrix);
            lockSheenPaint.setAlpha(Math.round(255f * env));
            canvas.drawRect(dstRect, lockSheenPaint);
        }

        if (idleOrbitEnabled && sweepGradient != null) {
            float sweepFade = smoothstep(0.55f, 0.95f, progress);
            if (sweepFade > 0.005f) {
                sweepMatrix.setRotate(orbitPhase * 360f, w * 0.5f, h * 0.5f);
                sweepGradient.setLocalMatrix(sweepMatrix);
                rimSweepPaint.setAlpha(Math.round(150f * sweepFade));
                canvas.drawRect(dstRect, rimSweepPaint);
            }
        }

        canvas.restore();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loadBitmaps(getContext());
        if (idleOrbitEnabled && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
            startIdleOrbitAndRim();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pendingStartAnim = false;
        if (introAnim != null) {
            introAnim.cancel();
            introAnim = null;
        }
        stopIdleOrbitAndRim();
        if (springTiltX != null) springTiltX.cancel();
        if (springTiltY != null) springTiltY.cancel();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (idleOrbitEnabled && visibility == VISIBLE && getWindowVisibility() == VISIBLE && isAttachedToWindow()) {
            startIdleOrbitAndRim();
        } else {
            stopIdleOrbitAndRim();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (idleOrbitEnabled && visibility == VISIBLE && getVisibility() == VISIBLE && isAttachedToWindow()) {
            startIdleOrbitAndRim();
        } else {
            stopIdleOrbitAndRim();
        }
    }
}
