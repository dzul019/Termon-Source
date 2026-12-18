package com.ilmi.termon.ui.widget;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.PathInterpolator;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.ui.AnimationHelper;

public class TelemetryArcView extends View {
    private static final float START_ANGLE = 145f;
    private static final float SWEEP_MAX = 250f;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f);

    private final ArgbEvaluator colorEvaluator = new ArgbEvaluator();
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final Paint.FontMetrics titleFm = new Paint.FontMetrics();
    private final Paint.FontMetrics subFm = new Paint.FontMetrics();
    private final Matrix gradientMatrix = new Matrix();
    private final int[] arcColors = new int[4];
    private final float[] arcPositions = new float[4];
    private final float density;
    private final int colStroke;
    private final int colTextSecondary;
    private int cachedTone;
    private int shaderTone = 0;
    private float shaderCx = -1f;
    private float shaderCy = -1f;

    private float currentProgress = 0.65f;
    private float targetProgress = 0.65f;
    private String title = "BAL";
    private String subtitle = "ADAPTIF";
    private int modeBucket = 1;
    private ValueAnimator sweepAnim;

    public TelemetryArcView(Context context) {
        this(context, null);
    }

    public TelemetryArcView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TelemetryArcView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        density = dm.density;
        float d = density;
        colStroke = ContextCompat.getColor(context, R.color.stroke);
        colTextSecondary = ContextCompat.getColor(context, R.color.text_secondary);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(6.2f * d);
        trackPaint.setColor(ContextCompat.getColor(context, R.color.stroke));

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStrokeWidth(1.1f * d);

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setStrokeWidth(6.6f * d);

        dotRingPaint.setStyle(Paint.Style.FILL);
        dotRingPaint.setColor(ContextCompat.getColor(context, R.color.card));

        dotPaint.setStyle(Paint.Style.FILL);

        titlePaint.setColor(ContextCompat.getColor(context, R.color.text));
        titlePaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 19f, dm));
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setFakeBoldText(true);

        subPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        subPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, dm));
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setLetterSpacing(0.08f);
        subPaint.setFakeBoldText(true);
        cachedTone = activeToneColor();
    }

    public void setTelemetry(float progress, String title, String subtitle, int colorResId) {
        float clamped = Math.max(0.05f, Math.min(1f, progress));
        int inferred = clamped >= 0.85f ? 2 : (clamped <= 0.45f ? 0 : 1);
        setTelemetryMode(inferred, clamped, title, subtitle);
    }

    public void setTelemetryMode(int bucket, float progress, String title, String subtitle) {
        float clamped = Math.max(0.05f, Math.min(1f, progress));
        this.title = title != null ? title : "";
        this.subtitle = subtitle != null ? subtitle : "";
        this.modeBucket = bucket;
        final int fromTone = this.cachedTone;
        final int toTone = activeToneColor();
        final float fromProgress = this.currentProgress;

        if (Math.abs(clamped - targetProgress) < 0.01f
            && Math.abs(currentProgress - clamped) < 0.01f
            && fromTone == toTone) {
            invalidate();
            return;
        }
        targetProgress = clamped;
        if (sweepAnim != null) sweepAnim.cancel();
        if (!AnimationHelper.animationsEnabled()) {
            currentProgress = targetProgress;
            cachedTone = toTone;
            invalidate();
            return;
        }
        sweepAnim = ValueAnimator.ofFloat(0f, 1f);
        sweepAnim.setDuration(360L);
        sweepAnim.setInterpolator(EASE_OUT);
        sweepAnim.addUpdateListener(a -> {
            float frac = (float) a.getAnimatedValue();
            currentProgress = fromProgress + (targetProgress - fromProgress) * frac;
            cachedTone = (int) colorEvaluator.evaluate(frac, fromTone, toTone);
            invalidate();
        });
        sweepAnim.start();
    }

    private int activeToneColor() {
        int slot = modeBucket == 3 ? ProfileState.SLOT_SMART
            : (modeBucket == 0 ? ProfileState.SLOT_COOL
            : (modeBucket == 2 ? ProfileState.SLOT_TURBO : ProfileState.SLOT_BALANCED));
        return ProfileState.getModeAccentColor(getContext(), slot);
    }

    private void updateArcShader(float cx, float cy, int tone) {
        if (shaderTone == tone && Math.abs(shaderCx - cx) < 0.5f && Math.abs(shaderCy - cy) < 0.5f
            && progressPaint.getShader() != null) {
            return;
        }
        shaderTone = tone;
        shaderCx = cx;
        shaderCy = cy;
        int startCol = Color.argb(145, Color.red(tone), Color.green(tone), Color.blue(tone));
        int brightCol = Color.argb(
            255,
            Math.min(255, Color.red(tone) + 32),
            Math.min(255, Color.green(tone) + 32),
            Math.min(255, Color.blue(tone) + 32)
        );
        float sweepEndFrac = SWEEP_MAX / 360f;
        arcColors[0] = startCol;
        arcColors[1] = tone;
        arcColors[2] = brightCol;
        arcColors[3] = startCol;
        arcPositions[0] = 0f;
        arcPositions[1] = sweepEndFrac * 0.58f;
        arcPositions[2] = sweepEndFrac;
        arcPositions[3] = 1f;
        SweepGradient sg = new SweepGradient(
            cx,
            cy,
            arcColors,
            arcPositions
        );
        gradientMatrix.reset();
        gradientMatrix.setRotate(START_ANGLE - 4f, cx, cy);
        sg.setLocalMatrix(gradientMatrix);
        progressPaint.setShader(sg);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float d = density;
        float cx = w * 0.5f;
        float cy = h * 0.52f;
        float r = Math.min(w, h) * 0.39f;

        int tone = cachedTone;
        int mutedTick = colStroke;

        float tickOuter = r + 6.8f * d;
        float tickInner = r + 4.4f * d;
        int tickCount = 12;
        for (int i = 0; i <= tickCount; i++) {
            float frac = i / (float) tickCount;
            double rad = Math.toRadians(START_ANGLE + frac * SWEEP_MAX);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean major = (i % 3 == 0);
            boolean lit = frac <= currentProgress + 0.005f;
            if (lit) {
                tickPaint.setColor(tone);
                tickPaint.setAlpha(major ? 235 : 155);
            } else {
                tickPaint.setColor(mutedTick);
                tickPaint.setAlpha(major ? 165 : 80);
            }
            float inner = major ? (tickInner - 1.3f * d) : tickInner;
            canvas.drawLine(cx + cos * inner, cy + sin * inner, cx + cos * tickOuter, cy + sin * tickOuter, tickPaint);
        }

        arcRect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_MAX, false, trackPaint);

        float sweep = SWEEP_MAX * currentProgress;
        updateArcShader(cx, cy, tone);
        canvas.drawArc(arcRect, START_ANGLE, sweep, false, progressPaint);

        double tipRad = Math.toRadians(START_ANGLE + sweep);
        float tx = cx + (float) Math.cos(tipRad) * r;
        float ty = cy + (float) Math.sin(tipRad) * r;
        canvas.drawCircle(tx, ty, 4.6f * d, dotRingPaint);
        dotPaint.setColor(tone);
        canvas.drawCircle(tx, ty, 2.8f * d, dotPaint);

        titlePaint.getFontMetrics(titleFm);
        subPaint.getFontMetrics(subFm);
        float titleH = titleFm.descent - titleFm.ascent;
        float subH = subFm.descent - subFm.ascent;
        float gap = 3f * d;
        float totalH = titleH + gap + subH;
        float topY = cy - totalH * 0.5f;
        float titleBaseY = topY - titleFm.ascent;
        float subBaseY = topY + titleH + gap - subFm.ascent;

        canvas.drawText(title, cx, titleBaseY, titlePaint);
        subPaint.setColor(colTextSecondary);
        canvas.drawText(subtitle, cx, subBaseY, subPaint);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (sweepAnim != null) {
            sweepAnim.cancel();
            sweepAnim = null;
        }
    }
}
