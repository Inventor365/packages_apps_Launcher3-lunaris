/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.quickstep.util;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.content.Context;

import com.android.launcher3.LauncherPrefs;

public final class AppAnimationSpeed {
    private static final float BASE_DURATION = 500f;
    private static final float FAST_DURATION = 260f;
    private static final float MEDIUM_DURATION = 380f;

    private AppAnimationSpeed() {
    }

    public static float getLaunchScale(Context context) {
        return switch (LauncherPrefs.APP_ANIMATION_SPEED.get(context)) {
            case "fast" -> FAST_DURATION / BASE_DURATION;
            case "medium" -> MEDIUM_DURATION / BASE_DURATION;
            default -> 1f;
        };
    }

    public static float getCloseScale(Context context) {
        return (float) Math.sqrt(getLaunchScale(context));
    }

    public static float getStiffnessScale(Context context) {
        float scale = getCloseScale(context);
        return 1f / (scale * scale);
    }

    public static long scale(long duration, float scale) {
        return duration > 0 ? Math.round(duration * scale) : duration;
    }

    public static void scaleAnimator(Animator animator, float scale) {
        if (scale == 1f) return;
        animator.setStartDelay(scale(animator.getStartDelay(), scale));
        if (animator instanceof AnimatorSet set) {
            if (set.getDuration() > 0) set.setDuration(scale(set.getDuration(), scale));
            for (Animator child : set.getChildAnimations()) scaleAnimator(child, scale);
        } else if (animator.getDuration() > 0) {
            animator.setDuration(scale(animator.getDuration(), scale));
        }
    }
}
