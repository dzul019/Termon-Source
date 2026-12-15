package com.ilmi.termon.ui.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.R;

public class TermonSwitch extends SwitchMaterial {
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
    public void setThumbTintList(@Nullable ColorStateList tint) {
        super.setThumbTintList(null);
    }

    @Override
    public void setTrackTintList(@Nullable ColorStateList tint) {
        super.setTrackTintList(null);
    }
}
