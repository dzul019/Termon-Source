package com.ilmi.termon.ui.widget;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.PathInterpolator;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.utils.Lang;

public class CircularGauge extends View {
    private static final int COL_WARM = 0xFFF59E0B;
    private static final int COL_HOT  = 0xFFF43F5E;
    private static final int SEGMENTS = 12;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f);

    private final ArgbEvaluator colorEvaluator = new ArgbEvaluator();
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
    private final float density;
    private final int colTextTertiary;
    private final int colBlue;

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
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        density = dm.density;
        float d = density;
        colTextTertiary = ContextCompat.getColor(context, R.color.text_tertiary);
        colBlue = ContextCompat.getColor(context, R.color.blue);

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
        valuePaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, dm));
        valuePaint.setTextAlign(Paint.Align.LEFT);
        valuePaint.setFakeBoldText(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            valuePaint.setFontFeatureSettings("tnum");
        }

        unitPaint.setColor(ContextCompat.getColor(context, R.color.text_tertiary));
        unitPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, dm));
        unitPaint.setTextAlign(Paint.Align.LEFT);
        unitPaint.setFakeBoldText(true);

        labelPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        labelPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, dm));
        labelPaint.setTextAlign(Paint.Align.LEFT);
        labelPaint.setLetterSpacing(0.10f);
        labelPaint.setFakeBoldText(true);

        statusPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, dm));
        statusPaint.setTextAlign(Paint.Align.RIGHT);
        statusPaint.setLetterSpacing(0.06f);
        statusPaint.setFakeBoldText(true);
    }

    public void setTemperature(float temp) {
        float clamped = Math.max(0f, Math.min(115f, temp));
        if (Math.abs(clamped - targetTemp) < 0.1f && currentTemp == targetTemp) return;
        targetTemp = clamped;
        if (animator != null) animator.cancel();
        if (!AnimationHelper.animationsEnabled()) {
            currentTemp = targetTemp;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(currentTemp, targetTemp);
        animator.setDuration(260L);
        animator.setInterpolator(EASE_OUT);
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
        if (t <= 0.5f) return colTextTertiary;
        if (t <= 42f) return colBlue;
        if (t < 54f) {
            float frac = (t - 42f) / 12f;
            return (int) colorEvaluator.evaluate(frac, colBlue, COL_WARM);
        }
        if (t < 68f) {
            float frac = (t - 54f) / 14f;
            return (int) colorEvaluator.evaluate(frac, COL_WARM, COL_HOT);
        }
        return COL_HOT;
    }

    private String resolveStateTag(float t) {
        if (t <= 0.5f) return "--";
        if (t >= 65f) return Lang.t(getContext(), "HOT", "PANAS");
        if (t >= 48f) return Lang.t(getContext(), "WARM", "HANGAT");
        return Lang.t(getContext(), "SAFE", "AMAN");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float d = density;
        float inset = 2.5f * d;
        float radius = 12f * d;
        cardRect.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(cardRect, radius, radius, tilePaint);
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint);
        float specY = inset + 1.5f * d;
        canvas.drawLine(inset + radius * 0.8f, specY, w - inset - radius * 0.8f, specY, specularPaint);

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
        float exactFilled = ratio * SEGMENTS;
        int fullCount = (int) Math.floor(exactFilled);
        float partial = exactFilled - fullCount;
        segFillPaint.setColor(tone);
        float sr = 1.6f * d;
        for (int i = 0; i < SEGMENTS; i++) {
            float sx = padX + i * (segW + gap);
            segRect.set(sx, barY, sx + segW, barY + barH);
            if (i < fullCount) {
                segFillPaint.setAlpha(255);
                canvas.drawRoundRect(segRect, sr, sr, segFillPaint);
            } else if (i == fullCount && partial > 0.01f) {
                canvas.drawRoundRect(segRect, sr, sr, segIdlePaint);
                segFillPaint.setAlpha(Math.max(18, Math.round(partial * 255f)));
                canvas.drawRoundRect(segRect, sr, sr, segFillPaint);
            } else {
                canvas.drawRoundRect(segRect, sr, sr, segIdlePaint);
            }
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
