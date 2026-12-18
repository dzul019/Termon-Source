package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import androidx.annotation.Nullable;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.utils.Lang;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TemperatureGraph extends View {
    private static final PathInterpolator ENTRY_EASE = new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f);
    private static final int MAX_HISTORY_POINTS = 144;
    private static final long MIN_APPEND_INTERVAL_MS = 60L * 1000L;
    private static final float TEMP_DELTA_THRESHOLD = 1.5f;
    private static final int CPU_COLOR_LIGHT = 0xFFEA580C;
    private static final int CPU_COLOR_DARK = 0xFFF59E0B;
    private static final int GPU_COLOR_LIGHT = 0xFF0284C7;
    private static final int GPU_COLOR_DARK = 0xFF38BDF8;

    private final Paint cpuLinePaint;
    private final Paint gpuLinePaint;
    private final Paint gridPaint;
    private final Paint textPaint;
    private final Paint axisPaint;
    private final Paint legendPaint;
    private final Paint emptyPaint;
    private final Paint fillPaint;
    private final Paint dotPaint;
    private final Paint ringCutoutPaint;
    private final Paint crosshairPaint;
    private final Paint tooltipBgPaint;
    private final Paint tooltipStrokePaint;
    private final Paint tooltipTimePaint;
    private final Paint tooltipValPaint;

    private final List<Float> cpuPoints = new ArrayList<>();
    private final List<Float> gpuPoints = new ArrayList<>();
    private final List<Long> dataTimestamps = new ArrayList<>();
    private final float[] ptX = new float[MAX_HISTORY_POINTS];
    private final float[] cpuPtY = new float[MAX_HISTORY_POINTS];
    private final float[] gpuPtY = new float[MAX_HISTORY_POINTS];
    private final boolean[] cpuValid = new boolean[MAX_HISTORY_POINTS];
    private final boolean[] gpuValid = new boolean[MAX_HISTORY_POINTS];
    private final Path cpuLinePath = new Path();
    private final Path cpuFillPath = new Path();
    private final Path gpuLinePath = new Path();
    private final RectF chartRect = new RectF();
    private final RectF tooltipRect = new RectF();
    private final String[] gridLabels = new String[5];
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final Date reusedDate = new Date();

    private final float density;
    private final boolean isNightMode;
    private int cpuColor;
    private int gpuColor;
    private int minTemp = 20;
    private int maxTemp = 60;
    private float displayMinTemp = 20f;
    private float displayMaxTemp = 60f;
    private float startMinTemp = 20f;
    private float startMaxTemp = 60f;
    private int maxPoints = MAX_HISTORY_POINTS;
    private boolean hasValidCpuData = false;
    private boolean hasValidGpuData = false;
    private String cachedCpuLegend = "";
    private String cachedGpuLegend = "";
    private float cachedCpuLegendWidth = 0f;
    private float cachedGpuLegendWidth = 0f;
    private String leftAxisLabel = "";
    private String midAxisLabel = "";
    private String rightAxisLabel = "";
    private int scrubIndex = -1;
    private String scrubTimeText = "";
    private String scrubCpuText = "";
    private String scrubGpuText = "";
    private float scrubTimeWidth = 0f;
    private float scrubCpuWidth = 0f;
    private float scrubGpuWidth = 0f;
    private float entryProgress = 1f;
    private float pulsePhase = 0f;
    private ValueAnimator entryAnim;
    private ValueAnimator pulseAnim;
    private int cachedPathWidth = -1;
    private int cachedPathHeight = -1;
    private int cachedPathCount = -1;
    private float cachedPathEntry = -1f;
    private float cachedPathMinT = -1f;
    private float cachedPathMaxT = -1f;
    private long cachedPathLastTs = -1L;
    private float cachedPathLastCpu = -1f;
    private float cachedPathLastGpu = -1f;
    private int cachedLastValidCpuIdx = -1;
    private int cachedLastValidGpuIdx = -1;

    public TemperatureGraph(Context context) {
        this(context, null);
    }

    public TemperatureGraph(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TemperatureGraph(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        isNightMode = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        cpuColor = isNightMode ? CPU_COLOR_DARK : CPU_COLOR_LIGHT;
        gpuColor = isNightMode ? GPU_COLOR_DARK : GPU_COLOR_LIGHT;

        int strokeColor = getResources().getColor(R.color.stroke, context.getTheme());
        int cardColor = getResources().getColor(R.color.card, context.getTheme());
        int card2Color = getResources().getColor(R.color.card2, context.getTheme());
        int textColor = getResources().getColor(R.color.text, context.getTheme());
        int textSecondary = getResources().getColor(R.color.text_secondary, context.getTheme());
        int textTertiary = getResources().getColor(R.color.text_tertiary, context.getTheme());

        gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(strokeColor);
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));

        cpuLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        cpuLinePaint.setColor(cpuColor);
        cpuLinePaint.setStrokeWidth(dp(2.2f));
        cpuLinePaint.setStyle(Paint.Style.STROKE);
        cpuLinePaint.setStrokeJoin(Paint.Join.ROUND);
        cpuLinePaint.setStrokeCap(Paint.Cap.ROUND);

        gpuLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gpuLinePaint.setColor(gpuColor);
        gpuLinePaint.setStrokeWidth(dp(2.0f));
        gpuLinePaint.setStyle(Paint.Style.STROKE);
        gpuLinePaint.setStrokeJoin(Paint.Join.ROUND);
        gpuLinePaint.setStrokeCap(Paint.Cap.ROUND);

        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);

        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(textSecondary);
        textPaint.setTextSize(dp(10.5f));
        textPaint.setTextAlign(Paint.Align.RIGHT);

        axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        axisPaint.setColor(textTertiary);
        axisPaint.setTextSize(dp(9.5f));

        legendPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        legendPaint.setColor(textColor);
        legendPaint.setTextSize(dp(11f));
        legendPaint.setFakeBoldText(true);
        legendPaint.setTextAlign(Paint.Align.LEFT);

        emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        emptyPaint.setColor(textTertiary);
        emptyPaint.setTextSize(dp(12f));
        emptyPaint.setTextAlign(Paint.Align.CENTER);

        dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPaint.setColor(cpuColor);
        dotPaint.setStyle(Paint.Style.FILL);

        ringCutoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringCutoutPaint.setColor(cardColor);
        ringCutoutPaint.setStyle(Paint.Style.FILL);

        crosshairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        crosshairPaint.setColor(isNightMode ? 0x55FFFFFF : 0x38111113);
        crosshairPaint.setStrokeWidth(dp(1f));
        crosshairPaint.setStyle(Paint.Style.STROKE);

        tooltipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tooltipBgPaint.setColor(card2Color);
        tooltipBgPaint.setStyle(Paint.Style.FILL);

        tooltipStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tooltipStrokePaint.setColor(strokeColor);
        tooltipStrokePaint.setStrokeWidth(dp(1f));
        tooltipStrokePaint.setStyle(Paint.Style.STROKE);

        tooltipTimePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tooltipTimePaint.setColor(textSecondary);
        tooltipTimePaint.setTextSize(dp(10.5f));
        tooltipTimePaint.setFakeBoldText(true);
        tooltipTimePaint.setTextAlign(Paint.Align.LEFT);

        tooltipValPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tooltipValPaint.setColor(textColor);
        tooltipValPaint.setTextSize(dp(10.5f));
        tooltipValPaint.setFakeBoldText(true);
        tooltipValPaint.setTextAlign(Paint.Align.LEFT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            textPaint.setFontFeatureSettings("tnum");
            axisPaint.setFontFeatureSettings("tnum");
            legendPaint.setFontFeatureSettings("tnum");
            tooltipTimePaint.setFontFeatureSettings("tnum");
            tooltipValPaint.setFontFeatureSettings("tnum");
        }

        rebuildGridLabels();
    }

    private float dp(float v) {
        return v * density;
    }

    private float sanitizeTemp(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return 0f;
        if (value <= 0f || value > 125f) return 0f;
        return value;
    }

    public boolean hasCpuData() {
        return hasValidCpuData;
    }

    public boolean hasGpuData() {
        return hasValidGpuData;
    }

    public void setAccentColor(int color) {
        cpuColor = color;
        cpuLinePaint.setColor(cpuColor);
        updateGradient();
        invalidate();
    }

    private void rebuildGridLabels() {
        int span = Math.max(4, maxTemp - minTemp);
        for (int i = 0; i <= 4; i++) {
            int temp = maxTemp - Math.round((span * i) / 4f);
            gridLabels[i] = temp + "°";
        }
    }

    private void rebuildTimeAxisLabels() {
        if (dataTimestamps.isEmpty()) {
            leftAxisLabel = "";
            midAxisLabel = "";
            rightAxisLabel = "";
            return;
        }
        long oldest = dataTimestamps.get(0);
        long newest = dataTimestamps.get(dataTimestamps.size() - 1);
        long spanMs = Math.max(0L, newest - oldest);
        long spanMin = spanMs / 60000L;
        if (spanMin >= 60L) {
            long hours = Math.max(1L, Math.round(spanMin / 60.0));
            leftAxisLabel = "-" + hours + "h";
            long halfMin = spanMin / 2L;
            if (halfMin >= 60L) {
                midAxisLabel = "-" + Math.max(1L, Math.round(halfMin / 60.0)) + "h";
            } else {
                midAxisLabel = "-" + Math.max(1L, halfMin) + "m";
            }
            rightAxisLabel = Lang.t(getContext(), "Now", "Kini");
        } else if (spanMin >= 2L) {
            leftAxisLabel = "-" + spanMin + "m";
            midAxisLabel = "-" + Math.max(1L, spanMin / 2L) + "m";
            rightAxisLabel = Lang.t(getContext(), "Now", "Kini");
        } else {
            leftAxisLabel = "";
            midAxisLabel = "";
            rightAxisLabel = Lang.t(getContext(), "Now", "Kini");
        }
    }

    private void recomputeBoundsAndHeader() {
        hasValidCpuData = false;
        hasValidGpuData = false;
        int minSeen = Integer.MAX_VALUE;
        int maxSeen = Integer.MIN_VALUE;
        int latestCpu = -1;
        int latestGpu = -1;

        int n = dataTimestamps.size();
        for (int i = 0; i < n; i++) {
            float c = cpuPoints.get(i);
            float g = gpuPoints.get(i);
            if (c > 0f) {
                hasValidCpuData = true;
                int v = Math.round(c);
                latestCpu = v;
                if (v < minSeen) minSeen = v;
                if (v > maxSeen) maxSeen = v;
            }
            if (g > 0f) {
                hasValidGpuData = true;
                int v = Math.round(g);
                latestGpu = v;
                if (v < minSeen) minSeen = v;
                if (v > maxSeen) maxSeen = v;
            }
        }

        if (!hasValidCpuData && !hasValidGpuData) {
            minTemp = 20;
            maxTemp = 60;
            cachedCpuLegend = "";
            cachedGpuLegend = "";
            cachedCpuLegendWidth = 0f;
            cachedGpuLegendWidth = 0f;
            rebuildGridLabels();
            rebuildTimeAxisLabels();
            return;
        }

        int pad = 5;
        int rawMin = Math.max(0, minSeen - pad);
        int rawMax = maxSeen + pad;
        int span = rawMax - rawMin;
        if (span < 16) {
            int extra = 16 - span;
            rawMin = Math.max(0, rawMin - (extra / 2));
            rawMax = rawMin + 16;
        }
        int roundedMin = (rawMin / 4) * 4;
        int roundedMax = ((rawMax + 3) / 4) * 4;
        if (roundedMax - roundedMin < 16) {
            roundedMax = roundedMin + 16;
        }
        minTemp = roundedMin;
        maxTemp = roundedMax;
        rebuildGridLabels();
        rebuildTimeAxisLabels();

        if (hasValidCpuData && latestCpu > 0) {
            cachedCpuLegend = "CPU " + latestCpu + "°";
            cachedCpuLegendWidth = legendPaint.measureText(cachedCpuLegend);
        } else {
            cachedCpuLegend = "";
            cachedCpuLegendWidth = 0f;
        }

        if (hasValidGpuData && latestGpu > 0) {
            cachedGpuLegend = "GPU " + latestGpu + "°";
            cachedGpuLegendWidth = legendPaint.measureText(cachedGpuLegend);
        } else {
            cachedGpuLegend = "";
            cachedGpuLegendWidth = 0f;
        }

        if (scrubIndex >= n) {
            scrubIndex = n - 1;
        }
        if (scrubIndex >= 0) {
            updateScrubTooltip();
        }
    }

    private void updateScrubTooltip() {
        int n = dataTimestamps.size();
        if (scrubIndex < 0 || scrubIndex >= n) {
            scrubTimeText = "";
            scrubCpuText = "";
            scrubGpuText = "";
            scrubTimeWidth = 0f;
            scrubCpuWidth = 0f;
            scrubGpuWidth = 0f;
            return;
        }
        reusedDate.setTime(dataTimestamps.get(scrubIndex));
        scrubTimeText = timeFormat.format(reusedDate);
        scrubTimeWidth = tooltipTimePaint.measureText(scrubTimeText);

        float c = cpuPoints.get(scrubIndex);
        if (c > 0f) {
            scrubCpuText = "CPU " + Math.round(c) + "°";
            scrubCpuWidth = tooltipValPaint.measureText(scrubCpuText);
        } else {
            scrubCpuText = "";
            scrubCpuWidth = 0f;
        }

        float g = gpuPoints.get(scrubIndex);
        if (g > 0f) {
            scrubGpuText = "GPU " + Math.round(g) + "°";
            scrubGpuWidth = tooltipValPaint.measureText(scrubGpuText);
        } else {
            scrubGpuText = "";
            scrubGpuWidth = 0f;
        }
    }

    private void ensurePulseRunning() {
        if (!AnimationHelper.animationsEnabled() || !isAttachedToWindow() || !isShown() || (!hasValidCpuData && !hasValidGpuData)) return;
        if (pulseAnim != null && pulseAnim.isRunning()) return;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f);
        pulseAnim.setDuration(1800L);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.setInterpolator(new LinearInterpolator());
        pulseAnim.addUpdateListener(a -> {
            if (!isShown()) {
                stopPulse();
                return;
            }
            pulsePhase = (float) a.getAnimatedValue();
            invalidate();
        });
        pulseAnim.start();
    }

    private void stopPulse() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
        pulsePhase = 0f;
    }

    public void setDualHistory(float[] cpuTemps, float[] gpuTemps, long[] timestamps) {
        if (entryAnim != null) {
            entryAnim.cancel();
            entryAnim = null;
        }
        scrubIndex = -1;
        cpuPoints.clear();
        gpuPoints.clear();
        dataTimestamps.clear();

        if (timestamps != null && timestamps.length > 0) {
            int count = timestamps.length;
            if (cpuTemps != null) count = Math.min(count, cpuTemps.length);
            if (gpuTemps != null) count = Math.min(count, gpuTemps.length);
            int start = Math.max(0, count - maxPoints);
            long now = System.currentTimeMillis();
            for (int i = start; i < count; i++) {
                float c = cpuTemps != null ? sanitizeTemp(cpuTemps[i]) : 0f;
                float g = gpuTemps != null ? sanitizeTemp(gpuTemps[i]) : 0f;
                if (c <= 0f && g <= 0f) continue;
                long ts = timestamps[i] > 0L ? timestamps[i] : now;
                cpuPoints.add(c);
                gpuPoints.add(g);
                dataTimestamps.add(ts);
            }
        }

        recomputeBoundsAndHeader();
        displayMinTemp = minTemp;
        displayMaxTemp = maxTemp;
        entryProgress = 1f;
        if (hasValidCpuData || hasValidGpuData) {
            ensurePulseRunning();
        } else {
            stopPulse();
        }
        invalidate();
    }

    public void setHistory(float[] temps, long[] timestamps) {
        setDualHistory(temps, null, timestamps);
    }

    public void setHistory(List<Float> temps, List<Long> timestamps) {
        if (temps == null || timestamps == null) {
            setDualHistory(new float[0], new float[0], new long[0]);
            return;
        }
        int count = Math.min(temps.size(), timestamps.size());
        float[] tArr = new float[count];
        long[] tsArr = new long[count];
        for (int i = 0; i < count; i++) {
            Float tv = temps.get(i);
            Long tsv = timestamps.get(i);
            tArr[i] = tv != null ? tv : 0f;
            tsArr[i] = tsv != null ? tsv : 0L;
        }
        setDualHistory(tArr, null, tsArr);
    }

    public void addDualDataPoint(float cpuTemp, float gpuTemp) {
        float safeCpu = sanitizeTemp(cpuTemp);
        float safeGpu = sanitizeTemp(gpuTemp);
        if (safeCpu <= 0f && safeGpu <= 0f) return;

        long now = System.currentTimeMillis();
        boolean hadPoints = !dataTimestamps.isEmpty();
        startMinTemp = displayMinTemp;
        startMaxTemp = displayMaxTemp;

        boolean updatedInPlace = false;
        if (hadPoints) {
            int lastIdx = dataTimestamps.size() - 1;
            long lastTs = dataTimestamps.get(lastIdx);
            float lastCpu = cpuPoints.get(lastIdx);
            float lastGpu = gpuPoints.get(lastIdx);
            long elapsed = now - lastTs;
            float cpuDelta = (safeCpu > 0f && lastCpu > 0f) ? Math.abs(safeCpu - lastCpu) : 0f;
            float gpuDelta = (safeGpu > 0f && lastGpu > 0f) ? Math.abs(safeGpu - lastGpu) : 0f;
            long minInterval = dataTimestamps.size() < 2 ? 5000L : MIN_APPEND_INTERVAL_MS;
            if (elapsed < minInterval && cpuDelta < TEMP_DELTA_THRESHOLD && gpuDelta < TEMP_DELTA_THRESHOLD) {
                cpuPoints.set(lastIdx, safeCpu > 0f ? safeCpu : lastCpu);
                gpuPoints.set(lastIdx, safeGpu > 0f ? safeGpu : lastGpu);
                updatedInPlace = true;
            }
        }

        if (!updatedInPlace) {
            cpuPoints.add(safeCpu);
            gpuPoints.add(safeGpu);
            dataTimestamps.add(now);
            while (dataTimestamps.size() > maxPoints) {
                cpuPoints.remove(0);
                gpuPoints.remove(0);
                dataTimestamps.remove(0);
            }
        }

        recomputeBoundsAndHeader();
        if (!hadPoints || updatedInPlace || !AnimationHelper.animationsEnabled()) {
            displayMinTemp = minTemp;
            displayMaxTemp = maxTemp;
            entryProgress = 1f;
            ensurePulseRunning();
            invalidate();
            return;
        }

        if (entryAnim != null) entryAnim.cancel();
        entryProgress = 0f;
        entryAnim = ValueAnimator.ofFloat(0f, 1f);
        entryAnim.setDuration(280L);
        entryAnim.setInterpolator(ENTRY_EASE);
        entryAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            entryProgress = f;
            displayMinTemp = startMinTemp + (minTemp - startMinTemp) * f;
            displayMaxTemp = startMaxTemp + (maxTemp - startMaxTemp) * f;
            invalidate();
        });
        entryAnim.start();
        ensurePulseRunning();
    }

    public void addDataPoint(int temp) {
        addDualDataPoint((float) temp, 0f);
    }

    public void addPoint(float temp) {
        addDualDataPoint(temp, 0f);
    }

    public void replayReveal() {
        if (!AnimationHelper.animationsEnabled()) return;
        animate().cancel();
        setAlpha(0.45f);
        setTranslationY(dp(6f));
        animate().alpha(1f).translationY(0f).setDuration(260L).setInterpolator(ENTRY_EASE).start();
    }

    public void reveal() {
        replayReveal();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGradient();
    }

    private void updateGradient() {
        int height = getHeight();
        if (height <= 0) return;
        int topAlpha = isNightMode ? 52 : 44;
        int topColor = Color.argb(topAlpha, Color.red(cpuColor), Color.green(cpuColor), Color.blue(cpuColor));
        LinearGradient gradient = new LinearGradient(
            0f, dp(30f), 0f, Math.max(dp(31f), height - dp(20f)),
            topColor,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        );
        fillPaint.setShader(gradient);
    }

    public void clear() {
        if (entryAnim != null) {
            entryAnim.cancel();
            entryAnim = null;
        }
        stopPulse();
        scrubIndex = -1;
        cpuPoints.clear();
        gpuPoints.clear();
        dataTimestamps.clear();
        recomputeBoundsAndHeader();
        displayMinTemp = minTemp;
        displayMaxTemp = maxTemp;
        entryProgress = 1f;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int count = Math.min(dataTimestamps.size(), ptX.length);
        if (count <= 0 || (!hasValidCpuData && !hasValidGpuData) || chartRect.width() <= 0f) {
            return super.onTouchEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
            int idx;
            if (count == 1) {
                idx = 0;
            } else {
                float norm = (event.getX() - chartRect.left) / chartRect.width();
                float clamped = Math.max(0f, Math.min(1f, norm));
                idx = Math.round(clamped * (count - 1));
            }
            if (idx != scrubIndex) {
                scrubIndex = idx;
                updateScrubTooltip();
                try {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } catch (Throwable ignored) {}
                invalidate();
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (scrubIndex != -1) {
                scrubIndex = -1;
                invalidate();
            }
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private float mapTempToY(float temp, float lo, float hi) {
        float span = Math.max(1f, hi - lo);
        float norm = (temp - lo) / span;
        float clamped = Math.max(0f, Math.min(1f, norm));
        return chartRect.bottom - (clamped * chartRect.height());
    }

    private void drawLiveEndpoint(Canvas canvas, float x, float y, int color) {
        dotPaint.setColor(color);
        if (AnimationHelper.animationsEnabled()) {
            float haloR = dp(5.5f + 5.0f * pulsePhase);
            int haloAlpha = Math.max(0, Math.round((1f - pulsePhase) * 76f));
            dotPaint.setAlpha(haloAlpha);
            canvas.drawCircle(x, y, haloR, dotPaint);
        }
        dotPaint.setAlpha(56);
        canvas.drawCircle(x, y, dp(5.8f), dotPaint);
        dotPaint.setAlpha(255);
        canvas.drawCircle(x, y, dp(3.1f), dotPaint);
    }

    private void drawScrubMarker(Canvas canvas, float x, float y, int color) {
        dotPaint.setColor(color);
        dotPaint.setAlpha(60);
        canvas.drawCircle(x, y, dp(7.0f), dotPaint);
        canvas.drawCircle(x, y, dp(4.8f), ringCutoutPaint);
        dotPaint.setAlpha(255);
        canvas.drawCircle(x, y, dp(3.2f), dotPaint);
    }

    private void drawLegend(Canvas canvas) {
        float dotR = dp(3.2f);
        float dotGap = dp(5f);
        float itemGap = dp(12f);
        float baselineY = dp(16f);
        float dotY = baselineY - dp(3.6f);

        float right = chartRect.right;
        if (hasValidGpuData && !cachedGpuLegend.isEmpty()) {
            float textX = right - cachedGpuLegendWidth;
            canvas.drawText(cachedGpuLegend, textX, baselineY, legendPaint);
            float dotX = textX - dotGap - dotR;
            dotPaint.setColor(gpuColor);
            dotPaint.setAlpha(255);
            canvas.drawCircle(dotX, dotY, dotR, dotPaint);
            right = dotX - dotR - itemGap;
        }
        if (hasValidCpuData && !cachedCpuLegend.isEmpty()) {
            float textX = right - cachedCpuLegendWidth;
            canvas.drawText(cachedCpuLegend, textX, baselineY, legendPaint);
            float dotX = textX - dotGap - dotR;
            dotPaint.setColor(cpuColor);
            dotPaint.setAlpha(255);
            canvas.drawCircle(dotX, dotY, dotR, dotPaint);
        }
    }

    private void drawScrubTooltip(Canvas canvas, float anchorX) {
        float hPad = dp(9f);
        float dotR = dp(2.8f);
        float dotGap = dp(4f);
        float sepGap = dp(8f);
        float pillH = dp(22f);
        float pillTop = dp(2f);

        float contentW = scrubTimeWidth;
        boolean hasCpu = !scrubCpuText.isEmpty();
        boolean hasGpu = !scrubGpuText.isEmpty();
        if (hasCpu) {
            contentW += sepGap + (dotR * 2f) + dotGap + scrubCpuWidth;
        }
        if (hasGpu) {
            contentW += sepGap + (dotR * 2f) + dotGap + scrubGpuWidth;
        }
        float pillW = contentW + (hPad * 2f);

        float left = anchorX - (pillW * 0.5f);
        if (left < chartRect.left) left = chartRect.left;
        if (left + pillW > chartRect.right) left = chartRect.right - pillW;
        if (left < dp(4f)) left = dp(4f);

        tooltipRect.set(left, pillTop, left + pillW, pillTop + pillH);
        float cornerR = dp(11f);
        canvas.drawRoundRect(tooltipRect, cornerR, cornerR, tooltipBgPaint);
        canvas.drawRoundRect(tooltipRect, cornerR, cornerR, tooltipStrokePaint);

        float baselineY = pillTop + (pillH * 0.5f) + dp(3.6f);
        float dotY = pillTop + (pillH * 0.5f);
        float cursorX = left + hPad;

        canvas.drawText(scrubTimeText, cursorX, baselineY, tooltipTimePaint);
        cursorX += scrubTimeWidth;

        if (hasCpu) {
            cursorX += sepGap;
            dotPaint.setColor(cpuColor);
            dotPaint.setAlpha(255);
            canvas.drawCircle(cursorX + dotR, dotY, dotR, dotPaint);
            cursorX += (dotR * 2f) + dotGap;
            canvas.drawText(scrubCpuText, cursorX, baselineY, tooltipValPaint);
            cursorX += scrubCpuWidth;
        }
        if (hasGpu) {
            cursorX += sepGap;
            dotPaint.setColor(gpuColor);
            dotPaint.setAlpha(255);
            canvas.drawCircle(cursorX + dotR, dotY, dotR, dotPaint);
            cursorX += (dotR * 2f) + dotGap;
            canvas.drawText(scrubGpuText, cursorX, baselineY, tooltipValPaint);
        }
    }

    private void drawTimeAxis(Canvas canvas, int height) {
        if (leftAxisLabel.isEmpty() && rightAxisLabel.isEmpty()) return;
        float axisY = height - dp(3.5f);
        if (!leftAxisLabel.isEmpty()) {
            axisPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(leftAxisLabel, chartRect.left, axisY, axisPaint);
        }
        if (!midAxisLabel.isEmpty()) {
            axisPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(midAxisLabel, (chartRect.left + chartRect.right) * 0.5f, axisY, axisPaint);
        }
        if (!rightAxisLabel.isEmpty()) {
            axisPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(rightAxisLabel, chartRect.right, axisY, axisPaint);
        }
    }

    private void buildSeriesPath(Path linePath, @Nullable Path fillPath, float[] ys, boolean[] valid, int count) {
        linePath.reset();
        if (fillPath != null) fillPath.reset();

        int runStart = -1;
        for (int i = 0; i <= count; i++) {
            boolean ok = (i < count) && valid[i];
            if (ok) {
                if (runStart < 0) runStart = i;
            } else if (runStart >= 0) {
                int runEnd = i - 1;
                if (runEnd > runStart) {
                    linePath.moveTo(ptX[runStart], ys[runStart]);
                    if (fillPath != null) {
                        fillPath.moveTo(ptX[runStart], chartRect.bottom);
                        fillPath.lineTo(ptX[runStart], ys[runStart]);
                    }
                    for (int k = runStart; k < runEnd; k++) {
                        int i0 = Math.max(runStart, k - 1);
                        int i3 = Math.min(runEnd, k + 2);
                        float p0x = ptX[i0], p0y = ys[i0];
                        float p1x = ptX[k], p1y = ys[k];
                        float p2x = ptX[k + 1], p2y = ys[k + 1];
                        float p3x = ptX[i3], p3y = ys[i3];

                        float cp1x = p1x + (p2x - p0x) / 6f;
                        float cp1y = Math.max(chartRect.top, Math.min(chartRect.bottom, p1y + (p2y - p0y) / 6f));
                        float cp2x = p2x - (p3x - p1x) / 6f;
                        float cp2y = Math.max(chartRect.top, Math.min(chartRect.bottom, p2y - (p3y - p1y) / 6f));

                        linePath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2x, p2y);
                        if (fillPath != null) {
                            fillPath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2x, p2y);
                        }
                    }
                    if (fillPath != null) {
                        fillPath.lineTo(ptX[runEnd], chartRect.bottom);
                        fillPath.close();
                    }
                }
                runStart = -1;
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float leftPad = dp(38f);
        float rightPad = dp(12f);
        float topPad = dp(30f);
        float bottomPad = dp(20f);

        chartRect.set(leftPad, topPad, width - rightPad, height - bottomPad);
        if (chartRect.width() <= 0f || chartRect.height() <= 0f) return;

        if (fillPaint.getShader() == null) {
            updateGradient();
        }

        for (int i = 0; i <= 4; i++) {
            float y = chartRect.top + (chartRect.height() * i / 4f);
            canvas.drawLine(chartRect.left, y, chartRect.right, y, gridPaint);
            canvas.drawText(gridLabels[i], chartRect.left - dp(8f), y + dp(3.5f), textPaint);
        }

        int count = Math.min(dataTimestamps.size(), ptX.length);
        if (count <= 0 || (!hasValidCpuData && !hasValidGpuData)) {
            float cx = (chartRect.left + chartRect.right) * 0.5f;
            float cy = (chartRect.top + chartRect.bottom) * 0.5f + dp(4f);
            canvas.drawText(Lang.t(getContext(), "CPU & GPU sensors unavailable", "Sensor CPU & GPU tidak tersedia"), cx, cy, emptyPaint);
            return;
        }

        drawTimeAxis(canvas, height);

        long tailTs = dataTimestamps.get(count - 1);
        float tailCpu = cpuPoints.get(count - 1);
        float tailGpu = gpuPoints.get(count - 1);
        boolean needRebuild = (width != cachedPathWidth || height != cachedPathHeight
            || count != cachedPathCount || entryProgress != cachedPathEntry
            || displayMinTemp != cachedPathMinT || displayMaxTemp != cachedPathMaxT
            || tailTs != cachedPathLastTs || tailCpu != cachedPathLastCpu || tailGpu != cachedPathLastGpu);
        if (needRebuild) {
            float stepX = count > 1 ? (chartRect.width() / (float) (count - 1)) : 0f;
            int lastCpu = -1;
            int lastGpu = -1;
            for (int i = 0; i < count; i++) {
                ptX[i] = count > 1 ? (chartRect.left + (i * stepX)) : (chartRect.right - dp(6f));
                float c = cpuPoints.get(i);
                float g = gpuPoints.get(i);
                cpuValid[i] = c > 0f;
                gpuValid[i] = g > 0f;
                if (cpuValid[i]) {
                    cpuPtY[i] = mapTempToY(c, displayMinTemp, displayMaxTemp);
                    lastCpu = i;
                }
                if (gpuValid[i]) {
                    gpuPtY[i] = mapTempToY(g, displayMinTemp, displayMaxTemp);
                    lastGpu = i;
                }
            }

            if (entryProgress < 1f && count >= 2) {
                int lastIdx = count - 1;
                int prevIdx = count - 2;
                ptX[lastIdx] = ptX[prevIdx] + (ptX[lastIdx] - ptX[prevIdx]) * entryProgress;
                if (cpuValid[lastIdx] && cpuValid[prevIdx]) {
                    cpuPtY[lastIdx] = cpuPtY[prevIdx] + (cpuPtY[lastIdx] - cpuPtY[prevIdx]) * entryProgress;
                }
                if (gpuValid[lastIdx] && gpuValid[prevIdx]) {
                    gpuPtY[lastIdx] = gpuPtY[prevIdx] + (gpuPtY[lastIdx] - gpuPtY[prevIdx]) * entryProgress;
                }
            }

            if (hasValidCpuData) {
                if (count >= 2) {
                    buildSeriesPath(cpuLinePath, cpuFillPath, cpuPtY, cpuValid, count);
                } else if (lastCpu >= 0) {
                    float y0 = cpuPtY[lastCpu];
                    float xEnd = ptX[lastCpu];
                    cpuLinePath.reset();
                    cpuLinePath.moveTo(chartRect.left, y0);
                    cpuLinePath.lineTo(xEnd, y0);
                    cpuFillPath.reset();
                    cpuFillPath.moveTo(chartRect.left, chartRect.bottom);
                    cpuFillPath.lineTo(chartRect.left, y0);
                    cpuFillPath.lineTo(xEnd, y0);
                    cpuFillPath.lineTo(xEnd, chartRect.bottom);
                    cpuFillPath.close();
                }
            }

            if (hasValidGpuData) {
                if (count >= 2) {
                    buildSeriesPath(gpuLinePath, null, gpuPtY, gpuValid, count);
                } else if (lastGpu >= 0) {
                    float y0 = gpuPtY[lastGpu];
                    float xEnd = ptX[lastGpu];
                    gpuLinePath.reset();
                    gpuLinePath.moveTo(chartRect.left, y0);
                    gpuLinePath.lineTo(xEnd, y0);
                }
            }

            cachedPathWidth = width;
            cachedPathHeight = height;
            cachedPathCount = count;
            cachedPathEntry = entryProgress;
            cachedPathMinT = displayMinTemp;
            cachedPathMaxT = displayMaxTemp;
            cachedPathLastTs = tailTs;
            cachedPathLastCpu = tailCpu;
            cachedPathLastGpu = tailGpu;
            cachedLastValidCpuIdx = lastCpu;
            cachedLastValidGpuIdx = lastGpu;
        }

        int lastValidCpuIdx = cachedLastValidCpuIdx;
        int lastValidGpuIdx = cachedLastValidGpuIdx;

        if (hasValidCpuData && (count >= 2 || lastValidCpuIdx >= 0)) {
            canvas.drawPath(cpuFillPath, fillPaint);
            canvas.drawPath(cpuLinePath, cpuLinePaint);
        }

        if (hasValidGpuData && (count >= 2 || lastValidGpuIdx >= 0)) {
            canvas.drawPath(gpuLinePath, gpuLinePaint);
        }

        if (scrubIndex >= 0 && scrubIndex < count) {
            float sx = ptX[scrubIndex];
            canvas.drawLine(sx, chartRect.top, sx, chartRect.bottom, crosshairPaint);
            if (gpuValid[scrubIndex]) {
                drawScrubMarker(canvas, sx, gpuPtY[scrubIndex], gpuColor);
            }
            if (cpuValid[scrubIndex]) {
                drawScrubMarker(canvas, sx, cpuPtY[scrubIndex], cpuColor);
            }
            drawScrubTooltip(canvas, sx);
        } else {
            drawLegend(canvas);
            if (lastValidGpuIdx >= 0) {
                drawLiveEndpoint(canvas, ptX[lastValidGpuIdx], gpuPtY[lastValidGpuIdx], gpuColor);
            }
            if (lastValidCpuIdx >= 0) {
                drawLiveEndpoint(canvas, ptX[lastValidCpuIdx], cpuPtY[lastValidCpuIdx], cpuColor);
            }
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown()) {
            ensurePulseRunning();
        } else {
            stopPulse();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isShown()) {
            ensurePulseRunning();
        } else {
            stopPulse();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ensurePulseRunning();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (entryAnim != null) {
            entryAnim.cancel();
            entryAnim = null;
        }
        stopPulse();
    }
}
