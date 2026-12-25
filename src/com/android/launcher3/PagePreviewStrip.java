/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.dragndrop.DragOptions;
import com.android.launcher3.dragndrop.DraggableView;
import com.android.launcher3.util.Themes;

public class PagePreviewStrip extends HorizontalScrollView implements DropTarget {
    private static final int ITEM_WIDTH_DP = 44;
    private static final int ITEM_HEIGHT_DP = 60;
    private static final int ITEM_MARGIN_DP = 4;
    private static final int SCROLL_ZONE_DP = 22;
    private static final int MAX_SNAP_DURATION = 1300;
    private static final int HOVER_SNAP_DELAY = 600;
    private static final int SCROLL_DELAY = 500;
    private static final int DROP_DURATION = 300;
    private static final float DROP_ALPHA = 0.3f;
    private static final float PRESS_SCALE = 0.9f;
    private static final int PRESS_DURATION = 200;
    private static final int STROKE_IN_DURATION = 280;
    private static final int STROKE_OUT_DURATION = 150;
    private static final float CELL_SIZE_FACTOR = 0.067f;
    private static final int CELL_NORMAL_ALPHA = 51;
    private static final int CELL_FOCUSED_ALPHA = 255;
    private static final int DROP_PREVIEW_ALPHA = 154;
    private static final int FULL_COLOR = 0xFF772C2D;
    private static final Interpolator STROKE_INTERPOLATOR =
            new PathInterpolator(0.33f, 0f, 0.67f, 1f);

    private final Launcher mLauncher;
    private final LinearLayout mRow;
    private final Alarm mSnapAlarm = new Alarm();
    private final Alarm mScrollAlarm = new Alarm();
    private WorkspaceBatchEditor mEditor;
    private Thumbnail mDragTarget;
    private int mScrollDirection;
    private int mRevealedPage = -1;
    private boolean mPendingReveal;
    private boolean mDarkText;
    private int mAccentColor;

