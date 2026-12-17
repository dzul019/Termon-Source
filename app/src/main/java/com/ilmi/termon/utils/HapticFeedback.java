package com.ilmi.termon.utils;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.HapticFeedbackConstants;
import android.view.View;

public class HapticFeedback {
    private static Vibrator vibrator;

    public static void init(Context context) {
        if (context == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            vibrator = vm != null ? vm.getDefaultVibrator() : null;
        } else {
            vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        }
    }

    public static void tap(View view) {
        if (view != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            return;
        }
        vibrateEffect(VibrationEffect.EFFECT_TICK, 10L);
    }

    public static void toggle(View view, boolean checked) {
        if (view != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                view.performHapticFeedback(checked ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF);
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            return;
        }
        vibrateEffect(VibrationEffect.EFFECT_CLICK, checked ? 12L : 8L);
    }

    public static void success(View view) {
        if (view != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            return;
        }
        vibrateEffect(VibrationEffect.EFFECT_CLICK, 18L);
    }

    public static void reject(View view) {
        if (view != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.performHapticFeedback(HapticFeedbackConstants.REJECT);
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
            return;
        }
        vibrateEffect(VibrationEffect.EFFECT_DOUBLE_CLICK, 24L);
    }

    public static void warning(View view) {
        reject(view);
    }

    public static void warning() {
        vibrateEffect(VibrationEffect.EFFECT_DOUBLE_CLICK, 24L);
    }

    public static void error(View view) {
        reject(view);
    }

    public static void error() {
        vibrateEffect(VibrationEffect.EFFECT_DOUBLE_CLICK, 30L);
    }

    public static void longPress(View view) {
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            return;
        }
        vibrateEffect(VibrationEffect.EFFECT_HEAVY_CLICK, 28L);
    }

    public static void longPress() {
        vibrateEffect(VibrationEffect.EFFECT_HEAVY_CLICK, 28L);
    }

    private static void vibrateEffect(int predefinedEffect, long fallbackMs) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(predefinedEffect));
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }
}
