/*
 * Copyright (C) 2017 The Android Open Source Project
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
package com.android.launcher3.allapps.search;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.getSize;
import static android.view.View.MeasureSpec.makeMeasureSpec;

import static com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.PaintDrawable;
import android.net.Uri;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.TextKeyListener;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.CrossWindowBlurListeners;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup.MarginLayoutParams;
import android.view.ViewOutlineProvider;

import com.android.axion.blur.ui.view.AxViewBackdropBlur;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.ExtendedEditText;
import com.android.launcher3.Insettable;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.allapps.ActivityAllAppsContainerView;
import com.android.launcher3.allapps.AllAppsStore;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.android.launcher3.allapps.PrivateProfileManager;
import com.android.launcher3.allapps.SearchUiManager;
import com.android.launcher3.customization.IconSurface;
import com.android.launcher3.search.SearchCallback;
import com.android.launcher3.search.universal.UniversalSearchAlgorithm;
import com.android.launcher3.util.ApiWrapper;
import com.android.launcher3.util.Themes;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.views.ActivityContext;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * Layout to contain the All-apps search UI.
 */
public class AppsSearchContainerLayout extends ExtendedEditText
        implements SearchUiManager, SearchCallback<AdapterItem>,
        AllAppsStore.OnUpdateListener, Insettable {

    private static final int ACTION_NONE = 0;
    private static final int ACTION_CLEAR = 1;
    private static final int ACTION_GOOGLE = 2;
    private static final int ACTION_VOICE = 3;
    private static final int ACTION_LENS = 4;
    private static final float IDLE_PILL_BACKGROUND_ALPHA = 0.45f;

    private final ActivityContext mLauncher;
    private final AllAppsSearchBarController mSearchBarController;
    private final SpannableStringBuilder mSearchQueryBuilder;

    private ActivityAllAppsContainerView<?> mAppsView;
    private String mResultQuery;
    private boolean mPrivateSpaceQueryHandled;
    private int mTouchAction = ACTION_NONE;
    private boolean mTouchActionCancelled;
    private boolean mUsePillSearchBar;
    private boolean mShowGoogleSearchActions;
    private boolean mHasGoogleApp;

    // The amount of pixels to shift down and overlap with the rest of the content.
    private final int mContentOverlap;

    private final AxViewBackdropBlur mBackdropBlur = new AxViewBackdropBlur(this, false);
    private final GradientDrawable mBackgroundTintDrawable = new GradientDrawable();
    private boolean mCrossWindowBlurEnabled;
    private boolean mIsVisibleToUser;
    private int mBlurDepth = 45;
    private boolean mTintOverrideActive;
    private final Consumer<Boolean> mCrossWindowBlurListener =
            this::onCrossWindowBlurEnabledChanged;

    private Drawable mSearchIcon;
    private Drawable mClearIcon;
    private Drawable mSpacerIcon;
    private final ThemeManager.ThemeChangeListener mThemeChangeListener = () -> {
        mSearchIcon = null;
        mClearIcon = null;
        updateSearchBarStyle();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener mPreferenceListener =
            (preferences, key) -> {
                if (LauncherPrefs.BLUR_DEPTH.getSharedPrefKey().equals(key)
                        || LauncherPrefs.DOCK_THEME.getSharedPrefKey().equals(key)
                        || LauncherPrefs.HOTSEAT_QSB_OPACITY.getSharedPrefKey().equals(key)
                        || LauncherPrefs.APP_DRAWER_PILL_SEARCH_BAR.getSharedPrefKey().equals(key)
                        || LauncherPrefs.SEARCH_RADIUS_SIZE.getSharedPrefKey().equals(key)
                        || LauncherPrefs.DOCK_SEARCH.getSharedPrefKey().equals(key)
                        || LauncherPrefs.DOCK_SEARCH_WIDGET.getSharedPrefKey().equals(key)
                        || LauncherPrefs.COMPACT_SEARCH_BAR.getSharedPrefKey().equals(key)) {
                    updateSearchBarStyle();
                }
            };

    private final TextWatcher mTextWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {}

        @Override
        public void afterTextChanged(Editable s) {
            if (mUsePillSearchBar) {
                updateUniversalSearchDrawablesAndGravity();
            }
        }
    };

    public AppsSearchContainerLayout(Context context) {
        this(context, null);
    }

    public AppsSearchContainerLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AppsSearchContainerLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        mLauncher = ActivityContext.lookupContext(context);
        mSearchBarController = new AllAppsSearchBarController();

        mSearchQueryBuilder = new SpannableStringBuilder();
        Selection.setSelection(mSearchQueryBuilder, 0);

        mContentOverlap =
                getResources().getDimensionPixelSize(R.dimen.all_apps_search_bar_content_overlap);

        addTextChangedListener(mTextWatcher);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                float radius = mUsePillSearchBar
                        ? view.getHeight() / 2f : getLegacyCornerRadius();
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        setClipToOutline(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mBackdropBlur.setOnCustomizationChangedListener(() -> {
            updateBlurState();
            setUpPillSearchBackground(isUniversalSearchActive());
        });
        mBackdropBlur.onAttachedToWindow();
        mCrossWindowBlurEnabled = CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled();
        CrossWindowBlurListeners.getInstance().addListener(
                getContext().getMainExecutor(), mCrossWindowBlurListener);
        ThemeManager.INSTANCE.get(getContext()).addChangeListener(mThemeChangeListener);
        LauncherPrefs.getPrefs(getContext()).registerOnSharedPreferenceChangeListener(
                mPreferenceListener);
        if (mAppsView != null) {
            mAppsView.getAppsStore().addUpdateListener(this);
            mSearchBarController.refreshSearchResult();
        }
        updateSearchBarStyle();
        postInvalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        mTouchAction = ACTION_NONE;
        mBackdropBlur.setOnCustomizationChangedListener(null);
        mBackdropBlur.onDetachedFromWindow();
        CrossWindowBlurListeners.getInstance().removeListener(mCrossWindowBlurListener);
        ThemeManager.INSTANCE.get(getContext()).removeChangeListener(mThemeChangeListener);
        LauncherPrefs.getPrefs(getContext()).unregisterOnSharedPreferenceChangeListener(
                mPreferenceListener);
        super.onDetachedFromWindow();
        if (mAppsView != null) {
            mAppsView.getAppsStore().removeUpdateListener(this);
            mSearchBarController.cancelSearch();
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        mIsVisibleToUser = isVisible;
        mBackdropBlur.onVisibilityAggregated(isVisible);
        updateBlurState();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            updateSearchBarStyle();
            postInvalidate();
        } else {
            hideBlur();
        }
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who)
                || (mBackdropBlur != null && mBackdropBlur.verifyDrawable(who));
    }

    private void onCrossWindowBlurEnabledChanged(boolean enabled) {
        mCrossWindowBlurEnabled = enabled;
        updateBlurState();
        postInvalidate();
    }

    private void updateBlurPreferences() {
        mBlurDepth = Math.max(0, LauncherPrefs.BLUR_DEPTH.get(getContext()));
        mBackdropBlur.setBlurRadiusPx(mBlurDepth);
        updateBlurState();
    }

    private boolean isBlurAvailable() {
        return mCrossWindowBlurEnabled && (mBackdropBlur.resolveBlurRadiusPx(mBlurDepth) > 0
                || mBackdropBlur.isTintOverrideEnabled()
                || mBackdropBlur.isLiquidGlassActive()) && isHardwareAccelerated();
    }

    private boolean canDrawBlur() {
        return isUniversalSearchActive() && mIsVisibleToUser
                && isBlurAvailable() && isAttachedToWindow()
                && getWidth() > 0 && getHeight() > 0
                && getWindowVisibility() == VISIBLE;
    }

    private void updateBlurState() {
        boolean enabled = mUsePillSearchBar && canDrawBlur();
        mBackdropBlur.setEnabled(enabled);
        boolean overrideTint = enabled && mBackdropBlur.isTintOverrideEnabled();
        if (mTintOverrideActive != overrideTint) {
            mTintOverrideActive = overrideTint;
            setUpPillSearchBackground(isUniversalSearchActive());
        }
        if (enabled) {
            mBackdropBlur.setSurfaceAlpha(Math.round(255f
                    * Utilities.boundToRange(getAlpha(), 0f, 1f)));
        }
    }

    private void hideBlur() {
        mBackdropBlur.setEnabled(false);
        if (mTintOverrideActive) {
            mTintOverrideActive = false;
            setUpPillSearchBackground(isUniversalSearchActive());
        }
    }

    private boolean isUniversalSearchActive() {
        return mAppsView != null && mAppsView.isUniversalSearchActive();
    }

    @Override
    public void onUniversalSearchStateChanged(boolean active) {
        if (mUsePillSearchBar) {
            setUpPillSearchBackground(active);
        }
        updateBlurState();
        invalidate();
    }

    private void updateUniversalSearchDrawablesAndGravity() {
        if (mClearIcon == null) {
            mClearIcon = getContext().getDrawable(R.drawable.ic_allapps_clear);
            if (mClearIcon != null) {
                mClearIcon = mClearIcon.mutate();
                mClearIcon.setTint(Themes.getAttrColor(getContext(), android.R.attr.textColorSecondary));
            }
        }
        if (mSpacerIcon == null) {
            mSpacerIcon = getContext().getDrawable(R.drawable.ic_search_spacer);
        }
        if (mSearchIcon == null) {
            mSearchIcon = getContext().getDrawable(R.drawable.ic_allapps_search_color);
            if (mSearchIcon != null) {
                mSearchIcon = mSearchIcon.mutate();
                mSearchIcon.setTint(Themes.getAttrColor(getContext(), android.R.attr.textColorSecondary));
            }
        }
        boolean hasText = !TextUtils.isEmpty(getText());
        Drawable rightDrawable = hasText ? mClearIcon : mSpacerIcon;
        setCompoundDrawablesRelativeWithIntrinsicBounds(mSearchIcon, null, rightDrawable, null);
        setGravity(hasText ? (Gravity.START | Gravity.CENTER_VERTICAL) : Gravity.CENTER);
        setCursorVisible(hasText);
    }

    private void setUpPillSearchBackground(boolean active) {
        float cornerRadius = getHeight() > 0 ? (getHeight() / 2f) : (Utilities.dpToPx(48) / 2f);
        mBackgroundTintDrawable.setShape(GradientDrawable.RECTANGLE);
        mBackgroundTintDrawable.setCornerRadius(cornerRadius);

        boolean isDarkTheme = Utilities.isDarkTheme(getContext());
        int baseColor = LauncherPrefs.DOCK_THEME.get(getContext())
                ? Themes.getAttrColor(getContext(), R.attr.qsbFillColorThemed)
                : Themes.getAttrColor(getContext(), R.attr.qsbFillColor);

        // Keep the idle pill translucent without blur so blur cannot appear partway through
        // opening the drawer.
        int fillColor = Color.argb(
                Math.round(255f * IDLE_PILL_BACKGROUND_ALPHA),
                Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
        int strokeWidth = 0;
        int strokeColor = Color.TRANSPARENT;
        if (active) {
            int opacity = Utilities.boundToRange(
                    LauncherPrefs.HOTSEAT_QSB_OPACITY.get(getContext()), 20, 100);
            int alpha = Math.round((isDarkTheme ? 175f : 195f) * opacity / 100f);
            fillColor = Color.argb(
                    alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
            strokeWidth = Math.max(1, Utilities.dpToPx(1.5f));
            strokeColor = isDarkTheme
                    ? Color.argb(140, 255, 255, 255)
                    : Color.argb(90, 0, 0, 0);
        }

        mBackgroundTintDrawable.setColor(
                active && mBackdropBlur.isEnabled() && mBackdropBlur.isTintOverrideEnabled()
                        ? Color.TRANSPARENT : fillColor);
        boolean glassRim = active && mBackdropBlur.isEnabled()
                && mBackdropBlur.getResolvedRim().getEnabled();
        mBackgroundTintDrawable.setStroke(glassRim ? 0 : strokeWidth, strokeColor);
        setClipToOutline(false);
        Drawable background = mBackdropBlur.wrapBackgroundWithRim(
                mBackgroundTintDrawable, mBackgroundTintDrawable.getCornerRadius());
        if (getBackground() != background) {
            setBackground(background);
        }
    }

    private void updateSearchBarStyle() {
        boolean usePill = LauncherPrefs.APP_DRAWER_PILL_SEARCH_BAR.get(getContext());
        if (mUsePillSearchBar != usePill) {
            mTouchActionCancelled = true;
        }
        mUsePillSearchBar = usePill;
        if (usePill) {
            updatePillSearchBarStyle();
        } else {
            updateLegacySearchBarStyle();
        }
        updateBlurPreferences();
        invalidateOutline();
        invalidate();
    }

    private void updatePillSearchBarStyle() {
        updateUniversalSearchDrawablesAndGravity();
        setHint(R.string.label_search);
        setHintTextColor(Themes.getAttrColor(getContext(), android.R.attr.textColorSecondary));
        setTextColor(Themes.getAttrColor(getContext(), android.R.attr.textColorPrimary));
        setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.compact_search_bar_text_size));
        setPaddingRelative(Utilities.dpToPx(12), getPaddingTop(), Utilities.dpToPx(12), getPaddingBottom());
        setUpPillSearchBackground(isUniversalSearchActive());
    }

    private void updateLegacySearchBarStyle() {
        Context context = getContext();
        mHasGoogleApp = Utilities.isGSAEnabled(context);
        mShowGoogleSearchActions = Utilities.showQSB(context)
                || (LauncherPrefs.COMPACT_SEARCH_BAR.get(context)
                        && LauncherPrefs.DOCK_SEARCH.get(context) && mHasGoogleApp);
        boolean themed = IconSurface.DRAWER.isThemed(context);
        Drawable start = context.getDrawable(mShowGoogleSearchActions
                ? (themed ? R.drawable.ic_allapps_g_themed : R.drawable.ic_allapps_g_color)
                : R.drawable.ic_allapps_search_color);
        Drawable end = mShowGoogleSearchActions
                ? context.getDrawable(themed ? R.drawable.ic_allapps_actions_themed
                        : R.drawable.ic_allapps_actions_color) : null;
        setCompoundDrawablesRelativeWithIntrinsicBounds(start, null, end, null);
        setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        setCursorVisible(true);
        setHint(null);
        setHintTextColor(context.getColorStateList(R.drawable.all_apps_search_hint));
        setTextColor(Themes.getAttrColor(context, android.R.attr.textColorSecondary));
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        setPaddingRelative(Utilities.dpToPx(3), getPaddingTop(), 0, getPaddingBottom());
        int color = Themes.getAttrColor(context,
                mShowGoogleSearchActions && LauncherPrefs.DOCK_THEME.get(context)
                        ? R.attr.qsbFillColorThemed : R.attr.qsbFillColor);
        PaintDrawable background = new PaintDrawable(color);
        float radius = getLegacyCornerRadius();
        background.setCornerRadius(radius);
        setBackground(background);
        setClipToOutline(radius > 0);
    }

    private float getLegacyCornerRadius() {
        float height = getResources().getDimension(R.dimen.qsb_widget_height)
                - 2 * getResources().getDimension(R.dimen.qsb_widget_vertical_padding);
        return height / 2f * LauncherPrefs.SEARCH_RADIUS_SIZE.get(getContext()) / 100f;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Update the width to match the grid padding
        if (mAppsView == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        DeviceProfile dp = mLauncher.getDeviceProfile();
        int myRequestedWidth = getSize(widthMeasureSpec);
        View widthSource = mAppsView.getActiveRecyclerView();
        if (widthSource == null) {
            widthSource = mAppsView.getAppsRecyclerViewContainer();
        }
        if (widthSource == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        if (mAppsView != null && mAppsView.getActiveRecyclerView() != null) {
            int rowWidth = myRequestedWidth - widthSource.getPaddingLeft()
                    - widthSource.getPaddingRight();

            int cellWidth = DeviceProfile.calculateCellWidth(rowWidth,
                    dp.getWorkspaceIconProfile().getCellLayoutBorderSpacePx().x, dp.numShownHotseatIcons);
            int iconVisibleSize =
                    Math.round(ICON_VISIBLE_AREA_FACTOR * dp.getWorkspaceIconProfile().getIconSizePx());
            int iconPadding = cellWidth - iconVisibleSize;

                int myWidth = rowWidth - iconPadding + getPaddingLeft() + getPaddingRight();
                super.onMeasure(makeMeasureSpec(myWidth, EXACTLY), heightMeasureSpec);
        } else {
            // Fallback to default measurement if mAppsView is not initialized yet
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

        // Shift the widget horizontally so that its centered in the parent (b/63428078)
        View parent = (View) getParent();
        if (parent != null) {
            int availableWidth = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            int myWidth = right - left;
            int expectedLeft = parent.getPaddingLeft() + (availableWidth - myWidth) / 2;
            int shift = expectedLeft - left;
            setTranslationX(shift);
        }

        offsetTopAndBottom(mContentOverlap);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mTouchAction = getTouchAction(event);
            mTouchActionCancelled = false;
        }
        if (mTouchAction != ACTION_NONE) {
            if ((action == MotionEvent.ACTION_MOVE && getTouchAction(event) != mTouchAction)
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                mTouchActionCancelled = true;
            }
            if (action == MotionEvent.ACTION_UP) {
                int touchAction = mTouchAction;
                mTouchAction = ACTION_NONE;
                if (!mTouchActionCancelled && getTouchAction(event) == touchAction) {
                    performSearchAction(touchAction);
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                mTouchAction = ACTION_NONE;
            }
            return true;
        }
        boolean handled = super.onTouchEvent(event);
        if (handled && action == MotionEvent.ACTION_UP && mAppsView != null
                && !mAppsView.isUniversalSearchActive()) {
            mAppsView.setUniversalSearchActive(true);
        }
        return handled;
    }

    private int getTouchAction(MotionEvent event) {
        float touchX = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                ? getWidth() - event.getX() : event.getX();
        if (touchX < 0 || touchX > getWidth()
                || event.getY() < 0 || event.getY() > getHeight()) {
            return ACTION_NONE;
        }
        if (mUsePillSearchBar) {
            int touchTarget = getPaddingEnd() + Utilities.dpToPx(48);
            return !TextUtils.isEmpty(getText()) && touchX >= getWidth() - touchTarget
                    ? ACTION_CLEAR : ACTION_NONE;
        }
        if (mShowGoogleSearchActions) {
            int slotWidth = getResources().getDimensionPixelSize(R.dimen.qsb_icon_tap_size);
            if (mHasGoogleApp && touchX <= getPaddingStart() + slotWidth) {
                return ACTION_GOOGLE;
            }
            int actionsStart = getWidth() - getPaddingEnd() - 2 * slotWidth;
            if (touchX >= actionsStart) {
                return touchX < actionsStart + slotWidth ? ACTION_VOICE
                        : mHasGoogleApp ? ACTION_LENS : ACTION_NONE;
            }
        }
        return ACTION_NONE;
    }

    private void performSearchAction(int action) {
        Intent intent;
        switch (action) {
            case ACTION_CLEAR:
                focusSearchField();
                setText("");
                return;
            case ACTION_GOOGLE:
                intent = getContext().getPackageManager()
                        .getLaunchIntentForPackage(Utilities.GSA_PACKAGE);
                if (intent == null) {
                    return;
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
                break;
            case ACTION_VOICE:
                intent = new Intent(RecognizerIntent.ACTION_WEB_SEARCH)
                        .setPackage(Utilities.GSA_PACKAGE)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
                if (intent.resolveActivity(getContext().getPackageManager()) == null) {
                    intent = new Intent(Intent.ACTION_VOICE_COMMAND);
                }
                break;
            case ACTION_LENS:
                intent = new Intent(Intent.ACTION_VIEW)
                        .setComponent(new ComponentName(Utilities.GSA_PACKAGE, Utilities.LENS_ACTIVITY))
                        .setData(Uri.parse(Utilities.LENS_URI))
                        .putExtra("LensHomescreenShortcut", true);
                break;
            default:
                return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        mLauncher.startActivitySafely(this, intent, null);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (mUsePillSearchBar && h > 0) {
            mBackgroundTintDrawable.setCornerRadius(h / 2f);
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (mUsePillSearchBar && canvas.isHardwareAccelerated()) {
            updateBlurState();
            if (mBackdropBlur.isEnabled()) {
                int scrollX = getScrollX();
                int scrollY = getScrollY();
                if ((scrollX | scrollY) == 0) {
                    mBackdropBlur.draw(canvas, 0, 0, getWidth(), getHeight(), getHeight() / 2f);
                } else {
                    canvas.translate(scrollX, scrollY);
                    mBackdropBlur.draw(canvas, 0, 0, getWidth(), getHeight(), getHeight() / 2f);
                    canvas.translate(-scrollX, -scrollY);
                }
            }
        }
        super.draw(canvas);
    }

    @Override
    public void initializeSearch(ActivityAllAppsContainerView<?> appsView) {
        mAppsView = appsView;
        UniversalSearchAlgorithm algorithm =
                new UniversalSearchAlgorithm(getContext());
        algorithm.setQueryHandler(query -> {
            setText(query);
            setSelection(query.length());
        });
        mSearchBarController.initialize(algorithm, this, mLauncher, this);
        if (isAttachedToWindow()) {
            mAppsView.getAppsStore().addUpdateListener(this);
        }
        updateSearchBarStyle();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus && mAppsView != null) {
            mSearchBarController.refreshSearchResult();
        }
    }

    @Override
    public void onAppsUpdated() {
        updateSearchBarStyle();
        mSearchBarController.refreshSearchResult();
    }

    @Override
    public void resetSearch() {
        mSearchBarController.reset();
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
        if (focused && mAppsView != null && !mAppsView.isUniversalSearchActive()) {
            mAppsView.setUniversalSearchActive(true);
        }
    }

    @Override
    public void focusSearchField() {
        if (mAppsView != null && !mAppsView.isUniversalSearchActive()) {
            mAppsView.setUniversalSearchActive(true);
        }
        mSearchBarController.focusSearchField();
    }

    @Override
    public void preDispatchKeyEvent(KeyEvent event) {
        // Determine if the key event was actual text, if so, focus the search bar and then dispatch
        // the key normally so that it can process this key event
        if (!mSearchBarController.isSearchFieldFocused() &&
                event.getAction() == KeyEvent.ACTION_DOWN) {
            final int unicodeChar = event.getUnicodeChar();
            final boolean isKeyNotWhitespace = unicodeChar > 0 &&
                    !Character.isWhitespace(unicodeChar) && !Character.isSpaceChar(unicodeChar);
            if (isKeyNotWhitespace) {
                boolean gotKey = TextKeyListener.getInstance().onKeyDown(this, mSearchQueryBuilder,
                        event.getKeyCode(), event);
                if (gotKey && mSearchQueryBuilder.length() > 0) {
                    focusSearchField();
                }
            }
        }
    }

    @Override
    public void onSearchResult(String query, ArrayList<AdapterItem> items) {
        if (query.equalsIgnoreCase(mContext.getString(R.string.private_space_label))) {
            if (!mPrivateSpaceQueryHandled) {
                mPrivateSpaceQueryHandled = true;
                mAppsView.onClearSearchResult();
                mResultQuery = null;
                privateSpaceQuery();
            }
            return;
        }
        mPrivateSpaceQueryHandled = false;
        if (items != null) {
            if (query.trim().isEmpty() && items.isEmpty()
                    && !mAppsView.isUniversalSearchActive()) {
                mAppsView.onClearSearchResult();
                mResultQuery = null;
            } else {
                mAppsView.setSearchResults(items, !query.equals(mResultQuery));
                mResultQuery = query;
            }
        }
    }

    @Override
    public void clearSearchResult() {
        // Clear the search query
        mSearchQueryBuilder.clear();
        mSearchQueryBuilder.clearSpans();
        Selection.setSelection(mSearchQueryBuilder, 0);
        mAppsView.onClearSearchResult();
        mResultQuery = null;
        mPrivateSpaceQueryHandled = false;
    }

    @Override
    public void setInsets(Rect insets) {
        MarginLayoutParams mlp = (MarginLayoutParams) getLayoutParams();
        boolean atBottom = mlp instanceof android.widget.RelativeLayout.LayoutParams relative
                && relative.getRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM) != 0;
        mlp.topMargin = atBottom ? 0
                : getResources().getDimensionPixelSize(R.dimen.all_apps_search_bar_margin_top);
        requestLayout();
    }

    @Override
    public ExtendedEditText getEditText() {
        return this;
    }

    private void privateSpaceQuery() {
        PrivateProfileManager privateProfileManager = mAppsView.getPrivateProfileManager();
        if (privateProfileManager != null && privateProfileManager.isPrivateSpaceHidden()) {
            privateProfileManager.setQuietMode(false);
        } else if (!mAppsView.hasPrivateProfile()) {
            final Intent privateSpaceSettingsIntent =
                    ApiWrapper.INSTANCE.get(mContext).getPrivateSpaceSettingsIntent();
            if (privateSpaceSettingsIntent != null) {
                mLauncher.startActivitySafely(mAppsView, privateSpaceSettingsIntent, null);
            }
        }
    }
}