    public PagePreviewStrip(Context context, AttributeSet attrs) {
        super(context, attrs);
        mLauncher = Launcher.getLauncher(context);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
        mRow = new LinearLayout(context);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        mRow.setGravity(Gravity.CENTER);
        addView(mRow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        mSnapAlarm.setOnAlarmListener(alarm -> {
            if (mDragTarget != null && mEditor != null && mEditor.isDragging()) {
                mLauncher.getWorkspace().snapToPage(mDragTarget.mPage);
            }
        });
        mScrollAlarm.setOnAlarmListener(alarm -> scrollStep());
    }

    void bind(WorkspaceBatchEditor editor) {
        mEditor = editor;
        mRevealedPage = -1;
        mPendingReveal = true;
        refresh();
    }

    void unbind() {
        setDragTarget(null);
        mSnapAlarm.cancelAlarm();
        mScrollAlarm.cancelAlarm();
        mScrollDirection = 0;
        mEditor = null;
    }

    void refresh() {
        if (mEditor == null) return;
        Workspace<?> workspace = mLauncher.getWorkspace();
        int count = workspace.getPageCount();
        while (mRow.getChildCount() > count) {
            View removed = mRow.getChildAt(mRow.getChildCount() - 1);
            if (removed == mDragTarget) setDragTarget(null);
            mRow.removeView(removed);
        }
        while (mRow.getChildCount() < count) {
            mRow.addView(new Thumbnail(getContext()));
        }
        mDarkText = Themes.getAttrBoolean(mLauncher, R.attr.isWorkspaceDarkText);
        mAccentColor = Themes.getAttrColor(mLauncher, android.R.attr.colorAccent);
        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        int width = dp(landscape ? ITEM_HEIGHT_DP : ITEM_WIDTH_DP);
        int height = dp(landscape ? ITEM_WIDTH_DP : ITEM_HEIGHT_DP);
        int first = workspace.getLeftmostVisiblePageForIndex(workspace.getNextPage());
        int panels = workspace.getPanelCount();
        for (int i = 0; i < count; i++) {
            Thumbnail thumbnail = (Thumbnail) mRow.getChildAt(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) thumbnail.getLayoutParams();
            if (lp.width != width || lp.height != height) {
                lp.width = width;
                lp.height = height;
                lp.leftMargin = lp.rightMargin = dp(ITEM_MARGIN_DP);
                thumbnail.setLayoutParams(lp);
            }
            thumbnail.bind((CellLayout) workspace.getPageAt(i), i, count,
                    i >= first && i < first + panels);
        }
        if (first != mRevealedPage) {
            mRevealedPage = first;
            if (!mPendingReveal) reveal(first, true);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (mPendingReveal && mRevealedPage >= 0 && getWidth() > 0) {
            mPendingReveal = false;
            reveal(mRevealedPage, false);
        }
    }

    private void reveal(int page, boolean animate) {
        View child = mRow.getChildAt(page);
        if (child == null || getWidth() == 0) return;
        int x = Math.max(0, mRow.getLeft() + child.getLeft() + child.getWidth() / 2
                - getWidth() / 2);
        if (animate) {
            smoothScrollTo(x, 0);
        } else {
            scrollTo(x, 0);
        }
    }

    private void onThumbnailClick(Thumbnail thumbnail) {
        Workspace<?> workspace = mLauncher.getWorkspace();
        if (mEditor == null || mEditor.isDragging() || thumbnail.mPage >= workspace.getPageCount()
                || !workspace.isFinishedSwitchingState()) {
            return;
        }
        int distance = Math.abs(thumbnail.mPage - workspace.getNextPage());
        int duration = Math.min(Math.max(0, distance - 1) * 100
                + workspace.getSnapAnimationDuration(), MAX_SNAP_DURATION);
        workspace.snapToPage(thumbnail.mPage, duration);
        refresh();
    }

    @Override
    public boolean acceptsWorkspaceBatchDrag() {
        return true;
    }

    @Override
    public boolean isDropEnabled() {
        return mEditor != null && mEditor.isDragging() && isShown()
                && mLauncher.getWorkspace().isFinishedSwitchingState();
    }

    @Override
    public void getHitRectRelativeToDragLayer(Rect outRect) {
        mLauncher.getDragLayer().getDescendantRectRelativeToSelf(this, outRect);
    }

    @Override
    public void onDragEnter(DragObject dragObject) {
        setDragTarget(findThumbnail(dragObject.x));
    }

    @Override
    public void onDragOver(DragObject dragObject) {
        setDragTarget(findThumbnail(dragObject.x));
        updateEdgeScroll(dragObject.x - getScrollX());
    }

    @Override
    public void onDragExit(DragObject dragObject) {
        setDragTarget(null);
        mScrollAlarm.cancelAlarm();
        mScrollDirection = 0;
    }

    @Override
    public boolean acceptDrop(DragObject dragObject) {
        Thumbnail target = findThumbnail(dragObject.x);
        return target != null && mEditor != null && mEditor.canDropOnPage(target.mLayout);
    }

    @Override
    public void onDrop(DragObject dragObject, DragOptions options) {
        Thumbnail target = findThumbnail(dragObject.x);
        int[][] cells = target == null || mEditor == null
                ? null : mEditor.dropOnPage(target.mLayout);
        if (cells == null || cells.length == 0 || dragObject.dragView == null) {
            dragObject.deferDragViewCleanupPostAnimation = false;
            return;
        }
        int[] cell = cells[0];
        RectF rect = new RectF();
        if (!target.prepareGrid()) {
            dragObject.deferDragViewCleanupPostAnimation = false;
            return;
        }
        target.cellRect(cell[0], cell[1], cell[2], cell[3], rect);
        float[] center = {rect.centerX(), rect.centerY()};
        DragLayer dragLayer = mLauncher.getDragLayer();
        float scale = dragLayer.getDescendantCoordRelativeToSelf(target, center);
        int width = dragObject.dragView.getMeasuredWidth();
        int height = dragObject.dragView.getMeasuredHeight();
        float finalScale = rect.width() * scale / Math.max(1, width);
        Rect to = new Rect(Math.round(center[0] - width / 2f),
                Math.round(center[1] - height / 2f), 0, 0);
        to.right = to.left + width;
        to.bottom = to.top + height;
        dragLayer.animateView(dragObject.dragView, to, DROP_ALPHA, finalScale, finalScale,
                DROP_DURATION, new DecelerateInterpolator(2f), target::invalidate,
                DragLayer.ANIMATION_END_DISAPPEAR, null);
    }

    @Override
    public void prepareAccessibilityDrop() {
    }

    private Thumbnail findThumbnail(int x) {
        int rowX = x - mRow.getLeft();
        int margin = dp(ITEM_MARGIN_DP);
        for (int i = 0; i < mRow.getChildCount(); i++) {
            View child = mRow.getChildAt(i);
            if (rowX >= child.getLeft() - margin && rowX < child.getRight() + margin) {
                return (Thumbnail) child;
            }
        }
        return null;
    }

    private void setDragTarget(Thumbnail target) {
        if (target == mDragTarget) return;
        if (mDragTarget != null) mDragTarget.setDropState(false, null);
        mDragTarget = target;
        mSnapAlarm.cancelAlarm();
        if (target != null && mEditor != null) {
            int[][] preview = mEditor.previewPageDrop(target.mLayout);
            target.setDropState(preview == null, preview);
            target.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            mSnapAlarm.setAlarm(HOVER_SNAP_DELAY);
        }
    }

    private void updateEdgeScroll(int x) {
        int zone = dp(SCROLL_ZONE_DP);
        int direction = x < zone && canScrollHorizontally(-1) ? -1
                : x > getWidth() - zone && canScrollHorizontally(1) ? 1 : 0;
        if (direction != mScrollDirection) {
            mScrollDirection = direction;
            mScrollAlarm.cancelAlarm();
            if (direction != 0) mScrollAlarm.setAlarm(SCROLL_DELAY);
        }
    }

    private void scrollStep() {
        if (mScrollDirection == 0 || mEditor == null || !mEditor.isDragging()) return;
        smoothScrollBy(mScrollDirection * dp(ITEM_WIDTH_DP + 2 * ITEM_MARGIN_DP), 0);
        mScrollAlarm.setAlarm(SCROLL_DELAY);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class Thumbnail extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private final RectF mCellRect = new RectF();
        private final float[] mCenter = new float[2];
        private final float mRadius = dp(8);
        private final float mStrokeWidth = dp(2);
        private final float mCellRadius = dp(1);
        private final float mWidgetRadius = dp(3);
        private CellLayout mLayout;
        private int mPage;
        private boolean mCurrent;
        private boolean mBound;
        private boolean mFull;
        private int[][] mPreview;
        private float mStroke;
        private ValueAnimator mStrokeAnimator;
        private float mCellSize;
        private float mPadX;
        private float mPadY;
        private float mGapX;
        private float mGapY;

        Thumbnail(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> onThumbnailClick(this));
            setLayoutParams(new LinearLayout.LayoutParams(0, 0));
        }

        void bind(CellLayout layout, int page, int count, boolean current) {
            mLayout = layout;
            mPage = page;
            setContentDescription(getContext().getString(R.string.workspace_scroll_format,
                    page + 1, count));
            setSelected(current);
            if (!mBound || current != mCurrent) {
                mCurrent = current;
                animateStroke(current, mBound);
            }
            mBound = true;
            invalidate();
        }

        void setDropState(boolean full, int[][] preview) {
            mFull = full;
            mPreview = preview;
            invalidate();
        }

        private void animateStroke(boolean show, boolean animate) {
            if (mStrokeAnimator != null) mStrokeAnimator.cancel();
            float target = show ? 1f : 0f;
            if (!animate) {
                mStroke = target;
                return;
            }
            mStrokeAnimator = ValueAnimator.ofFloat(mStroke, target);
            mStrokeAnimator.setDuration(show ? STROKE_IN_DURATION : STROKE_OUT_DURATION);
            mStrokeAnimator.setInterpolator(STROKE_INTERPOLATOR);
            mStrokeAnimator.addUpdateListener(anim -> {
                mStroke = (float) anim.getAnimatedValue();
                invalidate();
            });
            mStrokeAnimator.start();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN ->
                        animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                                .setDuration(PRESS_DURATION).start();
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        animate().scaleX(1f).scaleY(1f).setDuration(PRESS_DURATION).start();
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (mStrokeAnimator != null) mStrokeAnimator.cancel();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int width = getWidth();
            int height = getHeight();
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mFull ? FULL_COLOR : mDarkText ? 0x26000000 : 0x26FFFFFF);
            mRect.set(0, 0, width, height);
            canvas.drawRoundRect(mRect, mRadius, mRadius, mPaint);
            if (mStroke > 0f) {
                float half = mStrokeWidth / 2f;
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(mStrokeWidth);
                mPaint.setColor(mDarkText ? Color.BLACK : Color.WHITE);
                mPaint.setAlpha(Math.round(255 * mStroke));
                mRect.set(half, half, width - half, height - half);
                canvas.drawRoundRect(mRect, mRadius - half, mRadius - half, mPaint);
                mPaint.setStyle(Paint.Style.FILL);
            }
            if (!prepareGrid()) return;
            int cellColor = mDarkText ? Color.BLACK : Color.WHITE;
            ShortcutAndWidgetContainer children = mLayout.getShortcutsAndWidgets();
            for (int i = 0; i < children.getChildCount(); i++) {
                View child = children.getChildAt(i);
                if (child.getVisibility() != VISIBLE || child.getAlpha() == 0f
                        || !(child.getLayoutParams() instanceof CellLayoutLayoutParams lp)) {
                    continue;
                }
                if (mEditor != null && mEditor.isSelected(child)) {
                    mPaint.setColor(mAccentColor);
                } else {
                    mPaint.setColor(cellColor);
                    mPaint.setAlpha(mCurrent ? CELL_FOCUSED_ALPHA : CELL_NORMAL_ALPHA);
                }
                if (lp.isFreeform) {
                    drawFreeform(canvas, children, child, lp);
                } else {
                    drawCell(canvas, lp.getCellX(), lp.getCellY(), lp.cellHSpan, lp.cellVSpan);
                }
            }
            if (mPreview != null) {
                mPaint.setColor(mAccentColor);
                mPaint.setAlpha(DROP_PREVIEW_ALPHA);
                for (int[] cell : mPreview) drawCell(canvas, cell[0], cell[1], cell[2], cell[3]);
            }
        }

        private void drawFreeform(Canvas canvas, ShortcutAndWidgetContainer container,
                View child, CellLayoutLayoutParams lp) {
            container.getVisualCenter(child, mCenter);
            float scaleX = (getWidth() - 2 * mPadX) / container.getGridWidth();
            float scaleY = (getHeight() - 2 * mPadY) / container.getGridHeight();
            boolean large = lp.cellHSpan > 1 || lp.cellVSpan > 1
                    || child instanceof DraggableView view
                            && view.getViewType() == DraggableView.DRAGGABLE_WIDGET;
            float halfWidth = (large ? Math.max(mCellSize, lp.width * lp.freeformScale * scaleX)
                    : mCellSize) / 2f;
            float halfHeight = (large ? Math.max(mCellSize, lp.height * lp.freeformScale * scaleY)
                    : mCellSize) / 2f;
            float centerX = mPadX + mCenter[0] * scaleX;
            float centerY = mPadY + mCenter[1] * scaleY;
            mCellRect.set(centerX - halfWidth, centerY - halfHeight,
                    centerX + halfWidth, centerY + halfHeight);
            float radius = large ? mWidgetRadius : mCellRadius;
            canvas.save();
            canvas.rotate(lp.freeformRotation, centerX, centerY);
            canvas.drawRoundRect(mCellRect, radius, radius, mPaint);
            canvas.restore();
        }

        private void drawCell(Canvas canvas, int x, int y, int spanX, int spanY) {
            cellRect(x, y, spanX, spanY, mCellRect);
            float radius = spanX > 1 && spanY > 1 ? mWidgetRadius : mCellRadius;
            canvas.drawRoundRect(mCellRect, radius, radius, mPaint);
        }

        void cellRect(int x, int y, int spanX, int spanY, RectF out) {
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
                x = mLayout.getCountX() - x - spanX;
            }
            float left = mPadX + x * (mCellSize + mGapX);
            float top = mPadY + y * (mCellSize + mGapY);
            out.set(left, top, left + spanX * mCellSize + (spanX - 1) * mGapX,
                    top + spanY * mCellSize + (spanY - 1) * mGapY);
        }

