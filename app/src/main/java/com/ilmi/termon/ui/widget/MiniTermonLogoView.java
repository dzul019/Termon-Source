package com.ilmi.termon.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.ilmi.termon.ui.AnimationHelper;
import java.lang.ref.WeakReference;

public class MiniTermonLogoView extends View {
    private Bitmap unifiedLogo;
    private Bitmap[] darkPieces = new Bitmap[0];
    private Bitmap[] rimPieces = new Bitmap[0];
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint depthPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF iconRect = new RectF();
    private final RectF srcRect = new RectF();
    private final Camera camera3D = new Camera();
    private final Matrix matrix3D = new Matrix();
    private final Matrix maskMatrix = new Matrix();
    private final Matrix sheenMatrix = new Matrix();
    private LinearGradient sheenGrad;
    private float phase = 0f;
    private boolean lightSurface = false;
    private ValueAnimator loopAnim;

    public MiniTermonLogoView(Context context) {
        super(context);
        init(context);
    }

    public MiniTermonLogoView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MiniTermonLogoView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        lightSurface = (uiMode != Configuration.UI_MODE_NIGHT_YES);
        depthPaint.setColorFilter(new PorterDuffColorFilter(lightSurface ? 0xFF334155 : 0xFF141B24, PorterDuff.Mode.SRC_ATOP));
        loadLogoBitmapsAsync(context);
    }

    private void loadLogoBitmapsAsync(Context context) {
        if (context == null) return;
        if (AnimatedTermonLogoView.isCacheReady()) {
            applyCachedBitmaps();
            return;
        }
        final WeakReference<MiniTermonLogoView> ref = new WeakReference<>(this);
        AnimatedTermonLogoView.loadCacheAsync(context, () -> {
            MiniTermonLogoView v = ref.get();
            if (v == null) return;
            v.applyCachedBitmaps();
        });
    }

    private void applyCachedBitmaps() {
        Bitmap logo = AnimatedTermonLogoView.getCachedUnifiedLogo();
        if (logo == null || logo.isRecycled()) return;
        unifiedLogo = logo;
        darkPieces = AnimatedTermonLogoView.getCachedDarkPieces();
        rimPieces = AnimatedTermonLogoView.getCachedRimPieces();
        if (getWidth() > 0 && getHeight() > 0) {
            rebuildSheenShader(getWidth(), getHeight());
        }
        invalidate();
    }

    private void rebuildSheenShader(int w, int h) {
        if (w <= 0 || h <= 0 || unifiedLogo == null || unifiedLogo.isRecycled()) {
            sheenGrad = null;
            sheenPaint.setShader(null);
            return;
        }
        srcRect.set(0f, 0f, unifiedLogo.getWidth(), unifiedLogo.getHeight());
        BitmapShader maskShader = new BitmapShader(unifiedLogo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        maskMatrix.setRectToRect(srcRect, iconRect, Matrix.ScaleToFit.FILL);
        maskShader.setLocalMatrix(maskMatrix);
        sheenGrad = new LinearGradient(
            -w * 0.55f, 0f, w * 0.55f, h * 0.45f,
            new int[]{Color.TRANSPARENT, 0x2AE2ECF7, 0x58F1F5F9, 0x2AE2ECF7, Color.TRANSPARENT},
            new float[]{0f, 0.30f, 0.5f, 0.70f, 1f},
            Shader.TileMode.CLAMP
        );
        sheenPaint.setShader(new ComposeShader(maskShader, sheenGrad, PorterDuff.Mode.SRC_IN));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float pad = Math.min(w, h) * 0.06f;
        iconRect.set(pad, pad, w - pad, h - pad);
        rebuildSheenShader(w, h);
    }

    public void startLoop() {
        if (!AnimationHelper.animationsEnabled()) {
            phase = 0f;
            invalidate();
            return;
        }
        if (loopAnim != null && loopAnim.isRunning()) return;
        loopAnim = ValueAnimator.ofFloat(0f, 1f);
        loopAnim.setDuration(2200L);
        loopAnim.setRepeatCount(ValueAnimator.INFINITE);
        loopAnim.setInterpolator(new LinearInterpolator());
        loopAnim.addUpdateListener(a -> {
            if (!isAttachedToWindow() || !isShown()) {
                stopLoop();
                return;
            }
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        loopAnim.start();
    }

    public void stopLoop() {
        if (loopAnim != null) {
            loopAnim.cancel();
            loopAnim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (unifiedLogo == null || unifiedLogo.isRecycled() || darkPieces.length == 0) {
            loadLogoBitmapsAsync(getContext());
        }
        if (isShown()) startLoop();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopLoop();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown() && isAttachedToWindow()) startLoop();
        else stopLoop();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isShown() && isAttachedToWindow()) startLoop();
        else stopLoop();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0 || unifiedLogo == null || unifiedLogo.isRecycled()) return;

        float rad = (float) (phase * Math.PI * 2.0);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float rx = (float) (Math.sin(rad) * 7.5);
        float ry = (float) (Math.cos(rad) * 11.0);
        float sc = 0.96f + 0.04f * (0.5f + 0.5f * (float) Math.sin(rad));

        camera3D.save();
        camera3D.setLocation(0f, 0f, -12f);
        camera3D.rotateX(rx);
        camera3D.rotateY(ry);
        camera3D.getMatrix(matrix3D);
        camera3D.restore();
        matrix3D.preScale(sc, sc);
        matrix3D.preTranslate(-cx, -cy);
        matrix3D.postTranslate(cx, cy);

        canvas.save();
        canvas.concat(matrix3D);

        float extDx = -ry * 0.085f;
        float extDy = rx * 0.085f + (lightSurface ? 1.2f : 0f);
        canvas.save();
        canvas.translate(extDx, extDy);
        depthPaint.setAlpha(lightSurface ? 86 : 74);
        canvas.drawBitmap(unifiedLogo, null, iconRect, depthPaint);
        canvas.restore();

        bitmapPaint.setAlpha(255);
        if (darkPieces != null && darkPieces.length > 0) {
            for (int i = 0; i < darkPieces.length; i++) {
                Bitmap b = darkPieces[i];
                if (b == null || b.isRecycled()) continue;
                float pOff = rad + i * 1.45f;
                float dy = (float) Math.sin(pOff) * h * 0.032f;
                float dx = (float) Math.cos(pOff) * w * 0.018f;
                canvas.save();
                canvas.translate(dx, dy);
                canvas.drawBitmap(b, null, iconRect, bitmapPaint);
                if (rimPieces != null && i < rimPieces.length && rimPieces[i] != null && !rimPieces[i].isRecycled()) {
                    canvas.save();
                    canvas.translate(-dx * 0.25f, -dy * 0.25f);
                    canvas.drawBitmap(rimPieces[i], null, iconRect, bitmapPaint);
                    canvas.restore();
                }
                canvas.restore();
            }
        } else {
            canvas.drawBitmap(unifiedLogo, null, iconRect, bitmapPaint);
        }
        if (sheenGrad != null) {
            sheenMatrix.setTranslate((phase * 2.2f - 0.6f) * w, 0f);
            sheenGrad.setLocalMatrix(sheenMatrix);
            canvas.drawRect(iconRect, sheenPaint);
        }

        canvas.restore();
    }
}
