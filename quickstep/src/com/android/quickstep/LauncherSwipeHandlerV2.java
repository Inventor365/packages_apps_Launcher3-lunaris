/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.quickstep;

import static com.android.app.animation.Interpolators.LINEAR;
import static com.android.launcher3.LauncherState.NORMAL;
import static com.android.launcher3.Utilities.mapBoundToRange;
import static com.android.launcher3.views.FloatingIconView.SHAPE_PROGRESS_DURATION;
import static com.android.quickstep.util.FloatingIconViewHelper.getFloatingIconView;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Size;
import android.view.RemoteAnimationTarget;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.app.animation.Interpolators;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.LauncherAnimUtils;
import com.android.launcher3.LauncherState;
import com.android.launcher3.anim.AnimatorPlaybackController;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.statehandlers.DesktopVisibilityController;
import com.android.launcher3.states.StateAnimationConfig;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.launcher3.util.InteractionBoost;
import com.android.launcher3.util.MSDLPlayerWrapper;
import com.android.launcher3.util.StableViewInfo;
import com.android.launcher3.views.ClipIconView;
import com.android.launcher3.views.FloatingIconView;
import com.android.launcher3.views.FloatingView;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.android.quickstep.util.ActiveGestureLog;
import com.android.quickstep.util.FolderCoverCloseAnimation;
import com.android.quickstep.orientation.RecentsPagedOrientationHandler;
import com.android.quickstep.util.LunarisBarAnimation;
import com.android.quickstep.util.NothingAppAnimation;
import com.android.quickstep.cos.CosAppAnimation;
import com.android.quickstep.cos.CosCloseAnimation;
import com.android.quickstep.cos.CosWorkspaceRevealAnim;
import com.android.quickstep.util.RectFSpringAnim;
import com.android.quickstep.util.TaskViewSimulator;
import com.android.quickstep.views.FloatingWidgetView;
import com.android.quickstep.views.RecentsView;
import com.android.quickstep.views.TaskView;
import com.android.systemui.shared.recents.model.Task;
import com.android.systemui.shared.system.InputConsumerController;
import com.android.systemui.shared.system.QuickStepContract;

import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * Temporary class to allow easier refactoring
 */
