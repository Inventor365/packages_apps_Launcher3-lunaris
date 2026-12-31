/*
 * Copyright (C) 2011 The Android Open Source Project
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

package com.android.launcher3;

import static android.view.View.MeasureSpec.makeMeasureSpec;

import static com.android.launcher3.LauncherAnimUtils.VIEW_TRANSLATE_X;
import static com.android.launcher3.util.MultiTranslateDelegate.INDEX_BUBBLE_ADJUSTMENT_ANIM;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Process;
import android.util.AttributeSet;
import android.view.CrossWindowBlurListeners;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewDebug;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.IntDef;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.android.app.animation.Interpolators;
import com.android.axion.blur.ui.view.AxViewBackdropBlur;
import com.android.internal.graphics.drawable.AxBlurCustomization;
import com.android.launcher3.ShortcutAndWidgetContainer.TranslationProvider;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.pageindicators.PageIndicator;
import com.android.launcher3.pageindicators.PageIndicatorDots;
import com.android.launcher3.qsb.CompactSearchBar;
import com.android.launcher3.qsb.DockSearchWidgetHelper;
import com.android.launcher3.qsb.HotseatMusicChip;
import com.android.launcher3.qsb.QsbGoogleOuterLayout;
import com.android.launcher3.qsb.QsbLayout;
import com.android.launcher3.qsb.QsbLayoutGoogle;
import com.android.launcher3.util.HorizontalInsettableView;
import com.android.launcher3.util.LauncherBindableItemsContainer.ItemOperator;
import com.android.launcher3.util.MultiPropertyFactory;
import com.android.launcher3.util.MultiPropertyFactory.MultiProperty;
import com.android.launcher3.util.MultiTranslateDelegate;
import com.android.launcher3.util.MultiValueAlpha;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.function.Consumer;

/**
 * View class that represents the bottom row of the home screen.
 */
public class Hotseat extends CellLayout implements Insettable {

    public static final int ALPHA_CHANNEL_TASKBAR_ALIGNMENT = 0;
    public static final int ALPHA_CHANNEL_PREVIEW_RENDERER = 1;
    public static final int ALPHA_CHANNEL_TASKBAR_STASH = 2;
    public static final int ALPHA_CHANNEL_ASSISTANT_VISIBILITY = 3;
    public static final int ALPHA_CHANNEL_STATE_VISIBILITY = 4;
    public static final int ALPHA_CHANNEL_WORKSPACE_UNLOCK = 5;
    public static final int ALPHA_CHANNEL_CHANNELS_COUNT = 6;

    @Retention(RetentionPolicy.RUNTIME)
    @IntDef({ALPHA_CHANNEL_TASKBAR_ALIGNMENT, ALPHA_CHANNEL_PREVIEW_RENDERER,
            ALPHA_CHANNEL_TASKBAR_STASH, ALPHA_CHANNEL_ASSISTANT_VISIBILITY,
            ALPHA_CHANNEL_STATE_VISIBILITY, ALPHA_CHANNEL_WORKSPACE_UNLOCK})
    public @interface HotseatQsbAlphaId {
    }

    public static final int ICONS_TRANSLATION_X_NAV_BAR_ALIGNMENT = 0;
    public static final int ICONS_TRANSLATION_X_WORKSPACE_UNLOCK = 1;
    public static final int ICONS_TRANSLATION_X_CHANNELS_COUNT = 2;

    @Retention(RetentionPolicy.RUNTIME)
    @IntDef({ICONS_TRANSLATION_X_NAV_BAR_ALIGNMENT, ICONS_TRANSLATION_X_WORKSPACE_UNLOCK})
    public @interface IconsTranslationX {
    }

    // Ratio of empty space, qsb should take up to appear visually centered.
    public static final float QSB_CENTER_FACTOR = .325f;
    private static final int BUBBLE_BAR_ADJUSTMENT_ANIMATION_DURATION_MS = 250;
    private static final float BACKGROUND_ICON_PADDING_DP = 10f;
    static final float BACKGROUND_END_PADDING_DP = 14f;

    public static final String HOTSEAT_SHAPE_CAPSULE = "capsule";
    public static final String HOTSEAT_SHAPE_ROUNDED_SQUARE = "rounded_square";

    @ViewDebug.ExportedProperty(category = "launcher")
    private boolean mHasVerticalHotseat;
    private Workspace<?> mWorkspace;
    private boolean mSendTouchToWorkspace;
    private final MultiValueAlpha mIconsAlphaChannels;
    private MultiValueAlpha mQsbAlphaChannels;
    private MultiValueAlpha mMusicChipAlphaChannels;

    private @Nullable MultiProperty mQsbTranslationX;

    private final MultiPropertyFactory mIconsTranslationXFactory;

    private View mQsb;
    private HotseatMusicChip mMusicChip;
    private boolean mLastHasTopPillRow;
    private boolean mLastMusicChipVisible;
    private int mLastCompactPillCenterX = Integer.MIN_VALUE;
    private @Nullable ValueAnimator mCompactQsbShiftAnimator;

    private final AxViewBackdropBlur mBackdropBlur = new AxViewBackdropBlur(this, false);
    private final GradientDrawable mBackgroundTintDrawable = new GradientDrawable();
    private final Rect mPillRect = new Rect();
    private final Rect mTempCellRect1 = new Rect();
    private final Rect mTempCellRect2 = new Rect();
    private final Rect mInsets = new Rect();
    private boolean mHasInsets;
    private int mBackgroundTopInset;
    private final Rect mSearchPillBounds = new Rect();
    private final Runnable mBindPageIndicatorRunnable = this::bindPageIndicatorToSearchPill;
    private boolean mShowHotseatBg;
    private boolean mHotseatBlur;
    private String mHotseatShape = HOTSEAT_SHAPE_CAPSULE;
    private int mBlurDepth;
    private boolean mCrossWindowBlurEnabled;
    private boolean mBlurDrawn;
    private boolean mBackgroundDeferred;
    private boolean mBlurRetryScheduled;
    private boolean mPreDrawRegistered;
    private final Consumer<Boolean> mCrossWindowBlurListener = this::onCrossWindowBlurEnabledChanged;
    private final LauncherPrefChangeListener mPrefChangeListener = key -> updateBackgroundPreferences();
    private final ViewTreeObserver.OnPreDrawListener mPreDrawListener = () -> {
        if (!mShowHotseatBg || getVisibility() != VISIBLE || !isAttachedToWindow()) {
            unregisterPreDrawListener();
            return true;
        }
        if (Math.round(255f * getEffectiveBackgroundAlpha()) > 0) {
            boolean needsRedraw = mBackgroundDeferred
                    || (mHotseatBlur && !mBlurDrawn && canBlurHotseat());
            unregisterPreDrawListener();
            if (needsRedraw) {
                mBlurRetryScheduled = false;
                updateBlurState();
                invalidate();
            }
        }
        return true;
    };

    public Hotseat(Context context) {
        this(context, null);
    }

