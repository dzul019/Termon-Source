package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.ilmi.termon.R;

public class CircularGauge extends View {
    private static final int COL_WARM = 0xFFF59E0B;
    private static final int COL_HOT  = 0xFFF43F5E;
    private static final int SEGMENTS = 12;

    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segIdlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF segRect = new RectF();

    private float currentTemp = 0f;
    private float targetTemp = 0f;
    private float maxTemp = 88f;
    private String label = "CPU";
    private ValueAnimator animator;

    public CircularGauge(Context context) {
        this(context, null);
    }

    public CircularGauge(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CircularGauge(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float d = context.getResources().getDisplayMetrics().density;

        int bgCol = ContextCompat.getColor(context, R.color.card2);
        tilePaint.setStyle(Paint.Style.FILL);
        tilePaint.setColor(bgCol);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1f * d);
        borderPaint.setColor(ContextCompat.getColor(context, R.color.stroke));

        int lum = (Color.red(bgCol) * 299 + Color.green(bgCol) * 587 + Color.blue(bgCol) * 114) / 1000;
        specularPaint.setStyle(Paint.Style.STROKE);
        specularPaint.setStrokeWidth(1f * d);
        specularPaint.setColor(lum < 128 ? 0x16FFFFFF : 0x80FFFFFF);

        segIdlePaint.setStyle(Paint.Style.FILL);
        segIdlePaint.setColor(ContextCompat.getColor(context, R.color.stroke));

        segFillPaint.setStyle(Paint.Style.FILL);

        valuePaint.setColor(ContextCompat.getColor(context, R.color.text));
        valuePaint.setTextSize(22f * d);
        valuePaint.setTextAlign(Paint.Align.LEFT);
        valuePaint.setFakeBoldText(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            valuePaint.setFontFeatureSettings("tnum");
        }

        unitPaint.setColor(ContextCompat.getColor(context, R.color.text_tertiary));
        unitPaint.setTextSize(11f * d);
        unitPaint.setTextAlign(Paint.Align.LEFT);
        unitPaint.setFakeBoldText(true);

        labelPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        labelPaint.setTextSize(10f * d);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        labelPaint.setLetterSpacing(0.10f);
        labelPaint.setFakeBoldText(true);

        statusPaint.setTextSize(9f * d);
        statusPaint.setTextAlign(Paint.Align.RIGHT);
        statusPaint.setLetterSpacing(0.06f);
        statusPaint.setFakeBoldText(true);
    }

    public void setTemperature(float temp) {
        float clamped = Math.max(0f, Math.min(115f, temp));
        if (Math.abs(clamped - targetTemp) < 0.1f && currentTemp == targetTemp) return;
        targetTemp = clamped;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(currentTemp, targetTemp);
        animator.setDuration(260L);
        animator.setInterpolator(new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f));
        animator.addUpdateListener(a -> {
            currentTemp = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public void setLabel(String label) {
        this.label = label != null ? label : "";
        invalidate();
    }

    private int resolveToneColor(float t) {
        if (t <= 0.5f) return ContextCompat.getColor(getContext(), R.color.text_tertiary);
        if (t >= 65f) return COL_HOT;
        if (t >= 48f) return COL_WARM;
        return ContextCompat.getColor(getContext(), R.color.blue);
    }

    private String resolveStateTag(float t) {
        if (t <= 0.5f) return "--";
        if (t >= 65f) return "PANAS";
        if (t >= 48f) return "HANGAT";
        return "AMAN";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float d = getResources().getDisplayMetrics().density;
        float inset = 2.5f * d;
        float radius = 12f * d;
        cardRect.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(cardRect, radius, radius, tilePaint);
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint);
        canvas.drawLine(inset + radius * 0.8f, inset + 0.6f * d, w - inset - radius * 0.8f, inset + 0.6f * d, specularPaint);

        float padX = inset + 10f * d;
        float padTop = inset + 15f * d;
        int tone = resolveToneColor(currentTemp);

        canvas.drawText(label, padX, padTop, labelPaint);
        statusPaint.setColor(tone);
        canvas.drawText(resolveStateTag(currentTemp), w - padX, padTop, statusPaint);

        String tempNum = currentTemp > 0.5f ? String.valueOf(Math.round(currentTemp)) : "--";
        float valY = h * 0.63f;
        canvas.drawText(tempNum, padX, valY, valuePaint);
        float numW = valuePaint.measureText(tempNum);
        canvas.drawText("°C", padX + numW + 2f * d, valY - 7f * d, unitPaint);

        float barH = 4.5f * d;
        float barY = h - inset - 11f * d;
        float barW = w - padX * 2f;
        float gap = 2.2f * d;
        float segW = (barW - gap * (SEGMENTS - 1)) / SEGMENTS;
        float ratio = currentTemp > 0.5f ? Math.max(0.05f, Math.min(1f, currentTemp / maxTemp)) : 0f;
        int filled = Math.round(ratio * SEGMENTS);
        segFillPaint.setColor(tone);
        float sr = 1.6f * d;
        for (int i = 0; i < SEGMENTS; i++) {
            float sx = padX + i * (segW + gap);
            segRect.set(sx, barY, sx + segW, barY + barH);
            canvas.drawRoundRect(segRect, sr, sr, i < filled ? segFillPaint : segIdlePaint);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }
}
