package com.ilmi.termon.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import java.util.ArrayList;
import java.util.List;

public class TemperatureGraph extends View {
    private final Paint linePaint;
    private final Paint gridPaint;
    private final Paint textPaint;
    private final Paint badgePaint;
    private final Paint fillPaint;
    private final Paint dotPaint;
    private final List<Integer> dataPoints = new ArrayList<>();
    private final float[] ptX = new float[64];
    private final float[] ptY = new float[64];
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final RectF chartRect = new RectF();

    private final float density;
    private int maxTemp = 80;
    private int minTemp = 20;
    private int maxPoints = 30;
    private int accentColor;

    public TemperatureGraph(Context context) {
        this(context, null);
    }

    public TemperatureGraph(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TemperatureGraph(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        accentColor = getResources().getColor(R.color.accent, context.getTheme());

        gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(getResources().getColor(R.color.stroke, context.getTheme()));
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));

        linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setColor(accentColor);
        linePaint.setStrokeWidth(dp(2.2f));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);

        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);

        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(getResources().getColor(R.color.text_secondary, context.getTheme()));
        textPaint.setTextSize(dp(10.5f));
        textPaint.setTextAlign(Paint.Align.RIGHT);

        badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgePaint.setColor(getResources().getColor(R.color.text, context.getTheme()));
        badgePaint.setTextSize(dp(11.5f));
        badgePaint.setFakeBoldText(true);
        badgePaint.setTextAlign(Paint.Align.RIGHT);

        dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPaint.setColor(accentColor);
        dotPaint.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * density;
    }

    public void addDataPoint(int temp) {
        if (temp <= 0 || temp > 120) return;
        int clamped = Math.max(minTemp, Math.min(maxTemp, temp));
        dataPoints.add(clamped);
        if (dataPoints.size() > maxPoints) {
            dataPoints.remove(0);
        }
        updateGradient();
        invalidate();
    }

    public void replayReveal() {
        if (!AnimationHelper.animationsEnabled()) return;
        animate().cancel();
        setAlpha(0.45f);
        setTranslationY(dp(6f));
        animate().alpha(1f).translationY(0f).setDuration(260L).start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGradient();
    }

    private void updateGradient() {
        int height = getHeight();
        if (height <= 0) return;
        int topColor = Color.argb(56, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        LinearGradient gradient = new LinearGradient(
            0, dp(24f), 0, height - dp(12f),
            topColor,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        );
        fillPaint.setShader(gradient);
    }

    public void clear() {
        dataPoints.clear();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float leftPad = dp(38f);
        float rightPad = dp(12f);
        float topPad = dp(24f);
        float bottomPad = dp(12f);

        chartRect.set(leftPad, topPad, width - rightPad, height - bottomPad);

        for (int i = 0; i <= 4; i++) {
            float y = chartRect.top + (chartRect.height() * i / 4f);
            canvas.drawLine(chartRect.left, y, chartRect.right, y, gridPaint);

            int temp = maxTemp - ((maxTemp - minTemp) * i / 4);
            canvas.drawText(temp + "°", chartRect.left - dp(8f), y + dp(3.5f), textPaint);
        }

        if (dataPoints.isEmpty()) return;

        int lastTemp = dataPoints.get(dataPoints.size() - 1);
        int minSeen = lastTemp;
        int maxSeen = lastTemp;
        for (int v : dataPoints) {
            if (v < minSeen) minSeen = v;
            if (v > maxSeen) maxSeen = v;
        }
        String headerText = dataPoints.size() >= 2
            ? ("Min " + minSeen + "° · Maks " + maxSeen + "°  |  " + lastTemp + "°C")
            : (lastTemp + "°C");
        canvas.drawText(headerText, chartRect.right, dp(14f), badgePaint);

        if (dataPoints.size() == 1) {
            float norm = (dataPoints.get(0) - minTemp) / (float) (maxTemp - minTemp);
            float py = chartRect.bottom - (norm * chartRect.height());
            dotPaint.setAlpha(60);
            canvas.drawCircle(chartRect.left + dp(6f), py, dp(6.5f), dotPaint);
            dotPaint.setAlpha(255);
            canvas.drawCircle(chartRect.left + dp(6f), py, dp(3.2f), dotPaint);
            return;
        }

        linePath.reset();
        fillPath.reset();

        float stepX = chartRect.width() / (float) (maxPoints - 1);
        int count = Math.min(dataPoints.size(), ptX.length);
        for (int i = 0; i < count; i++) {
            ptX[i] = chartRect.left + (i * stepX);
            float normalizedTemp = (dataPoints.get(i) - minTemp) / (float) (maxTemp - minTemp);
            ptY[i] = chartRect.bottom - (normalizedTemp * chartRect.height());
        }

        linePath.moveTo(ptX[0], ptY[0]);
        fillPath.moveTo(ptX[0], chartRect.bottom);
        fillPath.lineTo(ptX[0], ptY[0]);

        for (int i = 0; i < count - 1; i++) {
            int i0 = Math.max(0, i - 1);
            int i3 = Math.min(count - 1, i + 2);
            float p0x = ptX[i0], p0y = ptY[i0];
            float p1x = ptX[i], p1y = ptY[i];
            float p2x = ptX[i + 1], p2y = ptY[i + 1];
            float p3x = ptX[i3], p3y = ptY[i3];

            float cp1x = p1x + (p2x - p0x) / 6f;
            float cp1y = Math.max(chartRect.top, Math.min(chartRect.bottom, p1y + (p2y - p0y) / 6f));
            float cp2x = p2x - (p3x - p1x) / 6f;
            float cp2y = Math.max(chartRect.top, Math.min(chartRect.bottom, p2y - (p3y - p1y) / 6f));

            linePath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2x, p2y);
            fillPath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2x, p2y);
        }

        float lastX = ptX[count - 1];
        float lastY = ptY[count - 1];
        fillPath.lineTo(lastX, chartRect.bottom);
        fillPath.close();

        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);

        dotPaint.setAlpha(55);
        canvas.drawCircle(lastX, lastY, dp(6.5f), dotPaint);
        dotPaint.setAlpha(255);
        canvas.drawCircle(lastX, lastY, dp(3.2f), dotPaint);
    }

    private static class PointF {
        final float x;
        final float y;
        PointF(float x, float y) { this.x = x; this.y = y; }
    }
}
