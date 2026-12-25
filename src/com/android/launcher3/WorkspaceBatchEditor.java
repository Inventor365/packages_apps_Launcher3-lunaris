/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3;

import static com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.CompoundButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.android.launcher3.anim.PendingAnimation;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.celllayout.FreeformPlacement;
import com.android.launcher3.dragndrop.DragOptions;
import com.android.launcher3.graphics.DragPreviewProvider;
import com.android.launcher3.graphics.WorkspaceSelectionBadge;
import com.android.launcher3.icons.BitmapRenderer;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.model.ModelWriter;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.states.StateAnimationConfig;
import com.android.launcher3.touch.ItemLongClickListener;
import com.android.launcher3.util.GridOccupancy;
import com.android.launcher3.util.IntSet;
import com.android.launcher3.util.Themes;
import com.android.launcher3.util.WorkspaceBatchPlacement;
import com.android.launcher3.views.BaseDragLayer;
import com.android.launcher3.views.Snackbar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class WorkspaceBatchEditor {
    private static final int TOOLBAR_ENTER_DURATION = 367;
    private static final int TOOLBAR_ENTER_OFFSET_DP = 64;
    private static final int MIN_SIZE_PERCENT = 50;
    private static final int MAX_SIZE_PERCENT = 250;
    private static final int TOOLBAR_EXIT_DURATION = 150;
    private static final int TOOLBAR_EXIT_OFFSET_DP = 32;
    private static final int PANEL_ENTER_DURATION = 250;
    private static final int PANEL_EXIT_DURATION = 90;
    private static final int PANEL_SLIDE_DP = 24;
    private static final int CONTROLS_FADE_DURATION = 150;
    private static final int FULLSCREEN_DURATION = 300;
    private static final Interpolator FULLSCREEN_INTERPOLATOR =
            new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final Interpolator ENTER_INTERPOLATOR =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final Interpolator EXIT_INTERPOLATOR =
            new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    private static final int EDGE_ZONE_DP = 24;
    private static final int EDGE_SNAP_DELAY = 600;
    private static final int EDGE_SNAP_REPEAT_DELAY = 1000;

    private final Launcher mLauncher;
    private final Workspace<?> mWorkspace;
    private final LinkedHashSet<BubbleTextView> mSelected = new LinkedHashSet<>();
    private final Map<BubbleTextView, WorkspaceSelectionBadge> mBadges = new LinkedHashMap<>();
    private final Map<View, NonSelectableState> mNonSelectableViews = new LinkedHashMap<>();
    private final ArrayList<BubbleTextView> mDragged = new ArrayList<>();
    private View mToolbar;
    private View mPanel;
    private PagePreviewStrip mStrip;
    private TextView mCount;
    private View mMove;
    private View mFolders;
    private View mRemove;
    private View mActions;
    private View mFreeformPanel;
    private View mFullscreenBar;
    private CompoundButton mFullscreenFreeformSwitch;
    private CompoundButton mFreeformSwitch;
    private SeekBar mFreeformSize;
    private TextView mFreeformSizeLabel;
    private View mFreeformReset;
    private final Map<BubbleTextView, SizeStart> mSizeStarts = new LinkedHashMap<>();
    private WorkspaceFolderActions mFolderActions;
    private boolean mActive;
    private boolean mDragging;
    private boolean mClosing;
    private boolean mBlockTouch;
    private boolean mDraggingItem;
    private boolean mFullscreen;
    private boolean mFreeformPanelShown;
    private Animator mFullscreenAnimator;
    private View mHeldItem;
    private float mHeldX;
    private float mHeldY;
    private int mEdgeDirection;
    private final Runnable mHoldRunnable = this::startItemDrag;
    private final Alarm mEdgeAlarm = new Alarm();
    private boolean mPendingCleanup;
    private boolean[][] mLastOccupied;
    private int[][] mLastSpans;
    private int[][] mLastPositions;
    private int mLastX;
    private int mLastY;
    private int mLastPanelBoundary;

    public WorkspaceBatchEditor(Launcher launcher, Workspace<?> workspace) {
        mLauncher = launcher;
        mWorkspace = workspace;
        mEdgeAlarm.setOnAlarmListener(alarm -> snapToEdgePage());
    }

    public boolean isActive() { return mActive; }

    public boolean isDragging() { return mDragging; }

    public boolean isFullscreen() { return mActive && mFullscreen; }

    public boolean isSelected(View view) { return mSelected.contains(view); }

    public LauncherState.ScaleAndTranslation getWorkspaceScaleAndTranslation() {
        DeviceProfile profile = mLauncher.getDeviceProfile();
        float scale = profile.getWorkspaceSpringLoadScale(mLauncher);
        if (mWorkspace.getChildCount() == 0) {
            return new LauncherState.ScaleAndTranslation(scale, 0, 0);
        }
        ensureToolbar();
        View page = mWorkspace.getChildAt(0);
        Rect insets = profile.getInsets();
        int width = Math.max(1, mLauncher.getDragLayer().getWidth()
                - insets.left - insets.right - dp(32));
        mToolbar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        float top = mFullscreen ? mWorkspace.getTop() + page.getTop() : insets.top + dp(16);
        if (mFullscreen) scale = 1f;
        float bottom = mLauncher.getDragLayer().getHeight() - insets.bottom
                - mToolbar.getMeasuredHeight() - dp(24);
        if (page.getHeight() > 0) {
            scale = Math.min(scale, Math.max(1, bottom - top) / page.getHeight());
        }
        float halfHeight = mWorkspace.getHeight() / 2f;
        float actualTop = mWorkspace.getTop() + halfHeight
                - (halfHeight - page.getTop()) * scale;
        return new LauncherState.ScaleAndTranslation(scale, 0, top - actualTop);
    }

    private void ensureToolbar() {
        if (mToolbar == null) {
            mToolbar = mLauncher.getLayoutInflater().inflate(
                    R.layout.workspace_batch_toolbar, mLauncher.getDragLayer(), false);
        }
    }

    public void onStateChanged(LauncherState state) {
        if (state == LauncherState.EDIT_MODE) {
            if (!mActive) enter();
        } else {
            close(mLauncher.hasBeenResumed());
        }
    }

    private void enter() {
        mActive = true;
        mPendingCleanup = false;
        ensureToolbar();
        mPanel = mToolbar.findViewById(R.id.batch_edit_panel);
        BaseDragLayer.LayoutParams lp = new BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = lp.rightMargin = dp(16);
        lp.bottomMargin = dp(12);
        mLauncher.getDragLayer().addView(mToolbar, lp);
        mCount = mToolbar.findViewById(R.id.batch_edit_count);
        mMove = mToolbar.findViewById(R.id.batch_edit_move);
        mFolders = mToolbar.findViewById(R.id.batch_edit_folders);
        mRemove = mToolbar.findViewById(R.id.batch_edit_remove);
        mRemove.setOnClickListener(v -> removeSelected());
        setupFreeformPanel();
        setupFullscreenBar();
        mStrip = mToolbar.findViewById(R.id.batch_edit_page_preview);
        mStrip.bind(this);
        mLauncher.getDragController().addDropTarget(mStrip);
        if (mFolderActions == null) mFolderActions = new WorkspaceFolderActions(mLauncher, mWorkspace);
        mFolders.setOnClickListener(v -> mFolderActions.show(new ArrayList<>(mSelected)));
        mToolbar.findViewById(R.id.batch_edit_done).setOnClickListener(v -> finish());
        mMove.setOnClickListener(v -> moveToCurrentPage());
        mToolbar.findViewById(R.id.batch_edit_new_page).setOnClickListener(v -> {
            if (mDragging || mLauncher.isWorkspaceLocked()
                    || LauncherPrefs.WORKSPACE_LOCK.get(mLauncher)) return;
            mWorkspace.addExtraEmptyScreens();
            CellLayout empty = mWorkspace.getScreenWithId(Workspace.EXTRA_EMPTY_SCREEN_ID);
            if (empty != null) mWorkspace.snapToPage(mWorkspace.indexOfChild(empty));
        });
        animateToolbarIn();
        refreshIcons();
    }

    private void animateToolbarIn() {
        mToolbar.setAlpha(0f);
        mToolbar.setTranslationY(dp(TOOLBAR_ENTER_OFFSET_DP));
        mToolbar.animate().alpha(1f).translationY(0f).setDuration(TOOLBAR_ENTER_DURATION)
                .setInterpolator(ENTER_INTERPOLATOR).withLayer().start();
    }

    private void removeToolbar(boolean animated) {
        View toolbar = mToolbar;
        ViewGroup dragLayer = mLauncher.getDragLayer();
        toolbar.animate().cancel();
        if (!animated || !toolbar.isAttachedToWindow()) {
            dragLayer.removeView(toolbar);
            return;
        }
        dragLayer.getOverlay().add(toolbar);
        toolbar.animate().alpha(0f).translationY(dp(TOOLBAR_EXIT_OFFSET_DP))
                .setDuration(TOOLBAR_EXIT_DURATION).setInterpolator(EXIT_INTERPOLATOR)
                .withLayer()
                .withEndAction(() -> dragLayer.getOverlay().remove(toolbar)).start();
    }

    private void setControlsVisible(boolean visible) {
        View controls = mFullscreen ? mFullscreenBar : mPanel;
        controls.animate().cancel();
        if (visible) {
            controls.setVisibility(View.VISIBLE);
            controls.animate().alpha(1f).setDuration(CONTROLS_FADE_DURATION).start();
        } else {
            controls.animate().alpha(0f).setDuration(CONTROLS_FADE_DURATION)
                    .withEndAction(() -> controls.setVisibility(View.INVISIBLE)).start();
        }
    }

    private void setupFreeformPanel() {
        mActions = mToolbar.findViewById(R.id.batch_edit_actions);
        mFreeformPanel = mToolbar.findViewById(R.id.batch_edit_freeform_panel);
        mFreeformSwitch = mToolbar.findViewById(R.id.batch_edit_freeform_switch);
        mFreeformSize = mToolbar.findViewById(R.id.batch_edit_freeform_size);
        mFreeformSizeLabel = mToolbar.findViewById(R.id.batch_edit_freeform_size_label);
        mFreeformReset = mToolbar.findViewById(R.id.batch_edit_freeform_reset);
        mToolbar.findViewById(R.id.batch_edit_freeform)
                .setOnClickListener(v -> showFreeformPanel(true));
        mToolbar.findViewById(R.id.batch_edit_freeform_back)
                .setOnClickListener(v -> showFreeformPanel(false));
        mFreeformReset.setOnClickListener(v -> resetFreeform());
        mFreeformSwitch.setChecked(isFreeformEnabled());
        mFreeformSwitch.setOnCheckedChangeListener(this::onFreeformSwitchChanged);
        mFreeformSize.setMax(MAX_SIZE_PERCENT - MIN_SIZE_PERCENT);
        mFreeformSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                updateSizeLabel();
                if (!fromUser) return;
                boolean standalone = mSizeStarts.isEmpty();
                if (standalone) beginFreeformResize();
                resizeSelected((progress + MIN_SIZE_PERCENT) / 100f);
                if (standalone) commitFreeformResize();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                beginFreeformResize();
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                commitFreeformResize();
            }
        });
    }

    private void onFreeformSwitchChanged(CompoundButton button, boolean checked) {
        if (checked == isFreeformEnabled()) return;
        if (isAnyDragActive() || isLocked()) {
            button.setChecked(!checked);
            return;
        }
        LauncherPrefs.get(mLauncher).put(LauncherPrefs.FREEFORM_LAYOUT, checked);
    }

    private void setupFullscreenBar() {
        mFullscreenBar = mToolbar.findViewById(R.id.batch_edit_fullscreen_bar);
        mFullscreenFreeformSwitch =
                mToolbar.findViewById(R.id.batch_edit_fullscreen_freeform_switch);
        mFullscreenFreeformSwitch.setChecked(isFreeformEnabled());
        mFullscreenFreeformSwitch.setOnCheckedChangeListener(this::onFreeformSwitchChanged);
        mToolbar.findViewById(R.id.batch_edit_fullscreen)
                .setOnClickListener(v -> setFullscreen(true));
        mToolbar.findViewById(R.id.batch_edit_fullscreen_exit)
                .setOnClickListener(v -> setFullscreen(false));
        mToolbar.findViewById(R.id.batch_edit_fullscreen_done).setOnClickListener(v -> finish());
    }

    public void setFullscreen(boolean fullscreen) {
        if (!mActive || mFullscreen == fullscreen || isAnyDragActive()
                || !mWorkspace.isFinishedSwitchingState()) return;
        cancelHold();
        mFullscreen = fullscreen;
        mToolbar.setClickable(!fullscreen);
        mStrip.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        mPanel.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        mFullscreenBar.setVisibility(fullscreen ? View.VISIBLE : View.GONE);
        animateToolbarIn();
        refreshIcons();
        animateFullscreen();
    }

    private void animateFullscreen() {
        cancelFullscreenAnimation();
        StateAnimationConfig config = new StateAnimationConfig();
        config.duration = FULLSCREEN_DURATION;
        config.animFlags = StateAnimationConfig.SKIP_SCRIM;
        config.setInterpolator(StateAnimationConfig.ANIM_WORKSPACE_SCALE, FULLSCREEN_INTERPOLATOR);
        config.setInterpolator(
                StateAnimationConfig.ANIM_WORKSPACE_TRANSLATE, FULLSCREEN_INTERPOLATOR);
        PendingAnimation animation = new PendingAnimation(FULLSCREEN_DURATION);
        mWorkspace.setStateWithAnimation(LauncherState.EDIT_MODE, config, animation);
        Animator animator = animation.buildAnim();
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator ended) {
                if (mFullscreenAnimator == ended) mFullscreenAnimator = null;
            }
        });
        mFullscreenAnimator = animator;
        animator.start();
    }

    private void cancelFullscreenAnimation() {
        Animator animator = mFullscreenAnimator;
        mFullscreenAnimator = null;
        if (animator != null) animator.cancel();
    }

    private boolean isAnyDragActive() {
        return mDragging || mDraggingItem;
    }

    private boolean isArranging() {
        return mFullscreen && mWorkspace.isFreeformLayout(
                (CellLayout) mWorkspace.getPageAt(mWorkspace.getNextPage()));
    }

    public boolean isEventOverControls(MotionEvent event) {
        return mActive && mToolbar != null && mLauncher.getDragLayer().isEventOverView(
                mFullscreen ? mFullscreenBar : mToolbar, event);
    }

    private void showFreeformPanel(boolean show) {
        if (mDragging || mFreeformPanelShown == show) return;
        mFreeformPanelShown = show;
        View incoming = show ? mFreeformPanel : mActions;
        View outgoing = show ? mActions : mFreeformPanel;
        boolean rtl = mPanel.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float slide = show == rtl ? -dp(PANEL_SLIDE_DP) : dp(PANEL_SLIDE_DP);
        outgoing.animate().cancel();
        incoming.animate().cancel();
        outgoing.animate().alpha(0f).translationX(-slide).setStartDelay(0)
                .setDuration(PANEL_EXIT_DURATION).setInterpolator(EXIT_INTERPOLATOR)
                .withEndAction(() -> outgoing.setVisibility(View.INVISIBLE)).start();
        incoming.setAlpha(0f);
        incoming.setTranslationX(slide);
        incoming.setVisibility(View.VISIBLE);
        incoming.animate().alpha(1f).translationX(0f).setStartDelay(PANEL_EXIT_DURATION)
                .setDuration(PANEL_ENTER_DURATION).setInterpolator(ENTER_INTERPOLATOR).start();
        updateToolbar();
    }

    private boolean isLocked() {
        return mLauncher.isWorkspaceLocked() || LauncherPrefs.WORKSPACE_LOCK.get(mLauncher);
    }

    private boolean isFreeformEnabled() {
        return LauncherPrefs.FREEFORM_LAYOUT.get(mLauncher);
    }

    void onFreeformChanged() {
        if (!mActive) return;
        mSizeStarts.clear();
        refreshIcons();
    }

    private void beginFreeformResize() {
        mSizeStarts.clear();
        if (mDragging || isLocked()) return;
        for (BubbleTextView icon : mSelected) {
            CellLayout layout = parentLayout(icon);
            if (!isSelectable(icon) || icon.isMultiSpan()
                    || !mWorkspace.isFreeformLayout(layout)) continue;
            ShortcutAndWidgetContainer container = layout.getShortcutsAndWidgets();
            float[] center = new float[2];
            container.getVisualCenter(icon, center);
            mSizeStarts.put(icon, new SizeStart(
                    container.getOrCreatePlacement(icon), center, icon.getIconSize()));
        }
    }

    private void resizeSelected(float scale) {
        mSizeStarts.forEach((icon, start) -> {
            CellLayout layout = parentLayout(icon);
            if (layout == null) return;
            layout.getShortcutsAndWidgets().scaleFreeform(icon, start.placement, scale,
                    start.iconSize, start.center[0], start.center[1]);
        });
    }

    private void commitFreeformResize() {
        ArrayList<ItemInfo> items = new ArrayList<>(mSizeStarts.size());
        for (BubbleTextView icon : mSizeStarts.keySet()) {
            if (isSelectable(icon)) items.add((ItemInfo) icon.getTag());
        }
        mSizeStarts.clear();
        mLauncher.getModelWriter().updateFreeformInDatabase(items);
        updateToolbar();
    }

    private void resetFreeform() {
        if (mDragging || isLocked()) return;
        Map<CellLayout, List<View>> views = new LinkedHashMap<>();
        if (mSelected.isEmpty()) {
            CellLayout layout = (CellLayout) mWorkspace.getPageAt(mWorkspace.getNextPage());
            if (layout == null) return;
            ViewGroup children = layout.getShortcutsAndWidgets();
            for (int i = 0; i < children.getChildCount(); i++) {
                addFreeformView(views, children.getChildAt(i));
            }
        } else {
            mSelected.forEach(icon -> addFreeformView(views, icon));
        }
        ArrayList<ItemInfo> items = new ArrayList<>();
        views.forEach((layout, children) -> {
            layout.animateFreeformChange(() -> children.forEach(child ->
                    layout.getShortcutsAndWidgets().setFreeformPlacement(child, null)));
            children.forEach(child -> items.add((ItemInfo) child.getTag()));
        });
        mLauncher.getModelWriter().updateFreeformInDatabase(items);
        updateToolbar();
    }

    private static void addFreeformView(Map<CellLayout, List<View>> views, View view) {
        CellLayout layout = parentLayout(view);
        if (layout != null && view.getTag() instanceof ItemInfo info && info.freeform != null) {
            views.computeIfAbsent(layout, key -> new ArrayList<>()).add(view);
        }
    }

    private ArrayList<BubbleTextView> getDraggedFromOtherPages(CellLayout target) {
        ArrayList<BubbleTextView> moved = new ArrayList<>();
        for (BubbleTextView icon : mDragged) {
            if (parentLayout(icon) == target) {
                target.markCellsAsOccupiedForView(icon);
            } else {
                moved.add(icon);
            }
        }
        return moved;
    }

    private boolean canDropFreeform(CellLayout target) {
        if (isLocked()) return false;
        ArrayList<BubbleTextView> moved = getDraggedFromOtherPages(target);
        if (moved.isEmpty() || plan(target, moved, 0, 0) != null) return true;
        showNoSpace();
        return false;
    }

    private void dropFreeform(CellLayout target, DropTarget.DragObject drag) {
        ArrayList<BubbleTextView> icons = new ArrayList<>(mDragged);
        ShortcutAndWidgetContainer container = target.getShortcutsAndWidgets();
        float[] drop = new float[2];
        mWorkspace.getFreeformDropPoint(drag, target, drop);
        float[][] centers = new float[icons.size()][2];
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        for (int i = 0; i < icons.size(); i++) {
            BubbleTextView icon = icons.get(i);
            parentLayout(icon).getShortcutsAndWidgets().getVisualCenter(icon, centers[i]);
            float half = icon.getIconSize() / 2f;
            minX = Math.min(minX, centers[i][0] - half);
            minY = Math.min(minY, centers[i][1] - half);
            maxX = Math.max(maxX, centers[i][0] + half);
            maxY = Math.max(maxY, centers[i][1] + half);
        }
        float dx = Utilities.boundToRange(drop[0] - centers[0][0],
                -minX, Math.max(-minX, container.getGridWidth() - maxX));
        float dy = Utilities.boundToRange(drop[1] - centers[0][1],
                -minY, Math.max(-minY, container.getGridHeight() - maxY));

        ArrayList<BubbleTextView> moved = getDraggedFromOtherPages(target);
        if (!moved.isEmpty() && !move(target, moved, 0, 0, true)) return;
        ArrayList<ItemInfo> items = new ArrayList<>(icons.size());
        for (int i = 0; i < icons.size(); i++) {
            BubbleTextView icon = icons.get(i);
            ItemInfo info = (ItemInfo) icon.getTag();
            container.placeFreeform(icon, container.getOrCreatePlacement(icon),
                    centers[i][0] + dx, centers[i][1] + dy);
            target.animateFreeformFrom(icon, drop[0], drop[1], icon.getIconSize(),
                    icon.getRotation());
            items.add(info);
        }
        mLauncher.getModelWriter().updateFreeformInDatabase(items);
    }

    public void finish() {
        finish(true);
    }

    public void finish(boolean animated) {
        if (!mActive) return;
        cancelFullscreenAnimation();
        mLauncher.getStateManager().goToState(LauncherState.NORMAL, animated);
    }

    public void close() {
        close(false);
    }

    private void close(boolean animated) {
        if (!mActive || mClosing) return;
        mClosing = true;
        cancelHold();
        cancelFullscreenAnimation();
        cancelEdgeSnap();
        AbstractFloatingView.closeOpenViews(
                mLauncher, false, AbstractFloatingView.TYPE_ICON_RESIZE_FRAME);
        commitFreeformResize();
        if (mFolderActions != null) mFolderActions.close();
        if (isAnyDragActive()) mLauncher.getDragController().cancelDrag();
        restoreDraggedViews();
        for (WorkspaceSelectionBadge badge : mBadges.values()) badge.remove();
        mBadges.clear();
        mNonSelectableViews.forEach((view, state) -> state.restore(view));
        mNonSelectableViews.clear();
        mSelected.clear();
        mDragged.clear();
        mLastOccupied = null;
        mLastSpans = mLastPositions = null;
        mLauncher.getDragController().removeDropTarget(mStrip);
        mStrip.unbind();
        removeToolbar(animated);
        mToolbar = null;
        mPanel = null;
        mStrip = null;
        mActions = null;
        mFreeformPanel = null;
        mFullscreenBar = null;
        mFullscreenFreeformSwitch = null;
        mFreeformSwitch = null;
        mFreeformSize = null;
        mFreeformSizeLabel = null;
        mFreeformReset = null;
        mCount = null;
        mMove = null;
        mFolders = null;
        mRemove = null;
        mActive = mDragging = mDraggingItem = mFullscreen = mFreeformPanelShown = false;
        mClosing = false;
        mPendingCleanup = true;
    }

    public void onStateTransitionComplete(LauncherState state) {
        if (mPendingCleanup && !mActive && state == LauncherState.NORMAL
                && !mLauncher.getDragController().isDragging()) {
            mPendingCleanup = false;
            mWorkspace.removeExtraEmptyScreen(true);
        }
    }

    private boolean isSelectable(View view) {
        return view instanceof BubbleTextView
                && view.getTag() instanceof WorkspaceItemInfo info
                && info.id != ItemInfo.NO_ID && info.container == CONTAINER_DESKTOP
                && parentLayout(view) != null
                && mWorkspace.indexOfChild(parentLayout(view)) >= 0;
    }

    public boolean onClick(View view) {
        if (!mActive) return false;
        if (!mDragging && isSelectable(view) && !mLauncher.isWorkspaceLocked()
                && !LauncherPrefs.WORKSPACE_LOCK.get(mLauncher)) {
            if (isArranging()) {
                FreeformResizeFrame.show(view, parentLayout(view));
                return true;
            }
            BubbleTextView icon = (BubbleTextView) view;
            if (!mSelected.remove(icon)) mSelected.add(icon);
            refreshIcons();
        }
        return true;
    }

    public boolean interceptTouch(CellLayout layout, MotionEvent event) {
        if (!mActive) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            View child = layout.getChildAtPoint(event.getX(), event.getY());
            mBlockTouch = child != null && !isSelectable(child);
            cancelHold();
            if (mBlockTouch && isMovable(child) && !isAnyDragActive() && !isLocked()) {
                mHeldItem = child;
                mHeldX = event.getRawX();
                mHeldY = event.getRawY();
                mWorkspace.postDelayed(mHoldRunnable, ViewConfiguration.getLongPressTimeout());
            }
        }
        return mBlockTouch;
    }

    private boolean isMovable(View view) {
        CellLayout layout = parentLayout(view);
        return view.getTag() instanceof ItemInfo info && info.id != ItemInfo.NO_ID
                && info.container == CONTAINER_DESKTOP
                && layout != null && mWorkspace.indexOfChild(layout) >= 0;
    }

    public void trackTouch(MotionEvent event) {
        if (mHeldItem == null) return;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                int slop = ViewConfiguration.get(mLauncher).getScaledTouchSlop();
                if (Math.hypot(event.getRawX() - mHeldX, event.getRawY() - mHeldY) > slop) {
                    cancelHold();
                }
            }
            case MotionEvent.ACTION_UP -> {
                View view = mHeldItem;
                cancelHold();
                if (canEditItem(view) && mWorkspace.isFreeformLayout(parentLayout(view))) {
                    FreeformResizeFrame.show(view, parentLayout(view));
                }
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelHold();
        }
    }

    private boolean canEditItem(View view) {
        return mActive && !mClosing && !isAnyDragActive() && !isLocked() && isMovable(view)
                && mWorkspace.isFinishedSwitchingState() && !mWorkspace.isPageInTransition();
    }

    private void cancelHold() {
        mWorkspace.removeCallbacks(mHoldRunnable);
        mHeldItem = null;
    }

    private void startItemDrag() {
        View view = mHeldItem;
        cancelHold();
        if (view == null || mFullscreenAnimator != null || !canEditItem(view)
                || !ItemLongClickListener.canStartDrag(mLauncher)) return;
        mLauncher.setWaitingForResult(null);
        ItemLongClickListener.beginDrag(
                view, mLauncher, (ItemInfo) view.getTag(), new DragOptions());
    }

    public void onDragOver(DropTarget.DragObject drag) {
        if (!isFullscreen()) return;
        int zone = dp(EDGE_ZONE_DP);
        int x = drag.x - mWorkspace.getScrollX();
        int direction = x < zone ? -1 : x > mWorkspace.getWidth() - zone ? 1 : 0;
        if (direction == mEdgeDirection) return;
        cancelEdgeSnap();
        mEdgeDirection = direction;
        if (direction != 0) mEdgeAlarm.setAlarm(EDGE_SNAP_DELAY);
    }

    private void snapToEdgePage() {
        if (mEdgeDirection == 0 || !isFullscreen() || !isAnyDragActive()) return;
        if (!mWorkspace.isPageInTransition()) {
            boolean towardsStart = mEdgeDirection < 0;
            if (towardsStart != Utilities.isRtl(mLauncher.getResources())) {
                mWorkspace.scrollLeft();
            } else {
                mWorkspace.scrollRight();
            }
        }
        mEdgeAlarm.setAlarm(EDGE_SNAP_REPEAT_DELAY);
    }

    void cancelEdgeSnap() {
        mEdgeAlarm.cancelAlarm();
        mEdgeDirection = 0;
    }

    public void refreshIcons() {
        if (!mActive) return;
        boolean arranging = isArranging();
        mSelected.removeIf(view -> arranging || !isSelectable(view));
        mBadges.entrySet().removeIf(entry -> {
            if (!arranging && isSelectable(entry.getKey())) return false;
            entry.getValue().remove();
            return true;
        });
        for (int page = 0; page < mWorkspace.getPageCount(); page++) {
            CellLayout layout = (CellLayout) mWorkspace.getPageAt(page);
            ViewGroup children = layout.getShortcutsAndWidgets();
            for (int i = 0; i < children.getChildCount(); i++) {
                View child = children.getChildAt(i);
                if (isSelectable(child)) {
                    if (arranging) continue;
                    BubbleTextView icon = (BubbleTextView) child;
                    WorkspaceSelectionBadge badge = mBadges.get(icon);
                    if (badge == null) {
                        badge = new WorkspaceSelectionBadge(icon);
                        mBadges.put(icon, badge);
                        icon.getOverlay().add(badge);
                    }
                    badge.setSelected(mSelected.contains(icon));
                } else if (!mNonSelectableViews.containsKey(child)) {
                    mNonSelectableViews.put(child, new NonSelectableState(child));
                }
            }
        }
        updateToolbar();
    }

    public boolean startDrag(View view) {
        if (!mActive) return false;
        if (isAnyDragActive() || mFullscreenAnimator != null || !isSelectable(view)
                || isLocked()) return true;
        mSelected.add((BubbleTextView) view);
        refreshIcons();
        mDragged.clear();
        mDragged.add((BubbleTextView) view);
        for (BubbleTextView icon : mSelected) if (icon != view) mDragged.add(icon);
        mDragging = true;
        DragOptions options = new DragOptions();
        options.isWorkspaceBatchDrag = true;
        try {
            ItemLongClickListener.beginDrag(view, mLauncher, (ItemInfo) view.getTag(), options);
        } catch (RuntimeException e) {
            restoreDraggedViews();
            mDragging = false;
            mDragged.clear();
            updateToolbar();
            throw e;
        }
        return true;
    }

    public void onDragStart() {
        if (!mActive) return;
        if (!mDragging) mDraggingItem = true;
        for (BubbleTextView icon : mDragged) {
            CellLayout parent = parentLayout(icon);
            if (parent != null) parent.markCellsAsUnoccupiedForView(icon);
            icon.setVisibility(View.INVISIBLE);
        }
        setControlsVisible(false);
        updateToolbar();
    }

    public void onDragEnd() {
        cancelEdgeSnap();
        if (!isAnyDragActive()) return;
        restoreDraggedViews();
        mDragged.clear();
        mDragging = mDraggingItem = false;
        if (mActive && !mClosing) {
            setControlsVisible(true);
            refreshIcons();
        }
    }

    public void onDropCompleted() {
        restoreDraggedViews();
    }

    private void restoreDraggedViews() {
        for (BubbleTextView icon : mDragged) {
            CellLayout parent = parentLayout(icon);
            if (parent != null) {
                parent.markCellsAsOccupiedForView(icon);
                icon.setVisibility(View.VISIBLE);
            }
        }
    }

    public void onItemsRemoved(Predicate<ItemInfo> matcher) {
        if (!mActive) return;
        if (mDragged.stream().anyMatch(v -> matcher.test((ItemInfo) v.getTag()))) {
            mLauncher.getDragController().cancelDrag();
        }
        mSelected.removeIf(v -> matcher.test((ItemInfo) v.getTag()));
        mWorkspace.post(this::refreshIcons);
    }

    void onFolderActionCompleted() {
        mSelected.clear();
        refreshIcons();
    }

    void onPagesChanged() {
        if (mActive && mStrip != null) mStrip.post(this::updateToolbar);
    }

    int[][] previewPageDrop(CellLayout target) {
        int[][] positions = mDragging ? plan(target, mDragged, 0, 0) : null;
        if (positions == null) return null;
        int[][] cells = new int[positions.length][];
        for (int i = 0; i < positions.length; i++) {
            cells[i] = new int[] {positions[i][0], positions[i][1],
                    mLastSpans[i][0], mLastSpans[i][1]};
        }
        return cells;
    }

    boolean canDropOnPage(CellLayout target) {
        if (previewPageDrop(target) != null) return true;
        showNoSpace();
        return false;
    }

    int[][] dropOnPage(CellLayout target) {
        int[][] cells = previewPageDrop(target);
        if (cells == null) {
            showNoSpace();
            return null;
        }
        if (!move(target, new ArrayList<>(mDragged), 0, 0, false)) return null;
        return cells;
    }

    private void removeSelected() {
        if (mDragging || mSelected.isEmpty() || mLauncher.isWorkspaceLocked()
                || LauncherPrefs.WORKSPACE_LOCK.get(mLauncher)) return;
        ArrayList<BubbleTextView> icons = new ArrayList<>(mSelected);
        icons.removeIf(icon -> !isSelectable(icon));
        if (icons.isEmpty()) return;
        ModelWriter writer = mLauncher.getModelWriter();
        IntSet pages = new IntSet();
        writer.prepareToUndoDelete();
        for (BubbleTextView icon : icons) {
            ItemInfo info = (ItemInfo) icon.getTag();
            pages.add(info.screenId);
            mLauncher.removeItem(icon, info, true, "batch edit remove");
        }
        mSelected.clear();
        refreshIcons();
        Snackbar.show(mLauncher, R.string.item_removed, R.string.undo, writer::commitDelete,
                () -> {
                    mLauncher.setPagesToBindSynchronously(pages);
                    writer.abortDelete();
                });
    }

    private int[][] plan(CellLayout target, List<BubbleTextView> icons, int x, int y) {
        if (target == null || mWorkspace.indexOfChild(target) < 0 || icons.isEmpty()
                || mLauncher.isWorkspaceLocked() || LauncherPrefs.WORKSPACE_LOCK.get(mLauncher)) {
            return null;
        }
        GridOccupancy occupied = new GridOccupancy(target.getCountX(), target.getCountY());
        target.getOccupied().copyTo(occupied);
        int[][] spans = new int[icons.size()][2];
        for (int i = 0; i < icons.size(); i++) {
            BubbleTextView icon = icons.get(i);
            if (!isSelectable(icon)) return null;
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) icon.getLayoutParams();
            ItemInfo info = (ItemInfo) icon.getTag();
            if (lp.cellHSpan != info.spanX || lp.cellVSpan != info.spanY) return null;
            if (parentLayout(icon) == target) {
                occupied.markCells(lp.getCellX(), lp.getCellY(), lp.cellHSpan, lp.cellVSpan, false);
            }
            spans[i][0] = lp.cellHSpan;
            spans[i][1] = lp.cellVSpan;
        }
        int panelBoundary = target instanceof MultipageCellLayout ? target.getCountX() / 2 : 0;
        if (x != mLastX || y != mLastY || panelBoundary != mLastPanelBoundary
                || !Arrays.deepEquals(occupied.cells, mLastOccupied)
                || !Arrays.deepEquals(spans, mLastSpans)) {
            mLastOccupied = occupied.cells;
            mLastSpans = spans;
            mLastX = x;
            mLastY = y;
            mLastPanelBoundary = panelBoundary;
            mLastPositions = WorkspaceBatchPlacement.findSpace(occupied.cells, spans, x, y,
                    panelBoundary);
        }
        return mLastPositions;
    }

    public void visualizeDrop(CellLayout target, float x, float y, DropTarget.DragObject drag) {
        if (mWorkspace.isFreeformLayout(target)) {
            target.clearDragOutlines();
            return;
        }
        int[] cell = new int[2];
        target.pointToCellExact((int) x, (int) y, cell);
        int[][] positions = plan(target, mDragged, cell[0], cell[1]);
        if (positions == null) {
            target.clearDragOutlines();
        } else {
            ItemInfo first = (ItemInfo) mDragged.get(0).getTag();
            target.visualizeDropLocation(positions[0][0], positions[0][1],
                    first.spanX, first.spanY, drag);
        }
    }

    public boolean canDrop(CellLayout target, float x, float y) {
        if (target == null || mWorkspace.indexOfChild(target) < 0) return false;
        if (mWorkspace.isFreeformLayout(target)) return canDropFreeform(target);
        int[] cell = new int[2];
        target.pointToCellExact((int) x, (int) y, cell);
        if (plan(target, mDragged, cell[0], cell[1]) != null) return true;
        showNoSpace();
        return false;
    }

    public void drop(CellLayout target, float x, float y, DropTarget.DragObject drag) {
        drag.deferDragViewCleanupPostAnimation = false;
        if (mWorkspace.isFreeformLayout(target)) {
            dropFreeform(target, drag);
            return;
        }
        int[] cell = new int[2];
        target.pointToCellExact((int) x, (int) y, cell);
        move(target, new ArrayList<>(mDragged), cell[0], cell[1], true);
    }

    private void moveToCurrentPage() {
        if (mDragging || !mWorkspace.isFinishedSwitchingState()
                || mWorkspace.isPageInTransition()) return;
        move((CellLayout) mWorkspace.getPageAt(mWorkspace.getNextPage()),
                new ArrayList<>(mSelected), 0, 0, true);
    }

    private boolean move(CellLayout target, ArrayList<BubbleTextView> icons, int x, int y,
            boolean snap) {
        int[][] positions = plan(target, icons, x, y);
        if (positions == null) {
            showNoSpace();
            return false;
        }
        if (Workspace.EXTRA_EMPTY_SCREEN_IDS.contains(mWorkspace.getCellLayoutId(target))) {
            mWorkspace.commitExtraEmptyScreens();
        }
        int screenId = mWorkspace.getCellLayoutId(target);
        if (screenId < 0) return false;

        for (BubbleTextView icon : icons) parentLayout(icon).removeView(icon);
        ArrayList<ItemInfo> items = new ArrayList<>(icons.size());
        for (int i = 0; i < icons.size(); i++) {
            BubbleTextView icon = icons.get(i);
            ItemInfo info = (ItemInfo) icon.getTag();
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) icon.getLayoutParams();
            lp.useTmpCoords = false;
            lp.setTmpCellX(positions[i][0]);
            lp.setTmpCellY(positions[i][1]);
            mWorkspace.addInScreen(icon, CONTAINER_DESKTOP, screenId,
                    positions[i][0], positions[i][1], info.spanX, info.spanY);
            target.onDropChild(icon);
            icon.setVisibility(View.VISIBLE);
            info.cellX = positions[i][0];
            info.cellY = positions[i][1];
            items.add(info);
        }
        mLauncher.getModelWriter().moveItemsInDatabase(items, CONTAINER_DESKTOP, screenId);
        if (snap) mWorkspace.snapToPage(mWorkspace.indexOfChild(target));
        mSelected.clear();
        refreshIcons();
        mWorkspace.announceForAccessibility(mLauncher.getResources().getQuantityString(
                R.plurals.batch_edit_moved, icons.size(), icons.size()));
        return true;
    }

    private void updateToolbar() {
        if (!mActive || mToolbar == null) return;
        int count = mSelected.size();
        mCount.setText(count == 0 ? mLauncher.getString(R.string.batch_edit_select_apps)
                : mLauncher.getResources().getQuantityString(R.plurals.batch_edit_count, count, count));
        mMove.setEnabled(count > 0 && !mDragging);
        mFolders.setEnabled(!mDragging);
        mRemove.setEnabled(count > 0 && !mDragging);
        updateFreeformPanel();
        mStrip.refresh();
    }

    private void updateFreeformPanel() {
        boolean enabled = isFreeformEnabled();
        if (mFreeformSwitch.isChecked() != enabled) mFreeformSwitch.setChecked(enabled);
        BubbleTextView resizable = null;
        for (BubbleTextView icon : mSelected) {
            if (!icon.isMultiSpan()) {
                resizable = icon;
                break;
            }
        }
        if (mFullscreenFreeformSwitch.isChecked() != enabled) {
            mFullscreenFreeformSwitch.setChecked(enabled);
        }
        boolean canEdit = enabled && !mDragging;
        mFreeformSize.setEnabled(canEdit && resizable != null);
        mFreeformReset.setEnabled(canEdit);
        if (mSizeStarts.isEmpty()) {
            float scale = enabled && resizable != null
                    && ((ItemInfo) resizable.getTag()).freeform != null
                    ? ((ItemInfo) resizable.getTag()).freeform.getScale() : 1f;
            mFreeformSize.setProgress(Math.round(scale * 100) - MIN_SIZE_PERCENT);
        }
        updateSizeLabel();
    }

    private void updateSizeLabel() {
        if (mFreeformSizeLabel == null) return;
        String size = mLauncher.getString(R.string.freeform_size_percent,
                mFreeformSize.getProgress() + MIN_SIZE_PERCENT);
        mFreeformSizeLabel.setText(size);
        mFreeformSize.setStateDescription(size);
    }

    private void showNoSpace() {
        Toast.makeText(mLauncher, R.string.batch_edit_no_space, Toast.LENGTH_SHORT).show();
    }

    private static CellLayout parentLayout(View view) {
        return view.getParent() instanceof ShortcutAndWidgetContainer container
                && container.getParent() instanceof CellLayout layout ? layout : null;
    }

    private int dp(int value) {
        return Math.round(value * mLauncher.getResources().getDisplayMetrics().density);
    }

    private static final class SizeStart {
        final FreeformPlacement placement;
        final float[] center;
        final float iconSize;

        SizeStart(FreeformPlacement placement, float[] center, float iconSize) {
            this.placement = placement;
            this.center = center;
            this.iconSize = iconSize;
        }
    }

    private static final class NonSelectableState {
        private final int accessibility;
        private final int focusable;
        private final boolean focusableInTouchMode;
        private final int descendants;

        NonSelectableState(View view) {
            accessibility = view.getImportantForAccessibility();
            focusable = view.getFocusable();
            focusableInTouchMode = view.isFocusableInTouchMode();
            descendants = view instanceof ViewGroup group ? group.getDescendantFocusability() : 0;
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            view.setFocusable(false);
            if (view instanceof ViewGroup group) {
                group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
        }

        void restore(View view) {
            view.setImportantForAccessibility(accessibility);
            view.setFocusableInTouchMode(focusableInTouchMode);
            view.setFocusable(focusable);
            if (view instanceof ViewGroup group) group.setDescendantFocusability(descendants);
        }
    }

    public DragPreviewProvider createDragPreview(View view) {
        return new DragPreviewProvider(view) {
            @Override
            public Drawable createDrawable() {
                Drawable base = super.createDrawable();
                if (isArranging()) return base;
                int width = base.getIntrinsicWidth();
                int height = base.getIntrinsicHeight();
                Bitmap bitmap = BitmapRenderer.createHardwareBitmap(width, height, canvas -> {
                    base.setBounds(0, 0, width, height);
                    base.draw(canvas);
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    float radius = Math.min(dp(12), Math.min(width, height) / 3f);
                    float cx = width - radius;
                    float cy = radius;
                    int accent = Themes.getAttrColor(mLauncher, android.R.attr.colorAccent);
                    paint.setColor(accent);
                    canvas.drawCircle(cx, cy, radius, paint);
                    paint.setColor(Color.luminance(accent) > 0.5f ? Color.BLACK : Color.WHITE);
                    paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(radius * (mDragged.size() >= 100 ? 0.85f : 1.15f));
                    canvas.drawText(Integer.toString(mDragged.size()), cx,
                            cy - (paint.ascent() + paint.descent()) / 2, paint);
                });
                return bitmap == null ? base : new FastBitmapDrawable(bitmap);
            }
        };
    }
}
