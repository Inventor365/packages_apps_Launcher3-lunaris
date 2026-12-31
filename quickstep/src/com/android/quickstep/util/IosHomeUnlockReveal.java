/*
 * Copyright (C) 2026 Lunaris AOSP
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

import static com.android.launcher3.LauncherState.NORMAL;
import static com.android.launcher3.util.MultiTranslateDelegate.INDEX_WORKSPACE_UNLOCK_ANIM;

import android.util.ArrayMap;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Hotseat;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.Reorderable;
import com.android.launcher3.ShortcutAndWidgetContainer;
import com.android.launcher3.Utilities;
import com.android.launcher3.Workspace;
import com.android.launcher3.util.MultiPropertyFactory.MultiProperty;
import com.android.launcher3.util.MultiTranslateDelegate;
import com.android.launcher3.widget.NavigableAppWidgetHostView;
import com.android.launcher3.widget.WidgetStackView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.function.Consumer;

public final class IosHomeUnlockReveal
        implements WorkspaceUnlockAnimation, ViewTreeObserver.OnPreDrawListener {
    private static final long DEFAULT_DURATION_MS = 633L;
    private static final long MIN_DURATION_MS = 900L;
    private static final float ALPHA_DURATION_FRACTION = 0.25f;
    private static final float SCALE_GAIN = 0.6f;
    private static final float TRANSLATION_FACTOR = 0.6f;
    private static final float HORIZONTAL_FACTOR = 1.2f;
    private static final float HORIZONTAL_PUSH_RATIO = 0.3f;
    private static final float EDGE_STAGGER_SPAN = 0.45f;
    private static final float ROW_STAGGER = 0.05f;
    private static final float MAX_ROW_SPAN = 0.25f;
    private static final float MIN_SPEED = 0.5f;
    private static final float MAX_SPEED = 2.0f;
    private static final float MIN_INTENSITY = 0.2f;
    private static final float MAX_INTENSITY = 2.0f;
    private static final float ICON_LANDING_FRACTION = 0.654f;
    private static final PathInterpolator ICON_INTERPOLATOR =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    private final Launcher mLauncher;
    private final ArrayMap<View, ViewState> mViews = new ArrayMap<>();
    private final ArrayMap<ViewGroup, ClippingState> mClipping = new ArrayMap<>();
    private final ArrayList<CellLayout> mPages = new ArrayList<>();
    private final float[] mTempPos = new float[2];
    private ViewTreeObserver mObserver;
    private float mUnlockAmount = 1f;
    private float mSpeedMultiplier = 1f;
    private float mIntensityMultiplier = 1f;
    private float mMaxStagger;
    private int mPage;
    private boolean mTimelineFrozen;
    private boolean mFinished;

    private MultiProperty mHotseatIconsAlpha;
    private float mOriginalHotseatIconsAlpha = 1f;
    private float mDockBgStart;
    private float mDockBgAlphaEnd;
    private boolean mHasDockBg;

    private View mIndicator;
    private LayoutState mIndicatorLayout;
    private float mOriginalIndicatorAlpha = 1f;
    private float mIndicatorStart;
    private float mIndicatorAlphaEnd;

    private boolean mHasNewViews;
    private int mVisiblePageCount;
    private final Consumer<View> mCollectPageConsumer = page -> mPages.add((CellLayout) page);
    private final Consumer<View> mCheckPageConsumer = pageView -> {
        if (mHasNewViews || !(pageView instanceof CellLayout page)) return;
        mVisiblePageCount++;
        if (!mPages.contains(page)) {
            mHasNewViews = true;
            return;
        }
        ShortcutAndWidgetContainer container = page.getShortcutsAndWidgets();
        for (int i = 0; i < container.getChildCount(); i++) {
            if (canAdd(container.getChildAt(i), mViews)) {
                mHasNewViews = true;
                return;
            }
        }
    };

    public IosHomeUnlockReveal(Launcher launcher) {
        mLauncher = launcher;
    }

    @Override
    public boolean prepareForUnlock() {
        reset();
        if (!canAnimate() || !mLauncher.getDragLayer().isLaidOut()
                || !mLauncher.getDragLayer().isAttachedToWindow()) {
            return false;
        }
        mSpeedMultiplier = Utilities.boundToRange(
                LauncherPrefs.WORKSPACE_UNLOCK_ANIMATION_SPEED.get(mLauncher) / 100f,
                MIN_SPEED, MAX_SPEED);
        mIntensityMultiplier = Utilities.boundToRange(
                LauncherPrefs.WORKSPACE_UNLOCK_ANIMATION_INTENSITY.get(mLauncher) / 100f,
                MIN_INTENSITY, MAX_INTENSITY);
        mPage = mLauncher.getWorkspace().getNextPage();
        mUnlockAmount = 0f;
        if (!collectViews()) {
            reset();
            return false;
        }
        mObserver = mLauncher.getDragLayer().getViewTreeObserver();
        mObserver.addOnPreDrawListener(this);
        setUnlockAmount(0f);
        return isPrepared();
    }

    private boolean canAnimate() {
        return mLauncher.getStateManager().isInStableState(NORMAL)
                && !mLauncher.isWorkspaceLoading()
                && !mLauncher.getStateManager().isInTransition()
                && !mLauncher.isTouchInProgress()
                && !mLauncher.getDragController().isDragging()
                && !mLauncher.getWorkspace().isPageInTransition()
                && !mLauncher.getWorkspace().isOverlayShown()
                && AbstractFloatingView.getTopOpenView(mLauncher) == null;
    }

    private boolean collectViews() {
        Workspace<?> workspace = mLauncher.getWorkspace();
        disableClipping(mLauncher.getDragLayer());
        disableClipping(workspace);
        mPages.clear();
        workspace.forEachVisiblePage(mCollectPageConsumer);
        if (mPages.isEmpty()) {
            return false;
        }
        mPages.sort(Comparator.comparingInt(View::getLeft));

        ArrayList<Candidate> candidates = new ArrayList<>();
        ArrayMap<View, Boolean> seen = new ArrayMap<>();

        float pivotX = 0f;
        float pivotY = 0f;
        for (int p = 0; p < mPages.size(); p++) {
            CellLayout page = mPages.get(p);
            ShortcutAndWidgetContainer container = page.getShortcutsAndWidgets();
            disableClipping(page);
            disableClipping(container);
            getPosition(container, container.getWidth() / 2f, container.getHeight() / 2f);
            pivotX += mTempPos[0];
            pivotY += mTempPos[1];
            for (int i = 0; i < container.getChildCount(); i++) {
                View view = container.getChildAt(i);
                if (canAdd(view, seen)) {
                    seen.put(view, Boolean.TRUE);
                    candidates.add(new Candidate(view, null, false));
                }
            }
        }
        pivotX /= mPages.size();
        pivotY /= mPages.size();

        Hotseat hotseat = mLauncher.getHotseat();
        boolean hasDockChildren = false;
        if (hotseat != null && hotseat.getVisibility() == View.VISIBLE
                && hotseat.getAlpha() > 0f) {
            disableClipping(hotseat);
            ShortcutAndWidgetContainer hotseatContainer = hotseat.getShortcutsAndWidgets();
            if (hotseatContainer != null
                    && hotseatContainer.getVisibility() == View.VISIBLE
                    && hotseatContainer.getAlpha() > 0f) {
                disableClipping(hotseatContainer);
                for (int i = 0; i < hotseatContainer.getChildCount(); i++) {
                    View view = hotseatContainer.getChildAt(i);
                    if (canAdd(view, seen)) {
                        seen.put(view, Boolean.TRUE);
                        candidates.add(new Candidate(view, null, true));
                        hasDockChildren = true;
                    }
                }
            }
            View qsb = hotseat.getQsb();
            if (canAdd(qsb, seen)) {
                seen.put(qsb, Boolean.TRUE);
                candidates.add(new Candidate(
                        qsb, hotseat.getQsbAlpha(Hotseat.ALPHA_CHANNEL_WORKSPACE_UNLOCK), false));
            }
            View musicChip = hotseat.getMusicChip();
            if (canAdd(musicChip, seen)) {
                seen.put(musicChip, Boolean.TRUE);
                candidates.add(new Candidate(
                        musicChip, hotseat.getMusicChipAlpha(Hotseat.ALPHA_CHANNEL_WORKSPACE_UNLOCK),
                        false));
            }
        }

        if (candidates.isEmpty()) {
            return false;
        }

        float minHeight = Float.MAX_VALUE;
        float maxDx = 1f;
        ArrayList<Float> sortedYs = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            getPosition(candidate.view, candidate.view.getPivotX(), candidate.view.getPivotY());
            candidate.dx = mTempPos[0] - pivotX;
            candidate.dy = mTempPos[1] - pivotY;
            minHeight = Math.min(minHeight, candidate.view.getHeight());
            maxDx = Math.max(maxDx, Math.abs(candidate.dx));
            sortedYs.add(candidate.dy);
        }

        float rowTolerance = Math.max(1f, minHeight / 2f);
        Collections.sort(sortedYs);
        ArrayList<Float> rowStarts = new ArrayList<>();
        for (int i = 0; i < sortedYs.size(); i++) {
            float y = sortedYs.get(i);
            if (rowStarts.isEmpty() || y - rowStarts.get(rowStarts.size() - 1) > rowTolerance) {
                rowStarts.add(y);
            }
        }
        float rowStep = rowStarts.size() > 1
                ? Math.min(ROW_STAGGER, MAX_ROW_SPAN / (rowStarts.size() - 1)) : 0f;

        float intensity = mIntensityMultiplier;
        float startScale = 1f + SCALE_GAIN * intensity;
        float horizontalPush = workspace.getWidth() * HORIZONTAL_PUSH_RATIO;

        mMaxStagger = 0f;
        float minDockStagger = Float.MAX_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            int row = 0;
            for (int r = rowStarts.size() - 1; r >= 0; r--) {
                if (candidate.dy >= rowStarts.get(r) - rowTolerance) {
                    row = r;
                    break;
                }
            }
            float edge = Math.abs(candidate.dx) / maxDx;
            float offsetX = (candidate.dx * HORIZONTAL_FACTOR
                    + Math.signum(candidate.dx) * horizontalPush * edge) * intensity;
            float offsetY = candidate.dy * TRANSLATION_FACTOR * intensity;
            float stagger = edge * EDGE_STAGGER_SPAN + row * rowStep;
            mMaxStagger = Math.max(mMaxStagger, stagger);
            if (candidate.isDockChild) {
                minDockStagger = Math.min(minDockStagger, stagger);
            }
            mViews.put(candidate.view, new ViewState(
                    candidate.view, candidate.alphaChannel, candidate.isDockChild,
                    stagger, offsetX, offsetY, startScale));
        }

        if (hasDockChildren && hotseat != null && LauncherPrefs.SHOW_HOTSEAT_BG.get(mLauncher)) {
            mHasDockBg = true;
            mDockBgStart = minDockStagger;
            mDockBgAlphaEnd = mDockBgStart + (1f - mDockBgStart) * ALPHA_DURATION_FRACTION;
            mHotseatIconsAlpha = hotseat.getIconsAlpha(Hotseat.ALPHA_CHANNEL_WORKSPACE_UNLOCK);
            mOriginalHotseatIconsAlpha = mHotseatIconsAlpha.getValue();
        } else {
            mHasDockBg = false;
            mHotseatIconsAlpha = null;
        }

        View indicator = mLauncher.findViewById(R.id.page_indicator_container);
        if (indicator == null) {
            indicator = workspace.getPageIndicator();
        }
        if (canAdd(indicator, seen)) {
            mIndicator = indicator;
            mIndicatorLayout = new LayoutState(indicator);
            mOriginalIndicatorAlpha = indicator.getAlpha();
            mIndicatorStart = hasDockChildren ? minDockStagger : 0.25f;
            mIndicatorAlphaEnd = mIndicatorStart
                    + (1f - mIndicatorStart) * ALPHA_DURATION_FRACTION;
        } else {
            mIndicator = null;
            mIndicatorLayout = null;
        }

        return true;
    }

    private boolean hasUncollectedViews() {
        Workspace<?> workspace = mLauncher.getWorkspace();
        mHasNewViews = false;
        mVisiblePageCount = 0;
        workspace.forEachVisiblePage(mCheckPageConsumer);
        if (mHasNewViews || mVisiblePageCount != mPages.size()) {
            return true;
        }
        Hotseat hotseat = mLauncher.getHotseat();
        if (hotseat != null && hotseat.getVisibility() == View.VISIBLE
                && hotseat.getAlpha() > 0f) {
            ShortcutAndWidgetContainer hotseatContainer = hotseat.getShortcutsAndWidgets();
            if (hotseatContainer != null
                    && hotseatContainer.getVisibility() == View.VISIBLE
                    && (mHasDockBg || hotseatContainer.getAlpha() > 0f)) {
                for (int i = 0; i < hotseatContainer.getChildCount(); i++) {
                    if (canAdd(hotseatContainer.getChildAt(i), mViews)) {
                        return true;
                    }
                }
            }
            if (canAdd(hotseat.getQsb(), mViews)) {
                return true;
            }
        }
        return false;
    }

    private boolean canAdd(View view, ArrayMap<View, ?> existing) {
        return view != null && !existing.containsKey(view)
                && view.getVisibility() == View.VISIBLE
                && view.isLaidOut() && view.isAttachedToWindow()
                && view.getWidth() > 0 && view.getHeight() > 0
                && view.getAlpha() > 0f && view.getScaleX() > 0f && view.getScaleY() > 0f;
    }

    private void getPosition(View view, float x, float y) {
        mTempPos[0] = x;
        mTempPos[1] = y;
        Utilities.getDescendantCoordRelativeToAncestor(
                view, mLauncher.getDragLayer(), mTempPos, false);
    }

    private void disableClipping(ViewGroup view) {
        if (!mClipping.containsKey(view)) {
            mClipping.put(view, new ClippingState(view));
            view.setClipChildren(false);
            view.setClipToPadding(false);
        }
    }

    private void restoreViewsOnly() {
        for (int i = 0; i < mViews.size(); i++) {
            mViews.valueAt(i).restore();
        }
        mViews.clear();
        if (mHotseatIconsAlpha != null) {
            mHotseatIconsAlpha.setValue(mOriginalHotseatIconsAlpha);
            mHotseatIconsAlpha = null;
        }
        mHasDockBg = false;
        if (mIndicator != null) {
            mIndicator.setAlpha(mOriginalIndicatorAlpha);
            mIndicator = null;
            mIndicatorLayout = null;
        }
    }

    @Override
    public boolean onPreDraw() {
        if (mObserver == null) return true;
        if (!isSceneValid()) {
            reset();
            return true;
        }
        if (mTimelineFrozen) return true;
        if (hasUncollectedViews()) {
            restoreViewsOnly();
            if (!collectViews()) {
                reset();
                return true;
            }
            setUnlockAmount(mUnlockAmount);
        }
        return true;
    }

    private boolean isSceneValid() {
        if (!canAnimate() || mPage != mLauncher.getWorkspace().getNextPage()) {
            return false;
        }
        for (int i = 0; i < mViews.size(); i++) {
            if (mViews.valueAt(i).hasLayoutChanged()) return false;
        }
        if (mIndicatorLayout != null && mIndicatorLayout.hasChanged()) {
            return false;
        }
        for (int i = 0; i < mClipping.size(); i++) {
            if (mClipping.valueAt(i).hasChanged()) return false;
        }
        return true;
    }

    @Override
    public boolean finishPreparation() {
        if (mObserver == null) return false;
        if (!isSceneValid()) {
            reset();
            return false;
        }
        if (hasUncollectedViews()) {
            if (mTimelineFrozen) {
                reset();
                return false;
            }
            restoreViewsOnly();
            if (!collectViews()) {
                reset();
                return false;
            }
            setUnlockAmount(mUnlockAmount);
        }
        mTimelineFrozen = true;
        return true;
    }

    @Override
    public long getDuration(long requestedDuration) {
        long base = Math.max(
                requestedDuration > 0 ? requestedDuration : DEFAULT_DURATION_MS,
                MIN_DURATION_MS);
        return Math.max(1L, Math.round(base / mSpeedMultiplier));
    }

    @Override
    public long getClockDuration(long requestedDuration) {
        float landing = mMaxStagger + (1f - mMaxStagger) * ICON_LANDING_FRACTION;
        return Math.max(1L, Math.round(
                getDuration(requestedDuration) * landing / CLOCK_LANDING_FRACTION));
    }

    @Override
    public boolean isPrepared() {
        return mObserver != null;
    }

    @Override
    public float getUnlockAmount() {
        return mUnlockAmount;
    }

    @Override
    public boolean isFinished() {
        return mFinished;
    }

    @Override
    public void setUnlockAmount(float amount) {
        if (mObserver == null || !Float.isFinite(amount)) return;
        if (!isSceneValid()) {
            reset();
            return;
        }
        mUnlockAmount = Utilities.boundToRange(amount, 0f, 1f);
        boolean finished = mUnlockAmount >= 1f;
        mFinished = finished;

        float dockBgAlpha = 1f;
        if (mHasDockBg && mHotseatIconsAlpha != null) {
            dockBgAlpha = finished ? 1f : clampTo(mUnlockAmount, mDockBgStart, mDockBgAlphaEnd);
            mHotseatIconsAlpha.setValue(mOriginalHotseatIconsAlpha * dockBgAlpha);
        }

        if (mIndicator != null) {
            float indicatorAlpha = finished
                    ? 1f : clampTo(mUnlockAmount, mIndicatorStart, mIndicatorAlphaEnd);
            mIndicator.setAlpha(mOriginalIndicatorAlpha * indicatorAlpha);
        }

        for (int i = 0; i < mViews.size(); i++) {
            mViews.valueAt(i).apply(mUnlockAmount, finished, mHasDockBg, dockBgAlpha);
        }
        if (mHasDockBg && mLauncher.getHotseat() != null) {
            mLauncher.getHotseat().invalidate();
        }
    }

    @Override
    public void reset() {
        if (mObserver != null) {
            ViewTreeObserver observer = mObserver.isAlive()
                    ? mObserver : mLauncher.getDragLayer().getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(this);
            }
        }
        mObserver = null;
        restoreViewsOnly();
        mPages.clear();
        for (int i = 0; i < mClipping.size(); i++) {
            mClipping.valueAt(i).restore();
        }
        mClipping.clear();
        mUnlockAmount = 1f;
        mTimelineFrozen = false;
        mFinished = false;
        if (mLauncher.getHotseat() != null) {
            mLauncher.getHotseat().postInvalidate();
        }
    }

    private static float clampTo(float value, float low, float high) {
        if (value <= low) return 0f;
        if (value >= high || high <= low) return 1f;
        return (value - low) / (high - low);
    }

    private static final class Candidate {
        final View view;
        final MultiProperty alphaChannel;
        final boolean isDockChild;
        float dx;
        float dy;

        Candidate(View view, MultiProperty alphaChannel, boolean isDockChild) {
            this.view = view;
            this.alphaChannel = alphaChannel;
            this.isDockChild = isDockChild;
        }
    }

    private static class LayoutState {
        private final View mView;
        private final ViewParent mParent;
        private final int mLeft;
        private final int mTop;
        private final int mWidth;
        private final int mHeight;

        LayoutState(View view) {
            mView = view;
            mParent = view.getParent();
            mLeft = view.getLeft();
            mTop = view.getTop();
            mWidth = view.getWidth();
            mHeight = view.getHeight();
        }

        boolean hasChanged() {
            return !mView.isAttachedToWindow() || mView.getParent() != mParent
                    || mView.getLeft() != mLeft || mView.getTop() != mTop
                    || mView.getWidth() != mWidth || mView.getHeight() != mHeight;
        }
    }

    private static final class ClippingState extends LayoutState {
        private final ViewGroup mView;
        private final boolean mClipChildren;
        private final boolean mClipToPadding;

        ClippingState(ViewGroup view) {
            super(view);
            mView = view;
            mClipChildren = view.getClipChildren();
            mClipToPadding = view.getClipToPadding();
        }

        void restore() {
            mView.setClipChildren(mClipChildren);
            mView.setClipToPadding(mClipToPadding);
        }
    }

    private static final class ViewState {
        private final View mView;
        private final MultiProperty mAlphaChannel;
        private final MultiTranslateDelegate mTranslateDelegate;
        private final boolean mIsDockChild;
        private final float mAlpha;
        private final float mScaleX;
        private final float mScaleY;
        private final float mTranslationX;
        private final float mTranslationY;
        private final float mWidgetScale;
        private final float mStagger;
        private final float mAlphaEnd;
        private final float mOffsetX;
        private final float mOffsetY;
        private final float mStartScale;
        private final LayoutState mLayout;
        private final boolean mPromotedHardwareLayer;
        private boolean mAtZero;
        private float mLastFit = 1f;

        ViewState(View view, MultiProperty alphaChannel, boolean isDockChild,
                float stagger, float offsetX, float offsetY, float startScale) {
            mView = view;
            mAlphaChannel = alphaChannel;
            mIsDockChild = isDockChild;
            mAlpha = alphaChannel == null ? view.getAlpha() : alphaChannel.getValue();
            mScaleX = view.getScaleX();
            mScaleY = view.getScaleY();
            mWidgetScale = readWidgetScale(view);
            mTranslateDelegate = view instanceof Reorderable reorderable
                    ? reorderable.getTranslateDelegate() : null;
            mTranslationX = mTranslateDelegate == null ? view.getTranslationX()
                    : mTranslateDelegate.getTranslationX(INDEX_WORKSPACE_UNLOCK_ANIM).getValue();
            mTranslationY = mTranslateDelegate == null ? view.getTranslationY()
                    : mTranslateDelegate.getTranslationY(INDEX_WORKSPACE_UNLOCK_ANIM).getValue();
            mStagger = stagger;
            mAlphaEnd = stagger + (1f - stagger) * ALPHA_DURATION_FRACTION;
            mOffsetX = offsetX;
            mOffsetY = offsetY;
            mStartScale = startScale;
            mLayout = new LayoutState(view);
            mPromotedHardwareLayer = alphaChannel == null && view.isHardwareAccelerated()
                    && view.getLayerType() == View.LAYER_TYPE_NONE;
            if (mPromotedHardwareLayer) {
                view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            }
        }

        boolean hasLayoutChanged() {
            return mLayout.hasChanged();
        }

        void apply(float fraction, boolean finished, boolean hasDockBg, float dockBgAlpha) {
            float fit = getWidgetScaleRatio();
            if (!finished && fraction <= mStagger) {
                if (mAtZero && fit == mLastFit) {
                    return;
                }
                mAtZero = true;
                mLastFit = fit;
                setAlpha(0f);
                mView.setScaleX(mScaleX * fit * mStartScale);
                mView.setScaleY(mScaleY * fit * mStartScale);
                setTranslation(mOffsetX, mOffsetY);
                return;
            }
            mAtZero = false;
            mLastFit = fit;
            float progress = finished
                    ? 1f : ICON_INTERPOLATOR.getInterpolation(clampTo(fraction, mStagger, 1f));
            float alphaProgress = finished ? 1f : clampTo(fraction, mStagger, mAlphaEnd);
            float remaining = 1f - progress;
            float scale = mStartScale + (1f - mStartScale) * progress;

            if (mIsDockChild && hasDockBg) {
                float localAlpha = dockBgAlpha > 0f
                        ? Utilities.boundToRange(alphaProgress / dockBgAlpha, 0f, 1f) : 0f;
                setAlpha(localAlpha);
            } else {
                setAlpha(alphaProgress);
            }
            mView.setScaleX(mScaleX * fit * scale);
            mView.setScaleY(mScaleY * fit * scale);
            setTranslation(mOffsetX * remaining, mOffsetY * remaining);
        }

        private static float readWidgetScale(View view) {
            if (view instanceof NavigableAppWidgetHostView widget) {
                return widget.getScaleToFit();
            }
            if (view instanceof WidgetStackView stack) {
                return stack.getScaleToFit();
            }
            return 1f;
        }

        private float getWidgetScaleRatio() {
            return mWidgetScale > 0f ? readWidgetScale(mView) / mWidgetScale : 1f;
        }

        private void setAlpha(float alpha) {
            float value = mAlpha * Utilities.boundToRange(alpha, 0f, 1f);
            if (mAlphaChannel == null) {
                mView.setAlpha(value);
            } else {
                mAlphaChannel.setValue(value);
            }
        }

        private void setTranslation(float x, float y) {
            if (mTranslateDelegate != null) {
                mTranslateDelegate.setTranslation(
                        INDEX_WORKSPACE_UNLOCK_ANIM, mTranslationX + x, mTranslationY + y);
            } else {
                mView.setTranslationX(mTranslationX + x);
                mView.setTranslationY(mTranslationY + y);
            }
        }

        void restore() {
            mAtZero = false;
            setAlpha(1f);
            float fit = getWidgetScaleRatio();
            mView.setScaleX(mScaleX * fit);
            mView.setScaleY(mScaleY * fit);
            setTranslation(0f, 0f);
            if (mPromotedHardwareLayer && mView.getLayerType() == View.LAYER_TYPE_HARDWARE) {
                mView.setLayerType(View.LAYER_TYPE_NONE, null);
            }
            if (mView instanceof NavigableAppWidgetHostView || mView instanceof WidgetStackView) {
                mView.postInvalidate();
            }
        }
    }
}
