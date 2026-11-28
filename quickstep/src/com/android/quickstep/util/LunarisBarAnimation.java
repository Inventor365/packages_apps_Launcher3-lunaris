/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.quickstep.util;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;

import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.RemoteAnimationTarget;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.quickstep.SystemUiProxy;

public final class LunarisBarAnimation {
    private LunarisBarAnimation() {}

    @Nullable
    public static RectF getTarget(QuickstepLauncher launcher, RemoteAnimationTarget target) {
        return getTarget(launcher, launcher.getDragLayer(), launcher.getDeviceProfile(), target);
    }

    @Nullable
    public static RectF getTarget(Context context, @Nullable View animationRoot,
            DeviceProfile deviceProfile, @Nullable RemoteAnimationTarget target) {
        if (target == null || target.taskInfo == null
                || target.isTranslucent || target.rotationChange != 0
                || !ValueAnimator.areAnimatorsEnabled()
                || deviceProfile.getDeviceProperties().isTablet()
                || target.windowConfiguration.getWindowingMode() != WINDOWING_MODE_FULLSCREEN
                || target.windowConfiguration.getActivityType() != ACTIVITY_TYPE_STANDARD
                || target.taskInfo.topActivity == null
                || (target.taskInfo.pictureInPictureParams != null
                        && target.taskInfo.pictureInPictureParams.isAutoEnterEnabled())) {
            return null;
        }
        Display display = animationRoot != null ? animationRoot.getDisplay() : null;
        if (display == null) {
            DisplayManager displays = context.getSystemService(DisplayManager.class);
            display = displays != null ? displays.getDisplay(target.taskInfo.displayId) : null;
        }
        if (display == null || target.taskInfo.displayId != display.getDisplayId()) return null;

        Rect bounds = queryTarget(context, target, display, target.taskInfo.topActivity);
        ComponentName baseActivity = target.taskInfo.baseActivity;
        if (bounds == null && baseActivity != null
                && !baseActivity.getPackageName().equals(
                        target.taskInfo.topActivity.getPackageName())) {
            bounds = queryTarget(context, target, display, baseActivity);
        }
        if (bounds == null || bounds.isEmpty()) return null;
        RectF result = new RectF(bounds);
        if (animationRoot != null && animationRoot.isAttachedToWindow()) {
            int[] location = new int[2];
            animationRoot.getLocationOnScreen(location);
            result.offset(-location[0], -location[1]);
        }
        return result;
    }

    @Nullable
    private static Rect queryTarget(Context context, RemoteAnimationTarget target, Display display,
            ComponentName activity) {
        return SystemUiProxy.INSTANCE.get(context).getLunarisBarTarget(
                activity.getPackageName(), target.taskInfo.userId, display.getDisplayId(),
                display.getRotation());
    }

    public static float getWindowAlpha(float progress) {
        if (progress <= 0.84f) return 1f;
        if (progress >= 0.99f) return 0f;
        float p = (progress - 0.84f) / 0.15f;
        return (1f - p) * (1f - p);
    }

    public static float getCornerRadius(float startRadius, float endRadius, float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        float curved = 1f - (1f - p) * (1f - p);
        return startRadius + curved * (endRadius - startRadius);
    }
}
