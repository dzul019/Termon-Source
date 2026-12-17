package com.ilmi.termon.ui.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.MotionEvent;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.dynamicanimation.animation.DynamicAnimation;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.utils.HapticFeedback;

public class TermonSwitch extends SwitchMaterial {
    private boolean userInteracting = false;

    public TermonSwitch(Context context) {
        super(context);
        initCustom(context);
    }

    public TermonSwitch(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        initCustom(context);
    }

    public TermonSwitch(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initCustom(context);
    }

    private void initCustom(Context context) {
        setUseMaterialThemeColors(false);
        super.setThumbTintList(null);
        super.setTrackTintList(null);
        setThumbDrawable(ContextCompat.getDrawable(context, R.drawable.bg_termon_switch_thumb));
        setTrackDrawable(ContextCompat.getDrawable(context, R.drawable.bg_termon_switch_track));
        setShowText(false);
    }

    @Override
    public boolean performClick() {
        userInteracting = true;
        try {
            return super.performClick();
        } finally {
            userInteracting = false;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            userInteracting = true;
        }
        try {
            return super.onTouchEvent(ev);
        } finally {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                userInteracting = false;
            }
        }
    }

    @Override
    public void setChecked(boolean checked) {
        boolean changed = isChecked() != checked;
        super.setChecked(checked);
        if (changed && userInteracting && isAttachedToWindow()) {
            HapticFeedback.toggle(this, checked);
            if (AnimationHelper.animationsEnabled()) {
                setScaleX(0.94f);
                setScaleY(0.94f);
                AnimationHelper.springTo(this, DynamicAnimation.SCALE_X, 1f, 650f, 0.84f);
                AnimationHelper.springTo(this, DynamicAnimation.SCALE_Y, 1f, 650f, 0.84f);
            }
        }
    }

    @Override
    public void setThumbTintList(@Nullable ColorStateList tint) {
        super.setThumbTintList(null);
    }

    @Override
    public void setTrackTintList(@Nullable ColorStateList tint) {
        super.setTrackTintList(null);
    }
}