    public Hotseat(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public Hotseat(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        mBackdropBlur.setDrawRimWithBlur(false);
        mQsb = createQsbView(context);
        addView(mQsb);
        mMusicChip = (HotseatMusicChip) LayoutInflater.from(context)
                .inflate(R.layout.hotseat_music_chip, this, false);
        mMusicChip.setOnActiveStateChangedListener(this::onMusicChipActiveStateChanged);
        addView(mMusicChip);
        mIconsAlphaChannels = new MultiValueAlpha(getShortcutsAndWidgets(),
                ALPHA_CHANNEL_CHANNELS_COUNT) {
            @Override
            protected void apply(float value) {
                super.apply(value);
                if (mShowHotseatBg) {
                    updateBlurState();
                    invalidate();
                }
            }
        };
        mIconsAlphaChannels.setUpdateVisibility(true);
        updateQsbAnimationChannels();
        mMusicChipAlphaChannels = new MultiValueAlpha(mMusicChip, ALPHA_CHANNEL_CHANNELS_COUNT) {
            @Override
            protected void apply(float value) {
                super.apply(value);
                if (mMusicChip != null) {
                    if (!isMusicChipVisible()) {
                        if (mMusicChip.getVisibility() != GONE) {
                            mMusicChip.setVisibility(GONE);
                        }
                    } else {
                        int targetVis = value > 0f ? VISIBLE : INVISIBLE;
                        if (mMusicChip.getVisibility() != targetVis) {
                            mMusicChip.setVisibility(targetVis);
                        }
                    }
                }
            }
        };
        mMusicChipAlphaChannels.setUpdateVisibility(false);
        mIconsTranslationXFactory = new MultiPropertyFactory<>(getShortcutsAndWidgets(),
                VIEW_TRANSLATE_X, ICONS_TRANSLATION_X_CHANNELS_COUNT, Float::sum) {
            @Override
            protected void apply(float value) {
                super.apply(value);
                if (mShowHotseatBg) {
                    invalidate();
                }
            }
        };
        updateBackgroundPreferences();
    }

    private View createQsbView(Context context) {
        if (Utilities.isGSAEnabled(context)
                && LauncherPrefs.DOCK_SEARCH.get(context)
                && LauncherPrefs.COMPACT_SEARCH_BAR.get(context)) {
            View view = LayoutInflater.from(context).inflate(R.layout.search_container_hotseat_compact,
                    this, false);
            bindQsbTag(view);
            return view;
        }
        if (!Utilities.showQSB(context)) {
            return LayoutInflater.from(context).inflate(R.layout.empty_view, this, false);
        }
        if (DockSearchWidgetHelper.isCustomWidgetEnabled(context)) {
            return LayoutInflater.from(context).inflate(
                    R.layout.search_container_hotseat_widget, this, false);
        }
        boolean useGoogleStyle = LauncherPrefs.get(context).get(LauncherPrefs.QSB_STYLE_GOOGLE);
        int qsbLayout = useGoogleStyle
                ? R.layout.search_container_hotseat_google
                : R.layout.search_container_hotseat;
        View view = LayoutInflater.from(context).inflate(qsbLayout, this, false);
        bindQsbTag(view);
        return view;
    }

    private void bindQsbTag(View view) {
        if (view == null) return;
        WorkspaceItemInfo qsbInfo = new WorkspaceItemInfo();
        qsbInfo.id = R.id.search_container_hotseat;
        qsbInfo.container = LauncherSettings.Favorites.CONTAINER_HOTSEAT;
        qsbInfo.itemType = LauncherSettings.Favorites.ITEM_TYPE_APPLICATION;
        qsbInfo.user = Process.myUserHandle();
        qsbInfo.intent = new Intent("android.search.action.GLOBAL_SEARCH")
                .setPackage(Utilities.GSA_PACKAGE)
                .setComponent(new ComponentName(Utilities.GSA_PACKAGE, ""));
        view.setTag(qsbInfo);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getTag() == null) {
                    child.setTag(qsbInfo);
                }
            }
        }
    }

    private void updateQsbAnimationChannels() {
        if (mQsb instanceof Reorderable qsbReorderable) {
            mQsbTranslationX = qsbReorderable.getTranslateDelegate()
                    .getTranslationX(MultiTranslateDelegate.INDEX_NAV_BAR_ANIM);
        } else {
            mQsbTranslationX = null;
        }
        mQsbAlphaChannels = new MultiValueAlpha(mQsb, ALPHA_CHANNEL_CHANNELS_COUNT);
        mQsbAlphaChannels.setUpdateVisibility(true);
    }

    /** Provides translation X for hotseat icons for the channel. */
    public MultiProperty getIconsTranslationX(@IconsTranslationX int channelId) {
        return mIconsTranslationXFactory.get(channelId);
    }

    /** Provides translation X for hotseat Qsb. */
    @Nullable
    public MultiProperty getQsbTranslationX() {
        return mQsbTranslationX;
    }

    /**
     * Returns orientation specific cell X given invariant order in the hotseat
     */
    public int getCellXFromOrder(int rank) {
        return mHasVerticalHotseat ? 0 : rank;
    }

    /**
     * Returns orientation specific cell Y given invariant order in the hotseat
     */
    public int getCellYFromOrder(int rank) {
        return mHasVerticalHotseat ? (getCountY() - (rank + 1)) : 0;
    }

    boolean isHasVerticalHotseat() {
        return mHasVerticalHotseat;
    }

    public void resetLayout(boolean hasVerticalHotseat) {
        ActivityContext activityContext = ActivityContext.lookupContext(getContext());
        boolean bubbleBarEnabled = activityContext.isBubbleBarEnabled();
        boolean hasBubbles = activityContext.hasBubbles();
        removeAllViewsInLayout();
        mHasVerticalHotseat = hasVerticalHotseat;
        DeviceProfile dp = mActivity.getDeviceProfile();

        if (bubbleBarEnabled) {
            if (dp.shouldAdjustHotseatForBubbleBar(getContext(), hasBubbles)) {
                getShortcutsAndWidgets().setTranslationProvider(
                        cellX -> dp.getHotseatAdjustedTranslation(getContext(), cellX));
                if (mQsb instanceof HorizontalInsettableView) {
                    HorizontalInsettableView insettableQsb = (HorizontalInsettableView) mQsb;
                    final float insetFraction =
                            (float) dp.getHotseatIconSizePx() / dp.hotseatQsbWidth;
                    // post this to the looper so that QSB has a chance to redraw itself, e.g.
                    // after device rotation
                    mQsb.post(() -> insettableQsb.setHorizontalInsets(insetFraction));
                }
            } else {
                getShortcutsAndWidgets().setTranslationProvider(null);
                if (mQsb instanceof HorizontalInsettableView) {
                    ((HorizontalInsettableView) mQsb).setHorizontalInsets(0);
                }
            }
        }

        resetCellSize(dp);
        if (hasVerticalHotseat) {
            setGridSize(1, dp.numShownHotseatIcons);
        } else {
            setGridSize(dp.numShownHotseatIcons, 1);
        }
    }

    /**
     * Adjust the hotseat icons for the bubble bar.
     *
     * <p>When the bubble bar becomes visible, if needed, this method animates the hotseat icons
     * to reduce the spacing between them and make room for the bubble bar. The QSB width is
     * animated as well to align with the hotseat icons.
     *
     * <p>When the bubble bar goes away, any adjustments that were previously made are reversed.
     */
    public void adjustForBubbleBar(boolean isBubbleBarVisible) {
        DeviceProfile dp = mActivity.getDeviceProfile();
        boolean shouldAdjust = isBubbleBarVisible
                && dp.shouldAdjustHotseatOrQsbForBubbleBar(getContext());
        boolean shouldAdjustHotseat = shouldAdjust
                && dp.shouldAlignBubbleBarWithHotseat();
        ShortcutAndWidgetContainer icons = getShortcutsAndWidgets();
        // update the translation provider for future layout passes of hotseat icons.
        if (shouldAdjustHotseat) {
            icons.setTranslationProvider(
                    cellX -> dp.getHotseatAdjustedTranslation(getContext(), cellX));
        } else {
            icons.setTranslationProvider(null);
        }
        AnimatorSet animatorSet = new AnimatorSet();
        for (int i = 0; i < icons.getChildCount(); i++) {
            View child = icons.getChildAt(i);
            if (child.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
                float tx = shouldAdjustHotseat
                        ? dp.getHotseatAdjustedTranslation(getContext(), lp.getCellX()) : 0;
                if (child instanceof Reorderable) {
                    MultiTranslateDelegate mtd = ((Reorderable) child).getTranslateDelegate();
                    animatorSet.play(
                            mtd.getTranslationX(INDEX_BUBBLE_ADJUSTMENT_ANIM).animateToValue(tx));
                } else {
                    animatorSet.play(ObjectAnimator.ofFloat(child, VIEW_TRANSLATE_X, tx));
                }
            }
        }
        //TODO(b/381109832) refactor & simplify adjustment logic
        boolean shouldAdjustQsb =
                shouldAdjustHotseat || (shouldAdjust && dp.shouldAlignBubbleBarWithQSB());
        if (mQsb instanceof HorizontalInsettableView horizontalInsettableQsb) {
            final float currentInsetFraction = horizontalInsettableQsb.getHorizontalInsets();
            final float targetInsetFraction = shouldAdjustQsb
                    ? (float) dp.getHotseatIconSizePx() / dp.hotseatQsbWidth : 0;
            ValueAnimator qsbAnimator =
                    ValueAnimator.ofFloat(currentInsetFraction, targetInsetFraction);
            qsbAnimator.addUpdateListener(animation -> {
                float insetFraction = (float) animation.getAnimatedValue();
                horizontalInsettableQsb.setHorizontalInsets(insetFraction);
            });
            animatorSet.play(qsbAnimator);
        }
        animatorSet.setDuration(BUBBLE_BAR_ADJUSTMENT_ANIMATION_DURATION_MS).start();
    }

    @Override
    protected int getTranslationXForCell(int cellX, int cellY) {
        TranslationProvider translationProvider = getShortcutsAndWidgets().getTranslationProvider();
        if (translationProvider == null) return 0;
        return (int) translationProvider.getTranslationX(cellX);
    }

    @Override
    public void setInsets(Rect insets) {
        mInsets.set(insets);
        mHasInsets = true;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        DeviceProfile grid = mActivity.getDeviceProfile();

        if (grid.isVerticalBarLayout()) {
            mQsb.setVisibility(View.GONE);
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            if (grid.isSeascape()) {
                lp.gravity = Gravity.LEFT;
                lp.width = grid.hotseatBarSizePx + insets.left;
            } else {
                lp.gravity = Gravity.RIGHT;
                lp.width = grid.hotseatBarSizePx + insets.right;
            }
        } else {
            mQsb.setVisibility(View.VISIBLE);
            lp.gravity = Gravity.BOTTOM;
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = grid.hotseatBarSizePx;
        }

        Rect padding = grid.getHotseatLayoutPadding(getContext());
        boolean hasTopRow = hasTopPillRow();
        mLastHasTopPillRow = hasTopRow;
        mLastMusicChipVisible = isMusicChipVisible();
        if (mMusicChip != null) {
            if (grid.isVerticalBarLayout() || !mMusicChip.isChipActive()) {
                mMusicChip.setVisibility(View.GONE);
            } else if (mMusicChip.getVisibility() == View.GONE) {
                mMusicChip.setVisibility(mMusicChip.getAlpha() > 0f ? View.VISIBLE : View.INVISIBLE);
            }
        }
        if (hasTopRow) {
            int compactSearchSpace = grid.getHotseatProfile().getQsbHeight()
                    + grid.hotseatQsbSpace;
            lp.height += compactSearchSpace;
            padding.top += compactSearchSpace;
        }
        mBackgroundTopInset = 0;
        if (mShowHotseatBg) {
            // The capsule must fit inside this view, even when an app transition puts the
            // hotseat in a hardware layer. clipChildren=false cannot expand that layer or the
            // compositor's blur region. Grow towards the workspace and keep the cells in place.
            int iconSize = grid.getHotseatIconSizePx();
            int backgroundPadding = Utilities.dpToPx(BACKGROUND_ICON_PADDING_DP);
            if (grid.isVerticalBarLayout()) {
                int cellWidth = lp.width - padding.left - padding.right;
                int overhang = (int) Math.ceil((iconSize - cellWidth) / 2f) + backgroundPadding;
                if (grid.isSeascape()) {
                    int extraWidth = Math.max(0, overhang - padding.right);
                    lp.width += extraWidth;
                    padding.right += extraWidth;
                } else {
                    int extraWidth = Math.max(0, overhang - padding.left);
                    lp.width += extraWidth;
                    padding.left += extraWidth;
                }
            } else {
                int cellHeight = lp.height - padding.top - padding.bottom;
                int overhang = (int) Math.ceil((iconSize - cellHeight) / 2f) + backgroundPadding;
                mBackgroundTopInset = Math.max(0, overhang - padding.top);
                lp.height += mBackgroundTopInset;
                padding.top += mBackgroundTopInset;
            }
        }
        setPadding(padding.left, padding.top, padding.right, padding.bottom);
        setLayoutParams(lp);
        InsettableFrameLayout.dispatchInsets(this, insets);
    }

    public void setWorkspace(Workspace<?> w) {
        mWorkspace = w;
        setCellLayoutContainer(w);
        bindPageIndicatorToSearchPill();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // We allow horizontal workspace scrolling from within the Hotseat. We do this by delegating
        // touch intercept the Workspace, and if it intercepts, delegating touch to the Workspace
        // for the remainder of the this input stream.
        int yThreshold = getMeasuredHeight() - getPaddingBottom();
        if (mWorkspace != null && ev.getY() <= yThreshold) {
            mSendTouchToWorkspace = mWorkspace.onInterceptTouchEvent(ev);
            return mSendTouchToWorkspace;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // See comment in #onInterceptTouchEvent
        if (mSendTouchToWorkspace) {
            final int action = event.getAction();
            switch (action & MotionEvent.ACTION_MASK) {
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mSendTouchToWorkspace = false;
            }
            return mWorkspace.onTouchEvent(event);
        }
        // Always let touch follow through to Workspace.
        return false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        DeviceProfile dp = mActivity.getDeviceProfile();
        int totalWidth = MeasureSpec.getSize(widthMeasureSpec);
        int qsbHeight = dp.getHotseatProfile().getQsbHeight();
        boolean compactEnabled = isCompactSearchBarEnabled() && !dp.isQsbInline;
        boolean musicVisible = isMusicChipVisible();
        int squishPad = getResources().getDimensionPixelSize(
                R.dimen.hotseat_music_chip_squish_padding);

        if (compactEnabled && musicVisible) {
            int compactPillWidth = getResources().getDimensionPixelSize(
                    R.dimen.compact_search_bar_width);
            int desiredMusicWidth = getResources().getDimensionPixelSize(
                    R.dimen.hotseat_music_chip_width);
            int minMusicWidth = getResources().getDimensionPixelSize(
                    R.dimen.hotseat_music_chip_min_width);
            int gap = getResources().getDimensionPixelSize(R.dimen.hotseat_music_chip_gap);
            int sideMargin = Utilities.dpToPx(16f);
            int available = Math.max(0, totalWidth - sideMargin * 2);
            int musicPillWidth = desiredMusicWidth;
            if (available > 0 && compactPillWidth + gap + musicPillWidth > available) {
                musicPillWidth = Math.max(minMusicWidth, available - compactPillWidth - gap);
            }
            mMusicChip.setTargetPillWidth(musicPillWidth);
            mQsb.measure(makeMeasureSpec(compactPillWidth + squishPad * 2, MeasureSpec.EXACTLY),
                    makeMeasureSpec(qsbHeight, MeasureSpec.EXACTLY));
            mMusicChip.measure(makeMeasureSpec(musicPillWidth + squishPad * 2, MeasureSpec.EXACTLY),
                    makeMeasureSpec(qsbHeight, MeasureSpec.EXACTLY));
        } else {
            int qsbWidth = compactEnabled ? totalWidth : dp.hotseatQsbWidth;
            mQsb.measure(makeMeasureSpec(qsbWidth, MeasureSpec.EXACTLY),
                    makeMeasureSpec(qsbHeight, MeasureSpec.EXACTLY));
            if (musicVisible) {
                int desiredMusicWidth = getResources().getDimensionPixelSize(
                        R.dimen.hotseat_music_chip_width);
                int sideMargin = Utilities.dpToPx(16f);
                int available = Math.max(0, totalWidth - sideMargin * 2);
                int musicPillWidth = available > 0
                        ? Math.min(desiredMusicWidth, available)
                        : desiredMusicWidth;
                mMusicChip.setTargetPillWidth(musicPillWidth);
                mMusicChip.measure(
                        makeMeasureSpec(musicPillWidth + squishPad * 2, MeasureSpec.EXACTLY),
                        makeMeasureSpec(qsbHeight, MeasureSpec.EXACTLY));
            }
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);

        int parentWidth = r - l;
        int qsbMeasuredWidth = mQsb.getMeasuredWidth();
        DeviceProfile dp = mActivity.getDeviceProfile();
        int qsbHeight = dp.getHotseatProfile().getQsbHeight();
        boolean compactEnabled = isCompactSearchBarEnabled() && !dp.isQsbInline;
        boolean musicVisible = isMusicChipVisible();
        int squishPad = getResources().getDimensionPixelSize(
                R.dimen.hotseat_music_chip_squish_padding);

        int left;
        int top;
        int bottom;
        if (compactEnabled && musicVisible) {
            int compactPillWidth = qsbMeasuredWidth - squishPad * 2;
            int musicMeasuredWidth = mMusicChip.getMeasuredWidth();
            int musicPillWidth = musicMeasuredWidth - squishPad * 2;
            int gap = getResources().getDimensionPixelSize(R.dimen.hotseat_music_chip_gap);
            int totalPairWidth = compactPillWidth + gap + musicPillWidth;
            int pairStart = (parentWidth - totalPairWidth) / 2;

            int musicLeft;
            if (Utilities.isRtl(getResources())) {
                musicLeft = pairStart - squishPad;
                left = pairStart + musicPillWidth + gap - squishPad;
            } else {
                left = pairStart - squishPad;
                musicLeft = pairStart + compactPillWidth + gap - squishPad;
            }
            top = mBackgroundTopInset;
            bottom = top + qsbHeight;
            mQsb.layout(left, top, left + qsbMeasuredWidth, bottom);
            mMusicChip.layout(musicLeft, top, musicLeft + musicMeasuredWidth, bottom);
            animateCompactPillCenterChange(left + qsbMeasuredWidth / 2);
        } else {
            if (dp.isQsbInline) {
                int qsbSpace = dp.hotseatBorderSpace;
                left = Utilities.isRtl(getResources()) ? r - getPaddingRight() + qsbSpace
                        : l + getPaddingLeft() - qsbMeasuredWidth - qsbSpace;
            } else {
                left = (parentWidth - qsbMeasuredWidth) / 2;
            }
            int right = left + qsbMeasuredWidth;

            if (compactEnabled) {
                top = mBackgroundTopInset;
                bottom = top + qsbHeight;
            } else {
                bottom = b - t - dp.getQsbOffsetY();
                top = bottom - qsbHeight;
            }
            mQsb.layout(left, top, right, bottom);
            if (compactEnabled) {
                animateCompactPillCenterChange(left + qsbMeasuredWidth / 2);
            } else {
                mLastCompactPillCenterX = Integer.MIN_VALUE;
            }
            if (musicVisible) {
                int musicMeasuredWidth = mMusicChip.getMeasuredWidth();
                int musicLeft = (parentWidth - musicMeasuredWidth) / 2;
                int musicTop = mBackgroundTopInset;
                int musicBottom = musicTop + qsbHeight;
                mMusicChip.layout(musicLeft, musicTop, musicLeft + musicMeasuredWidth, musicBottom);
            }
        }
        if (mShowHotseatBg) {
            updateBlurState();
            invalidate();
        }
        if (changed || isSearchPillPageIndicatorEnabled()) {
            removeCallbacks(mBindPageIndicatorRunnable);
            post(mBindPageIndicatorRunnable);
        }
    }

    private void animateCompactPillCenterChange(int newCenterX) {
        int prevCenterX = mLastCompactPillCenterX;
        mLastCompactPillCenterX = newCenterX;
        if (prevCenterX == Integer.MIN_VALUE || prevCenterX == newCenterX
                || !(mQsb instanceof CompactSearchBar compactBar)) {
            return;
        }
        MultiProperty tx = compactBar.getTranslateDelegate()
                .getTranslationX(MultiTranslateDelegate.INDEX_MOVE_FROM_CENTER_ANIM);
        if (mCompactQsbShiftAnimator != null) {
            mCompactQsbShiftAnimator.cancel();
            mCompactQsbShiftAnimator = null;
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            tx.setValue(0f);
            return;
        }
        float startOffset = tx.getValue() + (prevCenterX - newCenterX);
        tx.setValue(startOffset);
        ValueAnimator animator = ValueAnimator.ofFloat(startOffset, 0f);
        animator.setDuration(240L);
        animator.setInterpolator(Interpolators.FAST_OUT_SLOW_IN);
        animator.addUpdateListener(anim -> {
            tx.setValue((float) anim.getAnimatedValue());
            compactBar.invalidate();
        });
        mCompactQsbShiftAnimator = animator;
        animator.start();
    }

    private void onMusicChipActiveStateChanged() {
        boolean visible = isMusicChipVisible();
        boolean hadTopRow = mLastHasTopPillRow;
        boolean hasTopRow = hasTopPillRow();
        boolean visibilityChanged = visible != mLastMusicChipVisible;
        mLastMusicChipVisible = visible;
        mLastHasTopPillRow = hasTopRow;

        if (mMusicChip != null) {
            if (visible) {
                mMusicChip.setVisibility(mMusicChip.getAlpha() > 0f ? VISIBLE : INVISIBLE);
                if (visibilityChanged && isLaidOut() && ValueAnimator.areAnimatorsEnabled()) {
                    mMusicChip.animate().cancel();
                    mMusicChip.setScaleX(0.88f);
                    mMusicChip.setScaleY(0.88f);
                    mMusicChip.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(240L)
                            .setInterpolator(Interpolators.FAST_OUT_SLOW_IN)
                            .withEndAction(() -> {
                                if (mMusicChip != null) {
                                    mMusicChip.invalidate();
                                }
                            })
                            .start();
                } else {
                    mMusicChip.setScaleX(1f);
                    mMusicChip.setScaleY(1f);
                }
            } else {
                mMusicChip.animate().cancel();
                mMusicChip.setScaleX(1f);
                mMusicChip.setScaleY(1f);
                mMusicChip.setVisibility(GONE);
            }
        }

        if (hadTopRow != hasTopRow && mHasInsets) {
            setInsets(mInsets);
        }
        requestLayout();
        removeCallbacks(mBindPageIndicatorRunnable);
        post(mBindPageIndicatorRunnable);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mBackdropBlur.setOnCustomizationChangedListener(() -> {
            mBlurRetryScheduled = false;
            updateBackgroundTintColor();
            updateBlurState();
            invalidate();
        });
        mBackdropBlur.onAttachedToWindow();
        mCrossWindowBlurEnabled = CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled();
        CrossWindowBlurListeners.getInstance().addListener(
                getContext().getMainExecutor(), mCrossWindowBlurListener);
        LauncherPrefs.get(getContext()).addListener(mPrefChangeListener,
                LauncherPrefs.SHOW_HOTSEAT_BG,
                LauncherPrefs.HOTSEAT_BLUR,
                LauncherPrefs.HOTSEAT_SHAPE,
                LauncherPrefs.BLUR_DEPTH,
                LauncherPrefs.HOTSEAT_OPACITY);
        updateBackgroundPreferences();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(mBindPageIndicatorRunnable);
        if (mCompactQsbShiftAnimator != null) {
            mCompactQsbShiftAnimator.cancel();
            mCompactQsbShiftAnimator = null;
        }
        unregisterPreDrawListener();
        mBlurDrawn = false;
        mBackgroundDeferred = false;
        mBlurRetryScheduled = false;
        if (mWorkspace != null && mWorkspace.getPageIndicator() != null) {
            mWorkspace.getPageIndicator().setRevealListener(null);
        }
        mBackdropBlur.setOnCustomizationChangedListener(null);
        mBackdropBlur.onDetachedFromWindow();
        CrossWindowBlurListeners.getInstance().removeListener(mCrossWindowBlurListener);
        LauncherPrefs.get(getContext()).removeListener(mPrefChangeListener,
                LauncherPrefs.SHOW_HOTSEAT_BG,
                LauncherPrefs.HOTSEAT_BLUR,
                LauncherPrefs.HOTSEAT_SHAPE,
                LauncherPrefs.BLUR_DEPTH,
                LauncherPrefs.HOTSEAT_OPACITY);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            mBlurRetryScheduled = false;
            updateBackgroundPreferences();
        } else {
            hideHotseatBlur();
            mBackgroundDeferred = false;
            mBlurRetryScheduled = false;
            unregisterPreDrawListener();
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        mBackdropBlur.onVisibilityAggregated(isVisible);
        if (isVisible) {
            if (mShowHotseatBg) {
                mBlurRetryScheduled = false;
                updateBlurState();
                if (Math.round(255f * getEffectiveBackgroundAlpha()) == 0) {
                    mBackgroundDeferred = true;
                    registerPreDrawListenerIfAncestorHidden();
                }
                invalidate();
            }
        } else {
            mBlurDrawn = false;
            mBackgroundDeferred = false;
            mBlurRetryScheduled = false;
            unregisterPreDrawListener();
        }
    }

    @Override
    public void setAlpha(float alpha) {
        float prevAlpha = getAlpha();
        super.setAlpha(alpha);
        if (!mShowHotseatBg || Float.compare(prevAlpha, getAlpha()) == 0) {
            return;
        }
        float effectiveAlpha = getEffectiveBackgroundAlpha();
        if (Math.round(255f * effectiveAlpha) > 0) {
            if (mBackgroundDeferred || (mHotseatBlur && !mBlurDrawn && canBlurHotseat())) {
                mBlurRetryScheduled = false;
                updateBlurState();
                invalidate();
                unregisterPreDrawListener();
            }
        } else if (mBlurDrawn) {
            hideHotseatBlur();
            mBackgroundDeferred = true;
            registerPreDrawListenerIfAncestorHidden();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            postInvalidate();
        }
    }

    private void onCrossWindowBlurEnabledChanged(boolean enabled) {
        mCrossWindowBlurEnabled = enabled;
        mBlurRetryScheduled = false;
        updateBackgroundTintColor();
        updateBlurState();
        invalidate();
    }

    private void updateBackgroundPreferences() {
        Context context = getContext();
        boolean wasShowingBackground = mShowHotseatBg;
        mShowHotseatBg = LauncherPrefs.SHOW_HOTSEAT_BG.get(context);
        mHotseatBlur = LauncherPrefs.HOTSEAT_BLUR.get(context);
        mHotseatShape = LauncherPrefs.HOTSEAT_SHAPE.get(context);
        mBlurDepth = Math.max(0, LauncherPrefs.BLUR_DEPTH.get(context));
        mBackdropBlur.setBlurRadiusPx(mBlurDepth);
        updateBackgroundTintColor();
        if (wasShowingBackground != mShowHotseatBg && mHasInsets) {
            setInsets(mInsets);
        }
        updateBlurState();
        invalidate();
    }

    private void updateBackgroundTintColor() {
        Context context = getContext();
        int opacity = Utilities.boundToRange(LauncherPrefs.HOTSEAT_OPACITY.get(context), 0, 100);
        int baseColor = context.getColor(R.color.appseat_color);
        int defaultColor = ColorUtils.setAlphaComponent(baseColor,
                Math.round(255f * opacity / 100f));
        boolean useAxTint = mHotseatBlur && mCrossWindowBlurEnabled
                && mBackdropBlur.isTintOverrideEnabled();
        int resolvedColor = useAxTint
                ? AxBlurCustomization.getInstance(context).getState()
                        .resolveTint(context, defaultColor)
                : defaultColor;
        mBackgroundTintDrawable.setColor(resolvedColor);
        boolean useBlurRim = mHotseatBlur && mCrossWindowBlurEnabled
                && mBackdropBlur.getResolvedRim().getEnabled();
        if (useAxTint || useBlurRim) {
            mBackgroundTintDrawable.setStroke(0, Color.TRANSPARENT);
        } else {
            mBackgroundTintDrawable.setStroke(Math.max(1, Utilities.dpToPx(1f)),
                    Color.argb(35, 255, 255, 255));
        }
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who)
                || (mBackdropBlur != null && mBackdropBlur.verifyDrawable(who));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        drawHotseatBackground(canvas);
        super.dispatchDraw(canvas);
    }

    private void drawHotseatBackground(Canvas canvas) {
        if (!mShowHotseatBg || getVisibility() != VISIBLE
                || mCountX <= 0 || mCountY <= 0 || mCellWidth <= 0 || mCellHeight <= 0) {
            if (canvas.isHardwareAccelerated()) {
                hideHotseatBlur();
            }
            mBackgroundDeferred = false;
            unregisterPreDrawListener();
            return;
        }

        float iconAlpha = Utilities.boundToRange(mShortcutsAndWidgets.getAlpha(), 0f, 1f);
        if (Math.round(255f * iconAlpha) == 0) {
            if (canvas.isHardwareAccelerated()) {
                hideHotseatBlur();
            }
            mBackgroundDeferred = false;
            unregisterPreDrawListener();
            return;
        }

        float effectiveAlpha = getEffectiveBackgroundAlpha();
        if (Math.round(255f * effectiveAlpha) == 0) {
            if (canvas.isHardwareAccelerated()) {
                hideHotseatBlur();
            }
            mBackgroundDeferred = true;
            registerPreDrawListenerIfAncestorHidden();
            return;
        }
        mBackgroundDeferred = false;
        unregisterPreDrawListener();

        updatePillBounds();
        float cornerRadius;
        if (HOTSEAT_SHAPE_ROUNDED_SQUARE.equals(mHotseatShape)) {
            float maxRadius = Math.min(mPillRect.width(), mPillRect.height()) / 2f;
            float defaultRadius = getContext().getResources().getDimension(
                    R.dimen.hotseat_rounded_square_corner_radius);
            cornerRadius = Math.min(maxRadius, defaultRadius);
        } else {
            cornerRadius = Math.min(mPillRect.width(), mPillRect.height()) / 2f;
        }
        boolean drewBlur = false;
        if (canvas.isHardwareAccelerated()) {
            updateBlurState();
            if (mBackdropBlur.isEnabled()) {
                drewBlur = mBackdropBlur.draw(canvas, mPillRect.left, mPillRect.top,
                        mPillRect.right, mPillRect.bottom, cornerRadius);
            }
            mBlurDrawn = drewBlur;
            if (drewBlur) {
                mBlurRetryScheduled = false;
            } else if (mBackdropBlur.isEnabled() && !mBlurRetryScheduled) {
                mBlurRetryScheduled = true;
                postInvalidateOnAnimation();
            }
        }
        if (drewBlur && mBackdropBlur.isTintOverrideEnabled()) {
            mBackdropBlur.drawRim(canvas, mPillRect.left, mPillRect.top, mPillRect.right,
                    mPillRect.bottom, cornerRadius, Math.round(255f * iconAlpha));
            return;
        }

        if (mBackgroundTintDrawable.getCornerRadius() != cornerRadius) {
            mBackgroundTintDrawable.setCornerRadius(cornerRadius);
        }
        mBackgroundTintDrawable.setBounds(mPillRect);
        mBackgroundTintDrawable.setAlpha(Math.round(255f * iconAlpha));
        mBackgroundTintDrawable.draw(canvas);
        if (drewBlur) {
            mBackdropBlur.drawRim(canvas, mPillRect.left, mPillRect.top, mPillRect.right,
                    mPillRect.bottom, cornerRadius, Math.round(255f * iconAlpha));
        }
    }

    private void updatePillBounds() {
        DeviceProfile dp = mActivity.getDeviceProfile();
        int iconSize = dp.getHotseatIconSizePx();
        float containerTx = mShortcutsAndWidgets.getTranslationX();
        float containerTy = mShortcutsAndWidgets.getTranslationY();
        int paddingX = Utilities.dpToPx(mHasVerticalHotseat
                ? BACKGROUND_ICON_PADDING_DP : BACKGROUND_END_PADDING_DP);
        int paddingY = Utilities.dpToPx(mHasVerticalHotseat
                ? BACKGROUND_END_PADDING_DP : BACKGROUND_ICON_PADDING_DP);

        ShortcutAndWidgetContainer container = getShortcutsAndWidgets();
        int minCellX = Integer.MAX_VALUE;
        int maxCellX = Integer.MIN_VALUE;
        int minCellY = Integer.MAX_VALUE;
        int maxCellY = Integer.MIN_VALUE;
        int iconCount = 0;

        if (container != null) {
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (child.getVisibility() != GONE
                        && child.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
                    // Reorder previews move visible icons to temporary cells. The invisible
                    // dragged icon keeps its original slot; its temporary cells are not updated.
                    boolean useTmpCoords = lp.useTmpCoords && child.getVisibility() == VISIBLE;
                    int cellX = useTmpCoords ? lp.getTmpCellX() : lp.getCellX();
                    int cellY = useTmpCoords ? lp.getTmpCellY() : lp.getCellY();
                    minCellX = Math.min(minCellX, cellX);
                    maxCellX = Math.max(maxCellX, cellX + lp.cellHSpan - 1);
                    minCellY = Math.min(minCellY, cellY);
                    maxCellY = Math.max(maxCellY, cellY + lp.cellVSpan - 1);
                    iconCount++;
                }
            }
        }

        if (iconCount == 0) {
            minCellX = 0;
            maxCellX = Math.max(0, mCountX - 1);
            minCellY = 0;
            maxCellY = Math.max(0, mCountY - 1);
        }

        if (HOTSEAT_SHAPE_ROUNDED_SQUARE.equals(mHotseatShape)
                && minCellX == maxCellX && minCellY == maxCellY) {
            int pad = Math.max(paddingX, paddingY);
            paddingX = pad;
            paddingY = pad;
        }

        cellToRect(minCellX, minCellY, 1, 1, mTempCellRect1);
        cellToRect(maxCellX, maxCellY, 1, 1, mTempCellRect2);
        mPillRect.set(
                Math.round(Math.min(mTempCellRect1.exactCenterX(), mTempCellRect2.exactCenterX())
                        - iconSize / 2f - paddingX + containerTx),
                Math.round(Math.min(mTempCellRect1.exactCenterY(), mTempCellRect2.exactCenterY())
                        - iconSize / 2f - paddingY + containerTy),
                Math.round(Math.max(mTempCellRect1.exactCenterX(), mTempCellRect2.exactCenterX())
                        + iconSize / 2f + paddingX + containerTx),
                Math.round(Math.max(mTempCellRect1.exactCenterY(), mTempCellRect2.exactCenterY())
                        + iconSize / 2f + paddingY + containerTy));
    }

    public boolean hasLiveBlurBackground() {
        return mShowHotseatBg && mHotseatBlur && mCrossWindowBlurEnabled
                && (mBackdropBlur.resolveBlurRadiusPx(mBlurDepth) > 0
                        || mBackdropBlur.isTintOverrideEnabled()
                        || mBackdropBlur.isLiquidGlassActive());
    }

    private float getEffectiveBackgroundAlpha() {
        if (mShortcutsAndWidgets == null) {
            return 0f;
        }
        float alpha = Utilities.boundToRange(mShortcutsAndWidgets.getAlpha(), 0f, 1f);
        if (alpha == 0f) {
            return 0f;
        }
        View view = this;
        while (true) {
            alpha *= Utilities.boundToRange(view.getAlpha(), 0f, 1f);
            if (alpha == 0f) {
                return 0f;
            }
            ViewParent parent = view.getParent();
            if (!(parent instanceof View)) {
                break;
            }
            view = (View) parent;
        }
        return alpha;
    }

    private void registerPreDrawListenerIfAncestorHidden() {
        if (Math.round(255f * getAlpha()) > 0 && mShortcutsAndWidgets != null
                && Math.round(255f * mShortcutsAndWidgets.getAlpha()) > 0) {
            registerPreDrawListener();
        }
    }

    private void registerPreDrawListener() {
        if (!mPreDrawRegistered && isAttachedToWindow()) {
            ViewTreeObserver observer = getViewTreeObserver();
            if (observer.isAlive()) {
                observer.addOnPreDrawListener(mPreDrawListener);
                mPreDrawRegistered = true;
            }
        }
    }

    private void unregisterPreDrawListener() {
        if (mPreDrawRegistered) {
            ViewTreeObserver observer = getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(mPreDrawListener);
            }
            mPreDrawRegistered = false;
        }
    }

    private boolean canBlurHotseat() {
        return hasLiveBlurBackground()
                && mCountX > 0 && mCountY > 0 && mCellWidth > 0 && mCellHeight > 0
                && isAttachedToWindow() && isHardwareAccelerated() && isShown()
                && getWindowVisibility() == VISIBLE;
    }

    private void updateBlurState() {
        mBackdropBlur.setEnabled(canBlurHotseat());
        mBackdropBlur.setSurfaceAlpha(Math.round(255f
                * Utilities.boundToRange(mShortcutsAndWidgets.getAlpha(), 0f, 1f)));
    }

    private void hideHotseatBlur() {
        mBackdropBlur.setEnabled(false);
        mBlurDrawn = false;
    }

    /**
     * Sets the alpha value of the specified alpha channel of just our ShortcutAndWidgetContainer.
     */
    public void setIconsAlpha(float alpha, @HotseatQsbAlphaId int channelId) {
        getIconsAlpha(channelId).setValue(alpha);
    }

    /**
     * Sets the alpha value of just our QSB.
     */
    public void setQsbAlpha(float alpha, @HotseatQsbAlphaId int channelId) {
        getQsbAlpha(channelId).setValue(alpha);
        if (channelId != ALPHA_CHANNEL_STATE_VISIBILITY
                && channelId != ALPHA_CHANNEL_WORKSPACE_UNLOCK) {
            setMusicChipAlpha(alpha, channelId);
        }
    }

    public void setMusicChipAlpha(float alpha, @HotseatQsbAlphaId int channelId) {
        if (mMusicChipAlphaChannels != null) {
            mMusicChipAlphaChannels.get(channelId).setValue(alpha);
        }
    }

    /** Returns the alpha channel for ShortcutAndWidgetContainer */
    public MultiProperty getIconsAlpha(@HotseatQsbAlphaId int channelId) {
        return mIconsAlphaChannels.get(channelId);
    }

    /** Returns the alpha channel for Qsb */
    public MultiProperty getQsbAlpha(@HotseatQsbAlphaId int channelId) {
        return mQsbAlphaChannels.get(channelId);
    }

    public MultiProperty getMusicChipAlpha(@HotseatQsbAlphaId int channelId) {
        return mMusicChipAlphaChannels.get(channelId);
    }

    public boolean isCompactSearchBarEnabled() {
        return mQsb instanceof CompactSearchBar;
    }

    public boolean isMusicChipVisible() {
        return mMusicChip != null && mMusicChip.isChipActive()
                && !mActivity.getDeviceProfile().isVerticalBarLayout();
    }

    public boolean hasTopPillRow() {
        return (isCompactSearchBarEnabled() || isMusicChipVisible())
                && !mActivity.getDeviceProfile().isVerticalBarLayout();
    }

    public boolean isSearchPillPageIndicatorEnabled() {
        return hasTopPillRow();
    }

    /**
     * Returns the QSB inside hotseat
     */
    public View getQsb() {
        return mQsb;
    }

    @Nullable
    public View getMusicChip() {
        return mMusicChip;
    }

    @Nullable
    public View getQsbForAppClose() {
        if (mQsb == null || mQsb.getVisibility() != VISIBLE) {
            return null;
        }
        if (mQsb instanceof CompactSearchBar) {
            View inner = mQsb.findViewById(R.id.compact_search_bar_inner);
            return inner != null ? inner : mQsb;
        }
        if (mQsb instanceof QsbLayout) {
            View inner = mQsb.findViewById(R.id.inner);
            return inner != null ? inner : mQsb;
        }
        if (mQsb instanceof QsbGoogleOuterLayout) {
            return mQsb;
        }
        if (mQsb instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof QsbLayoutGoogle) {
                    return child;
                }
            }
        }
        return null;
    }

    public boolean isQsbView(@Nullable View v) {
        if (v == null || getQsbForAppClose() == null) return false;
        while (v != null) {
            if (v == mQsb) return true;
            v = v.getParent() instanceof View parent ? parent : null;
        }
        return false;
    }

    public void setQsbItemInfo(ItemInfo info) {
        if (mQsb != null) {
            mQsb.setTag(info);
            View target = getQsbForAppClose();
            if (target != null) target.setTag(info);
        }
    }

    public void playQsbSquishAnimation() {
        View target = getQsbForAppClose();
        if (target instanceof QsbGoogleOuterLayout outerLayout) {
            outerLayout.playSquishAnimation();
        } else if (target instanceof QsbLayoutGoogle qsbGoogle) {
            qsbGoogle.playLandingSquishAnimation();
        } else if (mQsb instanceof QsbLayout qsb) {
            qsb.playLandingSquishAnimation();
        } else if (mQsb instanceof CompactSearchBar compactBar) {
            compactBar.playLandingSquishAnimation();
        }
    }

    @Nullable
    @Override
    public View mapOverItems(ItemOperator op) {
        if (Flags.enableQsbOnHotseat()
                && mQsb != null
                && mQsb.getTag() instanceof ItemInfo info
                && op.evaluate(info, mQsb)) {
            return mQsb;
        }
        return super.mapOverItems(op);
    }

    /** Dumps the Hotseat internal state */
    public void dump(String prefix, PrintWriter writer) {
        writer.println(prefix + "Hotseat:");
        mIconsAlphaChannels.dump(
                prefix + "\t",
                writer,
                "mIconsAlphaChannels",
                "ALPHA_CHANNEL_TASKBAR_ALIGNMENT",
                "ALPHA_CHANNEL_PREVIEW_RENDERER",
                "ALPHA_CHANNEL_TASKBAR_STASH",
                "ALPHA_CHANNEL_ASSISTANT_VISIBILITY",
                "ALPHA_CHANNEL_STATE_VISIBILITY",
                "ALPHA_CHANNEL_WORKSPACE_UNLOCK");
        mQsbAlphaChannels.dump(
                prefix + "\t",
                writer,
                "mQsbAlphaChannels",
                "ALPHA_CHANNEL_TASKBAR_ALIGNMENT",
                "ALPHA_CHANNEL_PREVIEW_RENDERER",
                "ALPHA_CHANNEL_TASKBAR_STASH",
                "ALPHA_CHANNEL_ASSISTANT_VISIBILITY",
                "ALPHA_CHANNEL_STATE_VISIBILITY",
                "ALPHA_CHANNEL_WORKSPACE_UNLOCK"
        );
    }

    private @Nullable View getActiveSearchPill() {
        if (isCompactSearchBarEnabled() && mQsb != null) {
            if (mQsb instanceof CompactSearchBar) {
                View inner = mQsb.findViewById(R.id.compact_search_bar_inner);
                return inner != null ? inner : mQsb;
            }
            return mQsb;
        }
        if (isMusicChipVisible() && mMusicChip != null) {
            View pill = mMusicChip.getPillView();
            return pill != null ? pill : mMusicChip;
        }
        return null;
    }

    /**
     * Positions the workspace page dots over the compact search pill capsule.
     * Returns true if applied, false if compact search bar is not active.
     */
    public boolean applySearchPillPageIndicatorLayout() {
        if (!isSearchPillPageIndicatorEnabled() || mWorkspace == null) {
            return false;
        }
        PageIndicator pageIndicator = mWorkspace.getPageIndicator();
        if (!(pageIndicator instanceof PageIndicatorDots dots)) {
            return false;
        }
        View pageIndicatorContainer = (View) dots.getParent();
        if (pageIndicatorContainer == null
                || !(pageIndicatorContainer.getLayoutParams() instanceof FrameLayout.LayoutParams lp)) {
            return false;
        }

        View leftArrow = pageIndicatorContainer.findViewById(R.id.left_indicator_arrow);
        if (leftArrow != null) {
            leftArrow.setVisibility(View.GONE);
        }
        View rightArrow = pageIndicatorContainer.findViewById(R.id.right_indicator_arrow);
        if (rightArrow != null) {
            rightArrow.setVisibility(View.GONE);
        }

        View pill = getActiveSearchPill();
        int pillHeight = pill != null && pill.getHeight() > 0 ? pill.getHeight()
                : getResources().getDimensionPixelSize(R.dimen.compact_search_bar_height);
        int height = Math.max(
                getResources().getDimensionPixelSize(R.dimen.workspace_page_indicator_height),
                pillHeight);

        int centerFromBottom = mActivity.getDeviceProfile().hotseatBarSizePx;
        if (getSearchPillBounds(mSearchPillBounds)) {
            centerFromBottom = mActivity.getDragLayer().getHeight() - mSearchPillBounds.centerY();
            pageIndicatorContainer.setTranslationX(mSearchPillBounds.centerX()
                    - mActivity.getDragLayer().getWidth() / 2f);
        } else {
            pageIndicatorContainer.setTranslationX(0f);
        }

        int margin = centerFromBottom - height / 2;

        if (lp.height != height || lp.bottomMargin != margin
                || lp.gravity != (Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM)
                || lp.leftMargin != 0 || lp.rightMargin != 0) {
            lp.height = height;
            lp.bottomMargin = margin;
            lp.leftMargin = lp.rightMargin = 0;
            lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
            pageIndicatorContainer.setLayoutParams(lp);
        }
        return true;
    }

    private boolean getSearchPillBounds(Rect bounds) {
        View pill = getActiveSearchPill();
        View dragLayer = mActivity.getDragLayer();
        if (pill == null || !pill.isLaidOut() || dragLayer == null || !dragLayer.isLaidOut()) {
            return false;
        }
        bounds.set(0, 0, pill.getWidth(), pill.getHeight());
        View current = pill;
        while (current != dragLayer) {
            bounds.offset(current.getLeft(), current.getTop());
            if (!(current.getParent() instanceof View parent)) {
                return false;
            }
            bounds.offset(-parent.getScrollX(), -parent.getScrollY());
            current = parent;
        }
        return true;
    }

    public void bindPageIndicatorToSearchPill() {
        if (mWorkspace == null) {
            return;
        }
        PageIndicator pageIndicator = mWorkspace.getPageIndicator();
        if (!(pageIndicator instanceof PageIndicatorDots dots)) {
            return;
        }

        if (!isSearchPillPageIndicatorEnabled()) {
            dots.setRevealListener(null);
            dots.setShouldAutoHide(LauncherPrefs.AUTO_HIDE_DOTS.get(getContext())
                    && !Utilities.shouldEnableMouseInteractionChanges(getContext()));
            dots.setPaintColor(Themes.getAttrBoolean(getContext(), R.attr.isWorkspaceDarkText)
                    ? Color.BLACK : Color.WHITE);
            if (dots.getParent() instanceof View container) {
                container.setAlpha(1f);
                container.setScaleX(1f);
                container.setScaleY(1f);
                container.setTranslationX(0f);
            }
            dots.setScaleX(1f);
            dots.setScaleY(1f);
            setSearchPillReveal(0f);
            mWorkspace.setPageIndicatorInset();
            return;
        }

        applySearchPillPageIndicatorLayout();
        android.widget.TextView searchText = isCompactSearchBarEnabled() && mQsb != null
                ? mQsb.findViewById(R.id.compact_search_bar_text)
                : null;
        if (searchText != null) {
            dots.setPaintColor(searchText.getCurrentTextColor());
        } else {
            dots.setPaintColor(Themes.getAttrColor(getContext(), android.R.attr.textColorPrimary));
        }
        dots.setShouldAutoHide(true);
        dots.setRevealListener(this::onPageDotsRevealChanged);
        onPageDotsRevealChanged();
    }

    private void onPageDotsRevealChanged() {
        if (mWorkspace == null) return;
        PageIndicator pageIndicator = mWorkspace.getPageIndicator();
        if (pageIndicator instanceof PageIndicatorDots dots) {
            float reveal = dots.getReveal();
            setSearchPillReveal(reveal);
            if (dots.getParent() instanceof View container) {
                container.setAlpha(1f);
                float scale = 0.85f + 0.15f * reveal;
                View pill = getActiveSearchPill();
                if (pill != null && pill.getWidth() > 0 && dots.getWidth() > 0) {
                    scale *= Math.min(1f, Math.max(0,
                            pill.getWidth() - Utilities.dpToPx(16)) / (float) dots.getWidth());
                }
                container.setScaleX(scale);
                container.setScaleY(scale);
            }
        }
    }

    private void setSearchPillReveal(float dotsReveal) {
        if (mQsb instanceof CompactSearchBar compactBar) {
            compactBar.setDotsReveal(dotsReveal);
            if (mMusicChip != null) {
                mMusicChip.setDotsReveal(0f);
            }
        } else if (mMusicChip != null) {
            mMusicChip.setDotsReveal(isMusicChipVisible() ? dotsReveal : 0f);
        }
    }

}