        boolean prepareGrid() {
            int width = getWidth();
            int height = getHeight();
            if (mLayout == null || width <= 0 || height <= 0) return false;
            int countX = Math.max(1, mLayout.getCountX());
            int countY = Math.max(1, mLayout.getCountY());
            float minGap = dp(2);
            float size = Math.max(dp(2), CELL_SIZE_FACTOR * mLauncher.getDeviceProfile()
                    .getWorkspaceIconProfile().getIconSizePx());
            size = Math.min(size, Math.min((width - (countX - 1) * minGap) / countX,
                    (height - (countY - 1) * minGap) / countY));
            if (size <= 0f) return false;
            mCellSize = size;
            mPadX = fitPadding(width, countX, dp(7), minGap);
            mPadY = fitPadding(height, countY, dp(6.67f), minGap);
            mGapX = countX > 1 ? (width - 2 * mPadX - countX * size) / (countX - 1) : 0f;
            mGapY = countY > 1 ? (height - 2 * mPadY - countY * size) / (countY - 1) : 0f;
            if (countX == 1) mPadX = (width - size) / 2f;
            if (countY == 1) mPadY = (height - size) / 2f;
            return true;
        }

        private float fitPadding(int length, int count, float padding, float minGap) {
            float content = count * mCellSize + (count - 1) * minGap;
            while (padding > 0f && 2 * padding + content > length) padding -= minGap;
            return Math.max(0f, padding);
        }
    }
}
