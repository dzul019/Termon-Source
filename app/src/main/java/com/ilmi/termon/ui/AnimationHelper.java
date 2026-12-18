package com.ilmi.termon.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

public class AnimationHelper {
    public static final PathInterpolator EASE_OUT = new PathInterpolator(0.22f, 1.00f, 0.36f, 1.00f);
    public static final PathInterpolator EASE_EXIT = new PathInterpolator(0.40f, 0.00f, 1.00f, 1.00f);
    public static final PathInterpolator EASE_SPRING = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);
    private static final float SPRING_DAMPING = 0.70f;
    private static final float SPRING_STIFFNESS_RELEASE = 480f;
    private static final float SPRING_STIFFNESS_PRESS = 950f;
    private static final java.util.WeakHashMap<View, java.util.HashMap<String, SpringAnimation>> ACTIVE_SPRINGS = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, View.OnAttachStateChangeListener> SPRING_DETACH_LISTENERS = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<TextView, ValueAnimator> NUMBER_ANIMATORS = new java.util.WeakHashMap<>();

    public static boolean animationsEnabled() {
        try {
            return ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void animateCard(View view, int delay) {
        if (view == null) return;
        if (!animationsEnabled()) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        float d = view.getResources().getDisplayMetrics().density;
        float dy = 10f * d;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dy);
        view.setScaleX(0.985f);
        view.setScaleY(0.985f);
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260L)
            .setStartDelay(delay)
            .setInterpolator(EASE_SPRING)
            .start();
    }

    public static void animateCards(ViewGroup container) {
        if (container == null) return;
        int idx = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) {
                animateCard(child, Math.min(idx * 24, 120));
                idx++;
            }
        }
    }

    public static void welcomePage(ViewGroup container) {
        if (container == null || container.getVisibility() != View.VISIBLE) return;
        if (!animationsEnabled()) return;
        float dy = 16f * container.getResources().getDisplayMetrics().density;
        int idx = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) {
                child.animate().cancel();
                child.setAlpha(0f);
                child.setTranslationY(dy);
                child.setScaleX(0.965f);
                child.setScaleY(0.965f);
                child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(320L)
                    .setStartDelay(Math.min(idx * 38L, 210L))
                    .setInterpolator(EASE_SPRING)
                    .start();
                idx++;
            }
        }
    }

    public static void reAnimateVisibleTab(ViewGroup container) {
        if (container == null || container.getVisibility() != View.VISIBLE) return;
        if (!animationsEnabled()) return;
        float dy = 11f * container.getResources().getDisplayMetrics().density;
        int idx = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) {
                child.animate().cancel();
                child.setAlpha(0.25f);
                child.setTranslationY(dy);
                child.setScaleX(0.98f);
                child.setScaleY(0.98f);
                child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(255L)
                    .setStartDelay(Math.min(idx * 28L, 140L))
                    .setInterpolator(EASE_SPRING)
                    .start();
                idx++;
            }
        }
    }

    public static void popView(View view) {
        if (view == null) return;
        if (!animationsEnabled()) {
            view.setAlpha(1f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        view.animate().cancel();
        view.setAlpha(0.84f);
        view.setScaleX(0.90f);
        view.setScaleY(0.90f);
        view.animate().alpha(1f).setDuration(150L).setInterpolator(EASE_OUT).start();
        springTo(view, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
        springTo(view, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
    }

    public static void animateTextSwap(TextView tv, CharSequence next) {
        if (tv == null || next == null) return;
        CharSequence prev = tv.getText();
        if (TextUtils.equals(prev, next)) return;
        tv.setText(next);
        if (!animationsEnabled() || !tv.isShown()) return;
        float dy = 3f * tv.getResources().getDisplayMetrics().density;
        tv.animate().cancel();
        tv.setAlpha(0.62f);
        tv.setTranslationY(dy);
        tv.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(140L)
            .setInterpolator(EASE_OUT)
            .start();
    }

    public static AnimatorSet startBreathingDot(View dot) {
        if (dot == null || !animationsEnabled()) return null;
        ObjectAnimator a = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.40f, 1f);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.REVERSE);
        a.setDuration(1800L);
        a.setInterpolator(new AccelerateDecelerateInterpolator());
        ObjectAnimator sx = ObjectAnimator.ofFloat(dot, View.SCALE_X, 1f, 1.24f, 1f);
        sx.setRepeatCount(ValueAnimator.INFINITE);
        sx.setRepeatMode(ValueAnimator.REVERSE);
        sx.setDuration(1800L);
        sx.setInterpolator(new AccelerateDecelerateInterpolator());
        ObjectAnimator sy = ObjectAnimator.ofFloat(dot, View.SCALE_Y, 1f, 1.24f, 1f);
        sy.setRepeatCount(ValueAnimator.INFINITE);
        sy.setRepeatMode(ValueAnimator.REVERSE);
        sy.setDuration(1800L);
        sy.setInterpolator(new AccelerateDecelerateInterpolator());
        AnimatorSet set = new AnimatorSet();
        set.playTogether(a, sx, sy);
        dot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}
            @Override
            public void onViewDetachedFromWindow(View v) {
                set.cancel();
                v.removeOnAttachStateChangeListener(this);
            }
        });
        set.start();
        return set;
    }

    public static void animateNumber(TextView tv, int from, int to, String suffix) {
        if (tv == null) return;
        ValueAnimator prev = NUMBER_ANIMATORS.remove(tv);
        if (prev != null) {
            prev.cancel();
        }
        final String sfx = suffix != null ? suffix : "";
        if (!animationsEnabled() || from == to) {
            tv.setText(to + sfx);
            return;
        }
        final int[] lastVal = {Integer.MIN_VALUE};
        ValueAnimator va = ValueAnimator.ofInt(from, to);
        va.setDuration(300L);
        va.setInterpolator(EASE_OUT);
        va.addUpdateListener(a -> {
            int val = (int) a.getAnimatedValue();
            if (val != lastVal[0]) {
                lastVal[0] = val;
                tv.setText(val + sfx);
            }
        });
        va.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (NUMBER_ANIMATORS.get(tv) == va) {
                    NUMBER_ANIMATORS.remove(tv);
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (NUMBER_ANIMATORS.get(tv) == va) {
                    NUMBER_ANIMATORS.remove(tv);
                }
            }
        });
        NUMBER_ANIMATORS.put(tv, va);
        va.start();
    }

    public static void attachInteractiveTree(View root) {
        if (root == null) return;
        if (!"no_press_scale".equals(root.getTag()) && (root instanceof MaterialButton
            || (root instanceof MaterialCardView && root.isClickable())
            || (root instanceof android.widget.ImageButton && root.isClickable())
            || ("pressable".equals(root.getTag())))) {
            attachPressScale(root);
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                attachInteractiveTree(vg.getChildAt(i));
            }
        }
    }

    public static void crossFade(View fromView, View toView) {
        if (fromView != null) {
            if (!animationsEnabled()) {
                fromView.setVisibility(View.GONE);
            } else {
                fromView.animate().cancel();
                fromView.animate()
                    .alpha(0f)
                    .setDuration(140L)
                    .setInterpolator(EASE_EXIT)
                    .withEndAction(() -> {
                        fromView.setVisibility(View.GONE);
                        fromView.setAlpha(1f);
                    })
                    .start();
            }
        }
        if (toView != null) {
            toView.setVisibility(View.VISIBLE);
            if (!animationsEnabled()) {
                toView.setAlpha(1f);
            } else {
                toView.animate().cancel();
                toView.setAlpha(0f);
                toView.animate()
                    .alpha(1f)
                    .setDuration(200L)
                    .setInterpolator(EASE_OUT)
                    .start();
            }
        }
    }

    public static void animateProgress(ProgressBar bar, int target) {
        if (bar == null) return;
        int clamped = Math.max(0, Math.min(bar.getMax(), target));
        Object prevTag = bar.getTag();
        if (prevTag instanceof ObjectAnimator) {
            ((ObjectAnimator) prevTag).cancel();
        }
        int cur = bar.getProgress();
        if (cur == clamped) return;
        if (!animationsEnabled() || !bar.isShown()) {
            bar.setProgress(clamped);
            return;
        }
        ObjectAnimator anim = ObjectAnimator.ofInt(bar, "progress", cur, clamped);
        anim.setDuration(340L);
        anim.setInterpolator(EASE_OUT);
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (bar.getTag() == anim) {
                    bar.setTag(null);
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (bar.getTag() == anim) {
                    bar.setTag(null);
                }
            }
        });
        bar.setTag(anim);
        anim.start();
    }

    public static void attachScrollReveal(View scrollView, ViewGroup content) {
        if (scrollView == null || content == null || !animationsEnabled()) return;
        final float dy = 12f * scrollView.getResources().getDisplayMetrics().density;
        final java.util.HashSet<Integer> revealed = new java.util.HashSet<>();
        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            int viewH = v.getHeight();
            if (viewH <= 0) return;
            int visibleBottom = scrollY + viewH;
            for (int i = 0; i < content.getChildCount(); i++) {
                View child = content.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE) continue;
                int idKey = System.identityHashCode(child);
                if (revealed.contains(idKey)) continue;
                if (child.getTop() < visibleBottom - Math.round(18 * scrollView.getResources().getDisplayMetrics().density)
                    && child.getTop() > scrollY + Math.round(viewH * 0.55f)) {
                    revealed.add(idKey);
                    child.animate().cancel();
                    child.setAlpha(0.35f);
                    child.setTranslationY(dy);
                    child.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(EASE_OUT)
                        .start();
                }
            }
        });
    }

    public static void smoothScroll(ScrollView scrollView, int targetY) {
        if (scrollView == null) return;
        if (!animationsEnabled()) {
            scrollView.scrollTo(0, targetY);
            return;
        }
        ObjectAnimator anim = ObjectAnimator.ofInt(scrollView, "scrollY", scrollView.getScrollY(), targetY);
        anim.setDuration(240L);
        anim.setInterpolator(EASE_OUT);
        anim.start();
    }

    public static void revealFromSkeleton(View skeleton, ViewGroup content) {
        if (content == null) return;
        if (!animationsEnabled()) {
            if (skeleton != null) skeleton.setVisibility(View.GONE);
            content.setVisibility(View.VISIBLE);
            content.setAlpha(1f);
            return;
        }
        if (skeleton != null && skeleton.getVisibility() == View.VISIBLE) {
            skeleton.animate().cancel();
            skeleton.animate()
                .alpha(0f)
                .setDuration(120L)
                .setInterpolator(EASE_OUT)
                .withEndAction(() -> {
                    skeleton.setVisibility(View.GONE);
                    skeleton.setAlpha(1f);
                })
                .start();
        }
        content.animate().cancel();
        content.setVisibility(View.VISIBLE);
        content.setAlpha(1f);
        float d = content.getResources().getDisplayMetrics().density;
        float dy = 10f * d;
        int idx = 0;
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) {
                child.animate().cancel();
                child.setAlpha(0f);
                child.setTranslationY(dy);
                child.setScaleX(0.985f);
                child.setScaleY(0.985f);
                child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(260L)
                    .setStartDelay(45L + Math.min(idx * 28L, 140L))
                    .setInterpolator(EASE_SPRING)
                    .start();
                idx++;
            }
        }
    }

    public static void pulse(View view) {
        if (view == null || !animationsEnabled()) return;
        view.animate().cancel();
        view.animate()
            .scaleX(1.055f)
            .scaleY(1.055f)
            .setDuration(105L)
            .setInterpolator(EASE_OUT)
            .withEndAction(() -> {
                springTo(view, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                springTo(view, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
            })
            .start();
    }

    public static void glow(View view) {
        pulse(view);
    }

    public static void springTo(View v, DynamicAnimation.ViewProperty prop, float target, float stiffness, float damping) {
        if (v == null) return;
        if (!animationsEnabled()) {
            prop.setValue(v, target);
            return;
        }
        String key = prop == DynamicAnimation.SCALE_X ? "sx"
            : prop == DynamicAnimation.SCALE_Y ? "sy"
            : prop == DynamicAnimation.TRANSLATION_Y ? "ty"
            : prop == DynamicAnimation.TRANSLATION_X ? "tx"
            : String.valueOf(System.identityHashCode(prop));
        java.util.HashMap<String, SpringAnimation> map = ACTIVE_SPRINGS.get(v);
        if (map == null) {
            map = new java.util.HashMap<>();
            ACTIVE_SPRINGS.put(v, map);
        }
        if (!SPRING_DETACH_LISTENERS.containsKey(v)) {
            View.OnAttachStateChangeListener detachListener = new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View view) {}
                @Override
                public void onViewDetachedFromWindow(View view) {
                    java.util.HashMap<String, SpringAnimation> attached = ACTIVE_SPRINGS.remove(view);
                    if (attached != null) {
                        for (SpringAnimation a : new java.util.ArrayList<>(attached.values())) {
                            if (a != null && a.isRunning()) a.cancel();
                        }
                        attached.clear();
                    }
                    SPRING_DETACH_LISTENERS.remove(view);
                    view.removeOnAttachStateChangeListener(this);
                }
            };
            SPRING_DETACH_LISTENERS.put(v, detachListener);
            v.addOnAttachStateChangeListener(detachListener);
        }
        SpringAnimation prev = map.get(key);
        if (prev != null && prev.isRunning()) {
            prev.animateToFinalPosition(target);
            prev.getSpring().setStiffness(stiffness).setDampingRatio(damping);
            return;
        }
        SpringAnimation anim = new SpringAnimation(v, prop, target);
        anim.getSpring().setStiffness(stiffness).setDampingRatio(damping);
        anim.addEndListener((animation, canceled, value, velocity) -> {
            java.util.HashMap<String, SpringAnimation> cur = ACTIVE_SPRINGS.get(v);
            if (cur != null) {
                if (cur.get(key) == anim) {
                    cur.remove(key);
                }
                if (cur.isEmpty()) {
                    ACTIVE_SPRINGS.remove(v);
                }
            }
        });
        map.put(key, anim);
        anim.start();
    }

    public static void attachPressScale(View view) {
        if (view == null) return;
        final boolean[] pressed = {false};
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) return false;
            int act = event.getActionMasked();
            float density = v.getResources().getDisplayMetrics().density;
            float dip = 1.5f * density;
            if (act == MotionEvent.ACTION_DOWN) {
                if (!animationsEnabled()) return false;
                pressed[0] = true;
                float pressScale = v.getWidth() > Math.round(180f * density) ? 0.97f : 0.95f;
                springTo(v, DynamicAnimation.SCALE_X, pressScale, SPRING_STIFFNESS_PRESS, SPRING_DAMPING);
                springTo(v, DynamicAnimation.SCALE_Y, pressScale, SPRING_STIFFNESS_PRESS, SPRING_DAMPING);
                springTo(v, DynamicAnimation.TRANSLATION_Y, dip, SPRING_STIFFNESS_PRESS, SPRING_DAMPING);
                v.animate().cancel();
                v.animate().alpha(0.92f).setDuration(75L).start();
            } else if (act == MotionEvent.ACTION_MOVE) {
                if (pressed[0] && (event.getX() < 0f || event.getX() > v.getWidth() || event.getY() < 0f || event.getY() > v.getHeight())) {
                    pressed[0] = false;
                    if (animationsEnabled()) {
                        springTo(v, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                        springTo(v, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                        springTo(v, DynamicAnimation.TRANSLATION_Y, 0f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                        v.animate().cancel();
                        v.animate().alpha(1f).setDuration(140L).start();
                    }
                }
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (!pressed[0]) return false;
                pressed[0] = false;
                if (!animationsEnabled()) return false;
                springTo(v, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                springTo(v, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                springTo(v, DynamicAnimation.TRANSLATION_Y, 0f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                v.animate().cancel();
                v.animate().alpha(1f).setDuration(140L).start();
            }
            return false;
        });
    }

    public static void attachCardPress(View view) {
        if (view == null) return;
        if (!view.isClickable()) {
            view.setClickable(true);
            view.setSoundEffectsEnabled(false);
        }
        final boolean[] pressed = {false};
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) return false;
            int act = event.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (!animationsEnabled()) return false;
                pressed[0] = true;
                springTo(v, DynamicAnimation.SCALE_X, 0.985f, SPRING_STIFFNESS_PRESS, SPRING_DAMPING);
                springTo(v, DynamicAnimation.SCALE_Y, 0.985f, SPRING_STIFFNESS_PRESS, SPRING_DAMPING);
            } else if (act == MotionEvent.ACTION_MOVE) {
                if (pressed[0] && (event.getX() < 0f || event.getX() > v.getWidth() || event.getY() < 0f || event.getY() > v.getHeight())) {
                    pressed[0] = false;
                    if (animationsEnabled()) {
                        springTo(v, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                        springTo(v, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                    } else {
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                }
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (!pressed[0] && v.getScaleX() == 1f && v.getScaleY() == 1f) return false;
                pressed[0] = false;
                if (animationsEnabled()) {
                    springTo(v, DynamicAnimation.SCALE_X, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                    springTo(v, DynamicAnimation.SCALE_Y, 1f, SPRING_STIFFNESS_RELEASE, SPRING_DAMPING);
                } else {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                }
            }
            return false;
        });
    }
}