public class LauncherSwipeHandlerV2 extends AbsSwipeUpHandler<
        QuickstepLauncher, RecentsView<QuickstepLauncher, LauncherState>, LauncherState> {

    public LauncherSwipeHandlerV2(Context context, TaskAnimationManager taskAnimationManager,
            RecentsAnimationDeviceState deviceState, RotationTouchHelper rotationTouchHelper,
            GestureState gestureState, long touchTimeMs, boolean continuingLastGesture,
            InputConsumerController inputConsumer, MSDLPlayerWrapper msdlPlayerWrapper) {
        super(context, taskAnimationManager, deviceState, rotationTouchHelper, gestureState,
                touchTimeMs, continuingLastGesture, inputConsumer, msdlPlayerWrapper);
    }


    @Override
    protected HomeAnimationFactory createHomeAnimationFactory(
            List<IBinder> launchCookies,
            long duration,
            boolean isTargetTranslucent,
            boolean appCanEnterPip,
            RemoteAnimationTarget runningTaskTarget,
            @Nullable TaskView targetTaskView) {
        if (mContainer == null) {
            mStateCallback.addChangeListener(
                    STATE_LAUNCHER_PRESENT | STATE_HANDLER_INVALIDATED,
                    isPresent -> {
                        if (mRecentsView != null) {
                            mRecentsView.startHome();
                        }
                    });
            return new HomeAnimationFactory() {
                @Override
                public AnimatorPlaybackController createActivityAnimationToHome() {
                    return AnimatorPlaybackController.wrap(new AnimatorSet(), duration);
                }
            };
        }

        InteractionBoost.requestForAnimation(mContainer.getDragLayer());
        TaskView sourceTaskView = mRecentsView == null && targetTaskView == null
                ? null
                : targetTaskView == null
                        ? mRecentsView.getRunningTaskView()
                        : targetTaskView;
        final View workspaceView = findWorkspaceView(
                targetTaskView == null ? launchCookies : Collections.emptyList(),
                sourceTaskView);
        boolean canUseWorkspaceView = workspaceView != null
                && workspaceView.isAttachedToWindow()
                && workspaceView.getHeight() > 0
                && !DesktopVisibilityController.INSTANCE.get(mContainer)
                        .isInDesktopModeAndNotInOverview(mContainer.getDisplayId());

        mContainer.getRootView().setForceHideBackArrow(true);

        RectF islandTarget = !mHandOffAnimationToHome && !appCanEnterPip && !mIsSwipeForSplit
                && !mIsSwipingPipToHome && targetTaskView == null
                && mRemoteTargetHandles.length == 1
                && getOrientationHandler() == RecentsPagedOrientationHandler.PORTRAIT
                && !DesktopVisibilityController.INSTANCE.get(mContainer)
                        .isInDesktopModeAndNotInOverview(mContainer.getDisplayId())
                ? LunarisBarAnimation.getTarget(mContainer, runningTaskTarget) : null;
        if (islandTarget != null) {
            float startRadius = mRemoteTargetHandles[0].getTaskViewSimulator().getScaledCornerRadius();
            float endRadius = islandTarget.height() / 2f;
            return new LauncherHomeAnimationFactory() {
                @Override
                public RectF getWindowTargetRect() {
                    return islandTarget;
                }

                @Override
                public boolean isWidget() {
                    return true;
                }

                @Override
                public boolean shouldUseCosCloseAnimation() {
                    return true;
                }

                @Override
                public float getEndRadius(RectF cropRectF) {
                    return endRadius;
                }

                @Override
                protected float getWindowCornerRadius(float progress) {
                    return LunarisBarAnimation.getCornerRadius(startRadius, endRadius, progress);
                }

                @Override
                protected float getWindowAlpha(float progress) {
                    return LunarisBarAnimation.getWindowAlpha(progress);
                }
            };
        }

        if (mHandOffAnimationToHome || !canUseWorkspaceView || appCanEnterPip || mIsSwipeForSplit) {
            return new LauncherHomeAnimationFactory() {

                @Override
                protected float getWindowAlpha(float progress) {
                    return !CosAppAnimation.isEnabled(mContext) && targetTaskView == null
                            ? NothingAppAnimation.getFallbackWindowAlpha(progress)
                            : super.getWindowAlpha(progress);
                }

                @Nullable
                @Override
                public TaskView getTargetTaskView() {
                    return targetTaskView;
                }
            };
        }
        if (workspaceView instanceof LauncherAppWidgetHostView) {
            return createWidgetHomeAnimationFactory((LauncherAppWidgetHostView) workspaceView,
                    isTargetTranslucent, runningTaskTarget);
        }
        FolderCoverCloseAnimation cover = FolderCoverCloseAnimation.from(mContainer, workspaceView);
        if (cover != null) {
            return createFolderCoverHomeAnimationFactory(cover, targetTaskView, isTargetTranslucent);
        }
        return createIconHomeAnimationFactory(workspaceView, targetTaskView, isTargetTranslucent);
    }

    private HomeAnimationFactory createFolderCoverHomeAnimationFactory(
            FolderCoverCloseAnimation cover, @Nullable TaskView targetTaskView,
            boolean isTargetTranslucent) {
        float startRadius = QuickStepContract.getWindowCornerRadius(mContainer);
        return new TargetedHomeAnimationFactory() {
            @Override
            public RectF getWindowTargetRect() {
                return cover.bounds();
            }

            @Override
            public boolean shouldUseCosCloseAnimation() {
                return !isTargetTranslucent && targetTaskView == null && !mIsSwipingPipToHome
                        && mRemoteTargetHandles.length == 1;
            }

            @Override
            public boolean shouldCropWindowToTarget() {
                return true;
            }

            @Override
            public float getEndRadius(RectF cropRectF) {
                return cover.cornerRadius();
            }

            @Override
            protected float getWindowCornerRadius(float progress) {
                return cover.getWindowCornerRadius(startRadius, progress);
            }

            @Override
            protected float getWindowAlpha(float progress) {
                return cover.getWindowAlpha(progress);
            }

            @Nullable
            @Override
            public TaskView getTargetTaskView() {
                return targetTaskView;
            }
        };
    }

    private HomeAnimationFactory createIconHomeAnimationFactory(
            View workspaceView, @Nullable TaskView targetTaskView, boolean isTargetTranslucent) {
        RectF iconLocation = new RectF();
        final boolean isQsbTarget = mContainer.getHotseat() != null
                && mContainer.getHotseat().isQsbView(workspaceView);
        FloatingIconView floatingIconView = getFloatingIconView(mContainer, workspaceView, null,
                mContainer.getTaskbarInteractor() == null
                        ? null
                        : mContainer.getTaskbarInteractor().findMatchingAsyncView(workspaceView),
                !isQsbTarget /* hideOriginal */, iconLocation, false /* isOpening */);

        // We want the window alpha to be 0 once this threshold is met, so that the
        // FloatingIconView can be seen morphing into the icon shape.
        float windowAlphaThreshold = 1f - SHAPE_PROGRESS_DURATION;

        return new FloatingViewHomeAnimationFactory(floatingIconView) {
            @Nullable
            private RectF mTargetRect;

            @Nullable
            @Override
            protected View getViewIgnoredInWorkspaceRevealAnimation() {
                return workspaceView;
            }

            @Override
            public boolean isInHotseat() {
                return workspaceView.getTag() instanceof ItemInfo
                        && ((ItemInfo) workspaceView.getTag()).isInHotseat();
            }

            @NonNull
            @Override
            public RectF getWindowTargetRect() {
                if (mTargetRect == null) {
                    mTargetRect = new RectF(iconLocation);
                }
                return mTargetRect;
            }

            @Override
            public float getEndRadius(RectF cropRectF) {
                if (workspaceView instanceof BubbleTextView btv && btv.isMultiSpan()) {
                    float targetWidth = Math.max(1f, iconLocation.width());
                    return btv.getIconBackgroundCornerRadius()
                            * (cropRectF.width() / targetWidth);
                }
                if (mContainer != null && mContainer.getHotseat() != null
                        && mContainer.getHotseat().isQsbView(workspaceView)) {
                    return Math.min(cropRectF.width(), cropRectF.height()) / 2f;
                }
                return super.getEndRadius(cropRectF);
            }

            @Override
            public void setAnimation(RectFSpringAnim anim) {
                super.setAnimation(anim);
                mSiblingAnimation.addAnimatorListener(floatingIconView);
                if (mContainer != null && mContainer.getHotseat() != null
                        && mContainer.getHotseat().isQsbView(workspaceView)) {
                    final boolean[] squished = {false};
                    final Runnable playSquish = () -> {
                        if (squished[0]) return;
                        squished[0] = true;
                        if (mContainer != null && mContainer.getHotseat() != null) {
                            mContainer.getHotseat().playQsbSquishAnimation();
                        }
                    };
                    mSiblingAnimation.addOnUpdateListener((rect, progress) -> {
                        if (progress >= 0.9f) playSquish.run();
                    });
                    mSiblingAnimation.addAnimatorListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            playSquish.run();
                        }
                    });
                }
                floatingIconView.setAllowParallelAnimation(anim.isCos()
                        || (anim.isNothing() && !CosAppAnimation.isEnabled(mContainer)));
                floatingIconView.setOnTargetChangeListener(
                        mSiblingAnimation::onTargetPositionChanged);
                floatingIconView.setFastFinishRunnable(mSiblingAnimation::end);
            }

            @Override
            public boolean isQsb() {
                return mContainer != null && mContainer.getHotseat() != null
                        && mContainer.getHotseat().isQsbView(workspaceView);
            }

            @Override
            public boolean shouldUseCosCloseAnimation() {
                return !isQsb() && isAnimatingIntoIcon() && !isTargetTranslucent
                        && targetTaskView == null && !mIsSwipeForSplit && !mIsSwipingPipToHome
                        && mRemoteTargetHandles.length == 1;
            }

            @Override
            protected float getWindowAlpha(float progress) {
                if (mSiblingAnimation != null && mSiblingAnimation.isCos()) {
                    return 1f - mSiblingAnimation.getCosFadeProgress();
                }
                if (mSiblingAnimation != null && mSiblingAnimation.isNothing() && isQsb()) {
                    float t = Math.max(0f, Math.min(1f, (progress - 0.3f) / 0.65f));
                    return 1f - t * t * (3f - 2f * t);
                }
                return mSiblingAnimation != null && mSiblingAnimation.isNothing()
                        ? NothingAppAnimation.getWindowAlpha(progress, false)
                        : super.getWindowAlpha(progress);
            }

            @Override
            public void update(
                    RectF currentRect,
                    float progress,
                    float radius,
                    int overlayAlpha) {
                // We want the icon alpha to be 1 once this threshold is met, so that it can be
                // seen morphing into the icon shape. But before the threshold, we want to limit
                // the alpha to reduce the blur effect behind the window.
                boolean useNothingAnimation = mSiblingAnimation != null
                        && mSiblingAnimation.isNothing();
                boolean cos = mSiblingAnimation != null && mSiblingAnimation.isCos();
                float iconAlpha = cos ? mSiblingAnimation.getCosFadeProgress() : useNothingAnimation
                        ? NothingAppAnimation.getIconAlpha(progress)
                        : Interpolators.clampToProgress(progress, 0f, windowAlphaThreshold);
                float shapeProgressStart = cos ? 0f : useNothingAnimation
                        ? (isQsb() ? 0.5f : NothingAppAnimation.SHAPE_PROGRESS_START)
                        : windowAlphaThreshold;
                floatingIconView.update(iconAlpha, currentRect, progress, shapeProgressStart,
                        radius, false, overlayAlpha);
            }

            @Override
            public void onReverseToApp() {
                floatingIconView.setAnimationReversed();
            }

            @Override
            public boolean isAnimationReady() {
                return floatingIconView.isLaidOut();
            }

            @Override
            public void setTaskViewArtist(ClipIconView.TaskViewArtist taskViewArtist) {
                super.setTaskViewArtist(taskViewArtist);
                floatingIconView.setOverlayArtist(taskViewArtist);
            }

            @Override
            public boolean isAnimatingIntoIcon() {
                return true;
            }

            @Nullable
            @Override
            public TaskView getTargetTaskView() {
                return targetTaskView;
            }
        };
    }

    private HomeAnimationFactory createWidgetHomeAnimationFactory(
            LauncherAppWidgetHostView hostView, boolean isTargetTranslucent,
            RemoteAnimationTarget runningTaskTarget) {
        final float floatingWidgetAlpha = isTargetTranslucent ? 0 : 1;
        RectF backgroundLocation = new RectF();
        Rect crop = new Rect();
        // We can assume there is only one remote target here because staged split never animates
        // into the app icon, only into the homescreen
        RemoteTargetGluer.RemoteTargetHandle remoteTargetHandle = mRemoteTargetHandles[0];
        TaskViewSimulator tvs = remoteTargetHandle.getTaskViewSimulator();
        // This is to set up the inverse matrix in the simulator
        tvs.apply(remoteTargetHandle.getTransformParams());
        tvs.getCurrentCropRect().roundOut(crop);
        Size windowSize = new Size(crop.width(), crop.height());
        int fallbackBackgroundColor =
                FloatingWidgetView.getDefaultBackgroundColor(mContext, runningTaskTarget);
        FloatingWidgetView floatingWidgetView = FloatingWidgetView.getFloatingWidgetView(mContainer,
                hostView, backgroundLocation, windowSize, tvs.getScaledCornerRadius(),
                isTargetTranslucent, fallbackBackgroundColor);

        RectF startRect = new RectF(tvs.getCurrentRect());
        final Function<RectF, Float> posProvider =
                LauncherAnimUtils.getPosProviderForRect(startRect, backgroundLocation);
        final float startPos = posProvider.apply(startRect);
        final float totalDiff = Math.abs(posProvider.apply(backgroundLocation) - startPos);

        return new FloatingViewHomeAnimationFactory(floatingWidgetView) {
            private float mWidgetAlphaLowerBound = 1f;
            private boolean mThresholdCaptured;

            @Nullable
            private RectF mTargetRect;

            @Override
            @Nullable
            protected View getViewIgnoredInWorkspaceRevealAnimation() {
                return hostView;
            }

            @Override
            public RectF getWindowTargetRect() {
                if (mTargetRect == null) {
                    mTargetRect = new RectF(backgroundLocation);
                }
                return mTargetRect;
            }

            @Override
            public float getEndRadius(RectF cropRectF) {
                return floatingWidgetView.getInitialCornerRadius();
            }

            @Override
            public void setAnimation(RectFSpringAnim anim) {
                super.setAnimation(anim);
                mSiblingAnimation.addAnimatorListener(floatingWidgetView);
                floatingWidgetView.setOnTargetChangeListener(
                        mSiblingAnimation::onTargetPositionChanged);
                floatingWidgetView.setFastFinishRunnable(mSiblingAnimation::end);
            }

            @Override
            public void update(RectF currentRect, float progress, float radius, int overlayAlpha) {
                super.update(currentRect, progress, radius, overlayAlpha);
                if (mSiblingAnimation != null && mSiblingAnimation.isNothing()) {
                    float foreground = mapBoundToRange(progress, 0.8f, 1f, 0f, 1f, LINEAR);
                    floatingWidgetView.update(currentRect, floatingWidgetAlpha,
                            foreground, 1f - foreground, 1f - progress);
                    return;
                }
                float currentPosProgress = totalDiff > 0f
                        ? Math.abs(posProvider.apply(currentRect) - startPos) / totalDiff : 1f;
                if (!mThresholdCaptured && progress >= 0.99f) {
                    mWidgetAlphaLowerBound = currentPosProgress;
                    mThresholdCaptured = true;
                }
                floatingWidgetView.update(currentPosProgress, mWidgetAlphaLowerBound,
                        currentRect, floatingWidgetAlpha, 1 - progress);
            }

            @Override
            public boolean isWidget() {
                return true;
            }

            @Override
            protected float getWindowAlpha(float progress) {
                if (mSiblingAnimation != null && mSiblingAnimation.isNothing()) {
                    return NothingAppAnimation.getWindowAlpha(progress, false);
                }
                return 1 - mapBoundToRange(progress, 0, 0.5f, 0, 1, LINEAR);
            }

            @Override
            protected float getWindowCornerRadius(float progress) {
                return floatingWidgetView.getOutlineRadius();
            }
        };
    }

    /**
     * Returns the associated view on the workspace matching one of the launch cookies, or the app
     * associated with the running task.
     */
    @Nullable
    private View findWorkspaceView(List<IBinder> launchCookies, TaskView sourceTaskView) {
        if (mIsSwipingPipToHome) {
            // Disable if swiping to PIP
            return null;
        }
        Task firstTask;
        if (sourceTaskView == null || ((firstTask = sourceTaskView.getFirstTask()) == null)
                || firstTask.key.getComponent() == null) {
            // Disable if it's an invalid task
            return null;
        }

        return mContainer.getFirstHomeElementForAppClose(
                StableViewInfo.fromLaunchCookies(launchCookies),
                sourceTaskView.getFirstTask().key.getComponent().getPackageName(),
                UserHandle.of(sourceTaskView.getFirstTask().key.userId));
    }

    @Override
    protected void finishRecentsControllerToHome(Runnable callback) {
        if (mRecentsView != null) {
            mRecentsView.cleanupRemoteTargets();
        }
        mRecentsAnimationController.finish(
                /* toHome= */true,
                callback,
                /* sendUserLeaveHint= */ true,
                /* reason= */ new ActiveGestureLog.CompoundString(
                        "LauncherSwipeHandlerV2.finishRecentsControllerToHome"));
    }

    private abstract class TargetedHomeAnimationFactory extends LauncherHomeAnimationFactory {
        @Nullable
        protected RectFSpringAnim mSiblingAnimation;

        @Override
        public void setAnimation(RectFSpringAnim anim) {
            super.setAnimation(anim);
            mSiblingAnimation = anim;
        }
        @Override
        protected void playScalingRevealAnimation() {
            if (mContainer != null) {
                if (CosAppAnimation.isEnabled(mContainer)) {
                    new CosWorkspaceRevealAnim(mContainer, mSiblingAnimation,
                            getWindowTargetRect(), true, true).start();
                    return;
                }
                mContainer.getAppTransitionManager().getNothingWorkspaceAnimation().reveal(
                        mSiblingAnimation, getWindowTargetRect(), true, true);
            }
        }
    }

    private class FloatingViewHomeAnimationFactory extends TargetedHomeAnimationFactory {
        private final FloatingView mFloatingView;

        FloatingViewHomeAnimationFactory(FloatingView floatingView) {
            mFloatingView = floatingView;
        }

        @Override
        public void onCancel() {
            mFloatingView.fastFinish();
        }
    }

    private class LauncherHomeAnimationFactory extends HomeAnimationFactory {

        @Override
        public void setAnimation(RectFSpringAnim anim) {
            super.setAnimation(anim);
            if (CosAppAnimation.isEnabled(mContainer)) {
                anim.addAnimatorListener(new CosCloseAnimation(mContainer, anim::end));
            } else {
                mContainer.getAppTransitionManager().getNothingWorkspaceAnimation()
                        .trackClosingAnimation(anim);
            }
        }

        /**
         * Returns a view which should be excluded from the Workspace animation, or null if there
         * is no view to exclude.
         */
        @Nullable
        protected View getViewIgnoredInWorkspaceRevealAnimation() {
            return null;
        }

        @NonNull
        @Override
        public AnimatorPlaybackController createActivityAnimationToHome() {
            // Return an empty APC here since we have an non-user controlled animation
            // to home.
            long accuracy = 2 * Math.max(mDp.getDeviceProperties().getWidthPx(), mDp.getDeviceProperties().getHeightPx());
            return mContainer.getStateManager().createAnimationToNewWorkspace(
                    NORMAL, accuracy, StateAnimationConfig.SKIP_ALL_ANIMATIONS);
        }

        @Override
        public void playAtomicAnimation(float velocity) {
            playScalingRevealAnimation();
        }

        /**
         * Extracted in a different method so subclasses that have a custom window animation with a
         * target (icons, widgets) can pass the optional parameters.
         */
        protected void playScalingRevealAnimation() {
            if (mContainer != null) {
                if (CosAppAnimation.isEnabled(mContainer)) {
                    new CosWorkspaceRevealAnim(mContainer, null, null, true, true).start();
                    return;
                }
                mContainer.getAppTransitionManager().getNothingWorkspaceAnimation().reveal(
                        null, null, true, true);
            }
        }
    }
}
