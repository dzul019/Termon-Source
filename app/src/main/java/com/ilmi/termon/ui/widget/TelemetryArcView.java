package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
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

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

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
        float d = context.getResources().getDisplayMetrics().density;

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
        titlePaint.setTextSize(19f * d);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setFakeBoldText(true);

        subPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        subPaint.setTextSize(9f * d);
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setLetterSpacing(0.08f);
        subPaint.setFakeBoldText(true);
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

        if (Math.abs(clamped - targetProgress) < 0.01f && Math.abs(currentProgress - clamped) < 0.01f) {
            invalidate();
            return;
        }
        targetProgress = clamped;
        if (sweepAnim != null) sweepAnim.cancel();
        if (!AnimationHelper.animationsEnabled()) {
            currentProgress = targetProgress;
            invalidate();
            return;
        }
        sweepAnim = ValueAnimator.ofFloat(currentProgress, targetProgress);
        sweepAnim.setDuration(360L);
        sweepAnim.setInterpolator(new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f));
        sweepAnim.addUpdateListener(a -> {
            currentProgress = (float) a.getAnimatedValue();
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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float d = getResources().getDisplayMetrics().density;
        float cx = w * 0.5f;
        float cy = h * 0.52f;
        float r = Math.min(w, h) * 0.39f;

        int tone = activeToneColor();
        int mutedTick = ContextCompat.getColor(getContext(), R.color.stroke);

        float tickOuter = r + 6.8f * d;
        float tickInner = r + 4.4f * d;
        int tickCount = 12;
        tickPaint.setColor(mutedTick);
        for (int i = 0; i <= tickCount; i++) {
            float frac = i / (float) tickCount;
            double rad = Math.toRadians(START_ANGLE + frac * SWEEP_MAX);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean major = (i % 3 == 0);
            tickPaint.setAlpha(major ? 165 : 80);
            float inner = major ? (tickInner - 1.3f * d) : tickInner;
            canvas.drawLine(cx + cos * inner, cy + sin * inner, cx + cos * tickOuter, cy + sin * tickOuter, tickPaint);
        }

        arcRect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_MAX, false, trackPaint);

        float sweep = SWEEP_MAX * currentProgress;
        progressPaint.setColor(tone);
        canvas.drawArc(arcRect, START_ANGLE, sweep, false, progressPaint);

        double tipRad = Math.toRadians(START_ANGLE + sweep);
        float tx = cx + (float) Math.cos(tipRad) * r;
        float ty = cy + (float) Math.sin(tipRad) * r;
        canvas.drawCircle(tx, ty, 4.6f * d, dotRingPaint);
        dotPaint.setColor(tone);
        canvas.drawCircle(tx, ty, 2.8f * d, dotPaint);

        canvas.drawText(title, cx, cy + 4f * d, titlePaint);
        subPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_secondary));
        canvas.drawText(subtitle, cx, cy + 20f * d, subPaint);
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
