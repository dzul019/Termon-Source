package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

public class ShimmerSkeletonView extends View {
    public static final int VARIANT_DEFAULT = 0;
    public static final int VARIANT_BANNER = 1;
    public static final int VARIANT_HERO = 2;
    public static final int VARIANT_GRAPH = 3;
    public static final int VARIANT_METRIC = 4;
    public static final int VARIANT_GAMING_HERO = 5;

    private static final Set<ShimmerSkeletonView> ACTIVE_VIEWS = new LinkedHashSet<>();
    private static ValueAnimator sharedAnimator;
    private static float sharedPhase = 0f;

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF innerRect = new RectF();
    private final Path clipPath = new Path();
    private final Matrix shaderMatrix = new Matrix();
    private LinearGradient sweepGrad;
    private float cornerRadiusPx;
    private int variant = VARIANT_DEFAULT;

    public ShimmerSkeletonView(Context context) {
        super(context);
        init(context);
    }

    public ShimmerSkeletonView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ShimmerSkeletonView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float d = context.getResources().getDisplayMetrics().density;
        cornerRadiusPx = 16f * d;
        cardPaint.setColor(ContextCompat.getColor(context, R.color.card));
        cardPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1f * d);
        borderPaint.setColor(ContextCompat.getColor(context, R.color.stroke));
        blockPaint.setStyle(Paint.Style.FILL);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(6f * d);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        resolveVariantFromTag();
    }

    private void resolveVariantFromTag() {
        Object tag = getTag();
        if (!(tag instanceof String)) return;
        String t = ((String) tag).trim().toLowerCase(java.util.Locale.US);
        if ("banner".equals(t)) variant = VARIANT_BANNER;
        else if ("hero".equals(t)) variant = VARIANT_HERO;
        else if ("graph".equals(t)) variant = VARIANT_GRAPH;
        else if ("metric".equals(t)) variant = VARIANT_METRIC;
        else if ("gaming_hero".equals(t)) variant = VARIANT_GAMING_HERO;
        else variant = VARIANT_DEFAULT;
    }

    public void setVariant(int variant) {
        this.variant = variant;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        resolveVariantFromTag();
        float d = getResources().getDisplayMetrics().density;
        float r = variant == VARIANT_BANNER ? 12f * d : cornerRadiusPx;
        cardRect.set(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d);
        clipPath.reset();
        clipPath.addRoundRect(cardRect, r, r, Path.Direction.CW);

        int bg = ContextCompat.getColor(getContext(), R.color.card2);
        int lum = (Color.red(bg) * 299 + Color.green(bg) * 587 + Color.blue(bg) * 114) / 1000;
        int blockColor = lum >= 128
            ? Color.rgb(
                Math.max(0, Color.red(bg) - 18),
                Math.max(0, Color.green(bg) - 18),
                Math.max(0, Color.blue(bg) - 16))
            : Color.rgb(
                Math.min(255, Color.red(bg) + 12),
                Math.min(255, Color.green(bg) + 12),
                Math.min(255, Color.blue(bg) + 14));
        blockPaint.setColor(blockColor);
        ringPaint.setColor(blockColor);
        int highlight = lum < 128 ? 0x22FFFFFF : 0xB8FFFFFF;
        int edgeGlow = lum < 128 ? 0x0EFFFFFF : 0x44FFFFFF;
        sweepGrad = new LinearGradient(
            -w * 0.95f, 0f, w * 0.15f, h * 0.30f,
            new int[]{Color.TRANSPARENT, edgeGlow, highlight, edgeGlow, Color.TRANSPARENT},
            new float[]{0f, 0.26f, 0.5f, 0.74f, 1f},
            Shader.TileMode.CLAMP
        );
        sweepPaint.setShader(sweepGrad);
        if (isShown() && isAttachedToWindow()) {
            registerToClock();
        }
    }

    private void registerToClock() {
        if (getWidth() <= 0 || !AnimationHelper.animationsEnabled()) return;
        ACTIVE_VIEWS.add(this);
        if (sharedAnimator == null) {
            sharedAnimator = ValueAnimator.ofFloat(0f, 1f);
            sharedAnimator.setDuration(1450L);
            sharedAnimator.setRepeatCount(ValueAnimator.INFINITE);
            sharedAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
            sharedAnimator.addUpdateListener(a -> {
                sharedPhase = (float) a.getAnimatedValue();
                Iterator<ShimmerSkeletonView> it = ACTIVE_VIEWS.iterator();
                while (it.hasNext()) {
                    ShimmerSkeletonView v = it.next();
                    if (!v.isAttachedToWindow() || !v.isShown()) {
                        it.remove();
                    } else {
                        v.invalidate();
                    }
                }
                if (ACTIVE_VIEWS.isEmpty() && sharedAnimator != null) {
                    sharedAnimator.cancel();
                    sharedAnimator = null;
                }
            });
            sharedAnimator.start();
        }
    }

    private void unregisterFromClock() {
        ACTIVE_VIEWS.remove(this);
        if (ACTIVE_VIEWS.isEmpty() && sharedAnimator != null) {
            sharedAnimator.cancel();
            sharedAnimator = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(() -> {
            if (isAttachedToWindow() && isShown() && getWidth() > 0) {
                registerToClock();
            }
        });
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown() && getWidth() > 0 && isAttachedToWindow()) {
            registerToClock();
        } else {
            unregisterFromClock();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isShown() && getWidth() > 0 && isAttachedToWindow()) {
            registerToClock();
        } else {
            unregisterFromClock();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float d = getResources().getDisplayMetrics().density;
        float rCard = variant == VARIANT_BANNER ? 12f * d : cornerRadiusPx;

        canvas.drawRoundRect(cardRect, rCard, rCard, cardPaint);
        canvas.drawRoundRect(cardRect, rCard, rCard, borderPaint);

        canvas.save();
        canvas.clipPath(clipPath);

        float pad = 16f * d;
        float rSmall = 6f * d;

        if (variant == VARIANT_BANNER) {
            float cy = h * 0.5f;
            canvas.drawCircle(pad + 4f * d, cy, 4f * d, blockPaint);
            innerRect.set(pad + 18f * d, cy - 5.5f * d, pad + w * 0.42f, cy + 5.5f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(w - pad - 58f * d, cy - 8f * d, w - pad, cy + 8f * d);
            canvas.drawRoundRect(innerRect, 8f * d, 8f * d, blockPaint);
        } else if (variant == VARIANT_HERO) {
            innerRect.set(pad, pad, pad + w * 0.34f, pad + 10f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(w - pad - 42f * d, pad - 2f * d, w - pad, pad + 12f * d);
            canvas.drawRoundRect(innerRect, 6f * d, 6f * d, blockPaint);

            float gapG = 8f * d;
            float gTileW = (w - pad * 2f - gapG * 2f) / 3f;
            float gTop = pad + 22f * d;
            float gBot = gTop + 86f * d;
            for (int i = 0; i < 3; i++) {
                float tx = pad + i * (gTileW + gapG);
                innerRect.set(tx, gTop, tx + gTileW, gBot);
                canvas.drawRoundRect(innerRect, 12f * d, 12f * d, blockPaint);
            }

            float tileTop = h - pad - 58f * d;
            float gap = 8f * d;
            float tileW = (w - pad * 2f - gap * 2f) / 3f;
            for (int i = 0; i < 3; i++) {
                float tx = pad + i * (tileW + gap);
                innerRect.set(tx, tileTop, tx + tileW, h - pad);
                canvas.drawRoundRect(innerRect, 10f * d, 10f * d, blockPaint);
            }
        } else if (variant == VARIANT_GRAPH) {
            innerRect.set(pad, pad, pad + w * 0.28f, pad + 10f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(w - pad - 54f * d, pad - 1f * d, w - pad, pad + 11f * d);
            canvas.drawRoundRect(innerRect, 6f * d, 6f * d, blockPaint);
            float chartTop = pad + 26f * d;
            innerRect.set(pad, chartTop, w - pad, h - pad);
            canvas.drawRoundRect(innerRect, 10f * d, 10f * d, blockPaint);
        } else if (variant == VARIANT_METRIC) {
            float badgeS = 34f * d;
            innerRect.set(pad, pad, pad + badgeS, pad + badgeS);
            canvas.drawRoundRect(innerRect, 10f * d, 10f * d, blockPaint);
            float tx = pad + badgeS + 10f * d;
            innerRect.set(tx, pad + 3f * d, Math.min(w - pad - 56f * d, tx + w * 0.36f), pad + 14f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(tx, pad + 20f * d, Math.min(w - pad - 56f * d, tx + w * 0.26f), pad + 29f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(w - pad - 48f * d, pad + 6f * d, w - pad, pad + 26f * d);
            canvas.drawRoundRect(innerRect, 8f * d, 8f * d, blockPaint);
            float barY = pad + badgeS + 14f * d;
            innerRect.set(pad, barY, w - pad, barY + 7f * d);
            canvas.drawRoundRect(innerRect, 4f * d, 4f * d, blockPaint);
            if (h >= 112f * d) {
                float footY = barY + 18f * d;
                innerRect.set(pad, footY, w - pad * 2.2f, footY + 12f * d);
                canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            }
        } else if (variant == VARIANT_GAMING_HERO) {
            float rad = 44f * d;
            float cx = pad + rad + 4f * d;
            float cy = pad + rad + 4f * d;
            innerRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
            canvas.drawArc(innerRect, 135f, 270f, false, ringPaint);
            float tx = cx + rad + 18f * d;
            innerRect.set(tx, pad + 10f * d, Math.min(w - pad, tx + w * 0.24f), pad + 20f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(tx, pad + 28f * d, Math.min(w - pad, tx + w * 0.42f), pad + 44f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(tx, pad + 56f * d, Math.min(w - pad, tx + w * 0.36f), pad + 67f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(tx, pad + 75f * d, Math.min(w - pad, tx + w * 0.30f), pad + 86f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            float segTop = h - pad - 44f * d;
            innerRect.set(pad, segTop, w - pad, h - pad);
            canvas.drawRoundRect(innerRect, 12f * d, 12f * d, blockPaint);
        } else {
            float badgeS = 36f * d;
            innerRect.set(pad, pad, pad + badgeS, pad + badgeS);
            canvas.drawRoundRect(innerRect, 10f * d, 10f * d, blockPaint);
            float tx = pad + badgeS + 12f * d;
            innerRect.set(tx, pad + 3f * d, Math.min(w - pad, tx + w * 0.42f), pad + 15f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            innerRect.set(tx, pad + 21f * d, Math.min(w - pad, tx + w * 0.28f), pad + 30f * d);
            canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            if (h >= 120f * d) {
                float y2 = pad + badgeS + 18f * d;
                innerRect.set(pad, y2, w - pad, y2 + 12f * d);
                canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
                innerRect.set(pad, y2 + 20f * d, w - pad * 2.4f, y2 + 32f * d);
                canvas.drawRoundRect(innerRect, rSmall, rSmall, blockPaint);
            }
        }

        if (sweepGrad != null) {
            float waveOffset = (getTop() % 900) * 0.35f;
            float travel = sharedPhase * (w * 2.45f) - (w * 0.20f);
            shaderMatrix.setTranslate(travel - waveOffset, 0f);
            sweepGrad.setLocalMatrix(shaderMatrix);
            canvas.drawRect(0f, 0f, w, h, sweepPaint);
        }
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        unregisterFromClock();
    }
}
