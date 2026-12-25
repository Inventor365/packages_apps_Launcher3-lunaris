/*
 * Copyright (C) 2008 The Android Open Source Project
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

import static android.view.MotionEvent.ACTION_DOWN;

import static com.android.launcher3.CellLayout.FOLDER;
import static com.android.launcher3.CellLayout.HOTSEAT;
import static com.android.launcher3.CellLayout.WORKSPACE;
import static com.android.launcher3.util.MultiTranslateDelegate.INDEX_BUBBLE_ADJUSTMENT_ANIM;
import static com.android.launcher3.util.MultiTranslateDelegate.INDEX_WIDGET_CENTERING;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Trace;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.android.launcher3.CellLayout.ContainerType;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.celllayout.FreeformPlacement;
import com.android.launcher3.config.FeatureFlags;
import com.android.launcher3.dragndrop.DraggableView;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.android.launcher3.widget.NavigableAppWidgetHostView;
import com.android.launcher3.widget.WidgetStackView;
import com.android.launcher3.widget.util.WidgetSizeHandler;

public class ShortcutAndWidgetContainer extends ViewGroup implements FolderIcon.FolderIconParent {
    static final String TAG = "ShortcutAndWidgetContainer";

    private static final int WIDGET_LAYER_MANUAL = 1 << 0;
    private static final int WIDGET_LAYER_PARENT_ALPHA = 1 << 1;

    // These are temporary variables to prevent having to allocate a new object just to
    // return an (x, y) value from helper functions. Do NOT use them to maintain other state.
    private final int[] mTmpCellXY = new int[2];

    @ContainerType
    private final int mContainerType;
    private final WallpaperManager mWallpaperManager;

    @Nullable private IconLandingImpact<View> mLandingImpact;

    private int mCellWidth;
    private int mCellHeight;
    private Point mBorderSpace;

    private int mCountX;
    private int mCountY;

    private final ActivityContext mActivity;
    private boolean mInvertIfRtl = false;
    public boolean mHasOnLayoutBeenCalled = false;
    private int mWidgetLayerEnabledMask = 0;
    private boolean mFreeformEnabled = false;
    private int[] mFreeformDrawingOrder = new int[0];
    private float[] mFreeformAreas = new float[0];
    private final float[] mTmpFreeformPoint = new float[2];
    private final Rect mTmpFreeformBounds = new Rect();

    @Nullable
    private TranslationProvider mTranslationProvider = null;

    public ShortcutAndWidgetContainer(Context context, @ContainerType int containerType) {
        super(context);
        mActivity = ActivityContext.lookupContext(context);
        mWallpaperManager = WallpaperManager.getInstance(context);
        mContainerType = containerType;
        setClipChildren(false);
        if (containerType == WORKSPACE) {
            setFreeformEnabled(LauncherPrefs.FREEFORM_LAYOUT.get(context));
        }
    }

    public boolean isFreeformEnabled() {
        return mFreeformEnabled;
    }

    void setFreeformEnabled(boolean enabled) {
        enabled &= mContainerType == WORKSPACE && !FeatureFlags.FOLDABLE_SINGLE_PAGE.get();
        if (mFreeformEnabled == enabled) return;
        mFreeformEnabled = enabled;
        mFreeformDrawingOrder = new int[0];
        setChildrenDrawingOrderEnabled(enabled);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getTag() instanceof ItemInfo info && info.freeform != null) {
                child.requestLayout();
            }
        }
        requestLayout();
        invalidate();
    }

    public int getGridWidth() {
        return Math.max(1, mCountX * mCellWidth + (mCountX - 1) * mBorderSpace.x);
    }

    public int getGridHeight() {
        return Math.max(1, mCountY * mCellHeight + (mCountY - 1) * mBorderSpace.y);
    }

    @Nullable
    private FreeformPlacement getFreeformPlacement(View child) {
        return mFreeformEnabled && child.getTag() instanceof ItemInfo info
                && info.container == LauncherSettings.Favorites.CONTAINER_DESKTOP
                ? info.freeform : null;
    }

    private static boolean isResizableIcon(View child) {
        return child instanceof BubbleTextView icon && !icon.isMultiSpan();
    }

    private void applyFreeformPlacement(View child, CellLayoutLayoutParams lp) {
        FreeformPlacement placement = getFreeformPlacement(child);
        float scale = placement == null || isWidget(child) || isResizableIcon(child)
                ? 1f : placement.getScale();
        if (lp.freeformScale != scale && child instanceof Reorderable reorderable) {
            lp.freeformScale = scale;
            reorderable.setReorderBounceScale(scale);
        }
        float rotation = placement == null ? 0f : placement.getRotation();
        if (lp.freeformRotation != rotation) {
            lp.freeformRotation = rotation;
            child.setRotation(rotation);
            if (rotation == 0f) child.resetPivot();
        }
        if (placement == null || !lp.isLockedToGrid) return;

        int gridWidth = getGridWidth();
        int gridHeight = getGridHeight();
        float centerX = placement.getCenterX() * gridWidth;
        float centerY = placement.getCenterY() * gridHeight;
        if (isWidget(child)) {
            PointF widgetScale = mActivity.getDeviceProfile()
                    .getAppWidgetScale((ItemInfo) child.getTag());
            if (placement.hasSize()) {
                lp.width = Math.max(1,
                        Math.round(placement.getWidth() * gridWidth / widgetScale.x));
                lp.height = Math.max(1,
                        Math.round(placement.getHeight() * gridHeight / widgetScale.y));
            }
            float width = lp.width * widgetScale.x;
            float height = lp.height * widgetScale.y;
            lp.x = Math.round(clampCenter(centerX,
                    placement.boundingWidth(width, height), gridWidth) - width / 2f);
            lp.y = Math.round(clampCenter(centerY,
                    placement.boundingHeight(width, height), gridHeight) - height / 2f);
            return;
        }

        float width = lp.width * scale;
        float height = lp.height * scale;
        if (lp.cellHSpan == 1 && lp.cellVSpan == 1) {
            int defaultIconSize = mActivity.getDeviceProfile()
                    .getWorkspaceIconProfile().getIconSizePx();
            float iconSize = child instanceof BubbleTextView icon
                    && child.getTag() instanceof ItemInfoWithIcon info
                    ? icon.getIconSizeForItem(info) : defaultIconSize * scale;
            float labelHeight = Math.max(0, getCellContentHeight() - defaultIconSize) * scale;
            width = Math.min(width, iconSize);
            height = Math.min(height, iconSize + labelHeight);
        }
        lp.x = Math.round(clampCenter(centerX,
                placement.boundingWidth(width, height), gridWidth) - lp.width / 2f);
        lp.y = Math.round(clampCenter(centerY,
                placement.boundingHeight(width, height), gridHeight) - lp.height / 2f);
    }

    void updateRotationPivot(View child) {
        if (isWidget(child) || !(child instanceof DraggableView draggable)) return;
        draggable.getWorkspaceVisualDragBounds(mTmpFreeformBounds);
        child.setPivotX(mTmpFreeformBounds.exactCenterX());
        child.setPivotY(mTmpFreeformBounds.exactCenterY());
    }

    private static float clampCenter(float center, float size, int available) {
        float half = size / 2f;
        if (size >= available) return available / 2f;
        return Math.max(half, Math.min(center, available - half));
    }

    private void getLayoutCenter(View child, float[] out) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        float width = lp.width;
        float height = lp.height;
        if (isWidget(child)) {
            PointF scale = mActivity.getDeviceProfile()
                    .getAppWidgetScale((ItemInfo) child.getTag());
            width *= scale.x;
            height *= scale.y;
        }
        out[0] = lp.x + width / 2f;
        out[1] = lp.y + height / 2f;
    }

    private void addVisualOffset(View child, float direction, float[] point) {
        if (isWidget(child) || !(child instanceof DraggableView draggable)) return;
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        Rect bounds = mTmpFreeformBounds;
        draggable.getWorkspaceVisualDragBounds(bounds);
        float scale = lp.freeformRotation == 0f ? lp.freeformScale : 1f;
        point[0] += direction * (bounds.exactCenterX() - lp.width / 2f) * scale;
        point[1] += direction * (bounds.exactCenterY() - lp.height / 2f) * scale;
    }

    public void getVisualCenter(View child, float[] out) {
        getLayoutCenter(child, out);
        addVisualOffset(child, 1f, out);
    }

    float getVisualSize(View child) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        if (isWidget(child) || !(child instanceof DraggableView draggable)) {
            return (float) Math.sqrt((double) lp.width * lp.height);
        }
        draggable.getWorkspaceVisualDragBounds(mTmpFreeformBounds);
        return mTmpFreeformBounds.width() * lp.freeformScale;
    }

    public FreeformPlacement createPlacement(float centerX, float centerY) {
        return new FreeformPlacement(
                Utilities.boundToRange(centerX / getGridWidth(), 0f, 1f),
                Utilities.boundToRange(centerY / getGridHeight(), 0f, 1f));
    }

    public void invalidateReportedWidgetSize(View child) {
        if (child.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
            lp.reportedWidgetWidth = lp.reportedWidgetHeight = 0;
            child.requestLayout();
        }
    }

    private FreeformPlacement currentPlacement(View child) {
        FreeformPlacement placement = getFreeformPlacement(child);
        float[] center = mTmpFreeformPoint;
        getLayoutCenter(child, center);
        float x = Utilities.boundToRange(center[0] / getGridWidth(), 0f, 1f);
        float y = Utilities.boundToRange(center[1] / getGridHeight(), 0f, 1f);
        return placement == null ? new FreeformPlacement(x, y) : placement.withCenter(x, y);
    }

    public FreeformPlacement getOrCreatePlacement(View child) {
        FreeformPlacement placement = getFreeformPlacement(child);
        return placement == null ? currentPlacement(child) : placement;
    }

    public void setFreeformPlacement(View child, @Nullable FreeformPlacement placement) {
        ItemInfo info = (ItemInfo) child.getTag();
        if (isResized(info.freeform, placement)) child.requestLayout();
        info.freeform = placement;
        requestLayout();
    }

    private static boolean isResized(
            @Nullable FreeformPlacement from, @Nullable FreeformPlacement to) {
        if (from != null && to != null) return !from.hasSameSize(to);
        FreeformPlacement placement = from == null ? to : from;
        return placement != null && (placement.hasSize() || placement.getScale() != 1f);
    }

    public void commitPlacement(View child) {
        measureChild(child);
        layoutChild(child);
        ((ItemInfo) child.getTag()).freeform = currentPlacement(child);
        requestLayout();
    }

    public void placeFreeform(View child, FreeformPlacement base, float visualX, float visualY) {
        applyPlacementAt(child, base, visualX, visualY);
        requestLayout();
    }

    public void rotateFreeform(View child, FreeformPlacement base, float degrees,
            float visualX, float visualY) {
        FreeformPlacement placement = base.withRotation(degrees);
        if (((ItemInfo) child.getTag()).freeform != null
                && child.getRotation() == placement.getRotation()) return;
        applyPlacementAt(child, placement, visualX, visualY);
    }

    private void applyPlacementAt(
            View child, FreeformPlacement base, float visualX, float visualY) {
        ItemInfo info = (ItemInfo) child.getTag();
        if (isResized(info.freeform, base)) child.requestLayout();
        info.freeform = base;
        ((CellLayoutLayoutParams) child.getLayoutParams()).isLockedToGrid = true;
        measureChild(child);
        layoutChild(child);
        float[] center = mTmpFreeformPoint;
        center[0] = visualX;
        center[1] = visualY;
        addVisualOffset(child, -1f, center);
        info.freeform = base.withCenter(
                Utilities.boundToRange(center[0] / getGridWidth(), 0f, 1f),
                Utilities.boundToRange(center[1] / getGridHeight(), 0f, 1f));
        setupLp(child);
        layoutChild(child);
        info.freeform = currentPlacement(child);
    }

    public void scaleFreeform(View child, FreeformPlacement base, float scale, float visualSize,
            float visualX, float visualY) {
        float unscaledSize = Math.max(1f, visualSize / base.getScale());
        float maxSize = Math.min(getGridWidth(), getGridHeight());
        if (child instanceof BubbleTextView icon && !icon.isMultiSpan()) {
            maxSize = Math.min(maxSize, icon.getMaxCustomIconSizePx());
        }
        float maxScale = Math.max(FreeformPlacement.MIN_SCALE, maxSize / unscaledSize);
        placeFreeform(child, base.withScale(Math.min(scale, maxScale)), visualX, visualY);
    }

    private void updateReportedWidgetSize(View child, CellLayoutLayoutParams lp) {
        if (!(mActivity instanceof Launcher) || lp.isFreeformResizing) return;
        FreeformPlacement placement = getFreeformPlacement(child);
        boolean exact = placement != null && placement.hasSize();
        int width = exact ? lp.width : 0;
        int height = exact ? lp.height : 0;
        if (lp.reportedWidgetWidth == width && lp.reportedWidgetHeight == height) return;
        lp.reportedWidgetWidth = width;
        lp.reportedWidgetHeight = height;
        if (child instanceof AppWidgetHostView widget) {
            reportWidgetSize(widget, lp, exact);
        } else if (child instanceof WidgetStackView stack) {
            for (int i = 0; i < stack.getChildCount(); i++) {
                if (stack.getChildAt(i) instanceof AppWidgetHostView widget) {
                    reportWidgetSize(widget, lp, exact);
                }
            }
        }
    }

    private static void reportWidgetSize(
            AppWidgetHostView widget, CellLayoutLayoutParams lp, boolean exact) {
        if (exact) {
            WidgetSizeHandler.updateExactSize(widget, lp.width, lp.height);
        } else {
            WidgetSizeHandler.updateSizeRanges(widget, lp.cellHSpan, lp.cellVSpan);
        }
    }

    private void updateFreeformDrawingOrder(int count) {
        if (mFreeformDrawingOrder.length != count) {
            mFreeformDrawingOrder = new int[count];
            mFreeformAreas = new float[count];
        }
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            float area = 0f;
            if (child != null) {
                CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
                area = (float) lp.width * lp.height * lp.freeformScale * lp.freeformScale;
            }
            int position = i;
            while (position > 0 && mFreeformAreas[position - 1] < area) {
                mFreeformAreas[position] = mFreeformAreas[position - 1];
                mFreeformDrawingOrder[position] = mFreeformDrawingOrder[position - 1];
                position--;
            }
            mFreeformAreas[position] = area;
            mFreeformDrawingOrder[position] = i;
        }
    }

    @Override
    protected int getChildDrawingOrder(int childCount, int drawingPosition) {
        if (!mFreeformEnabled) return drawingPosition;
        if (mFreeformDrawingOrder.length != childCount) updateFreeformDrawingOrder(childCount);
        return mFreeformDrawingOrder[drawingPosition];
    }

    @Nullable
    public View getFreeformChildAt(float x, float y) {
        int count = getChildCount();
        for (int i = count - 1; i >= 0; i--) {
            View child = getChildAt(getChildDrawingOrder(count, i));
            if (child.getVisibility() != VISIBLE) continue;
            float[] point = {x, y};
            Utilities.mapCoordInSelfToDescendant(child, this, point);
            if (point[0] < 0 || point[1] < 0
                    || point[0] >= child.getWidth() || point[1] >= child.getHeight()) continue;
            if (child instanceof BubbleTextView icon
                    && icon.shouldIgnoreTouchDown(point[0], point[1])) continue;
            return child;
        }
        return null;
    }

    public void setCellDimensions(int cellWidth, int cellHeight, int countX, int countY,
            Point borderSpace) {
        mCellWidth = cellWidth;
        mCellHeight = cellHeight;
        mCountX = countX;
        mCountY = countY;
        mBorderSpace = borderSpace;
    }

    public View getChildAt(int cellX, int cellY) {
        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();

            if ((lp.getCellX() <= cellX) && (cellX < lp.getCellX() + lp.cellHSpan)
                    && (lp.getCellY() <= cellY) && (cellY < lp.getCellY() + lp.cellVSpan)) {
                return child;
            }
        }
        return null;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = getChildCount();

        int widthSpecSize = MeasureSpec.getSize(widthMeasureSpec);
        int heightSpecSize = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(widthSpecSize, heightSpecSize);

        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                measureChild(child);
            }
        }
    }

    /**
     * Adds view to Layout a new position and it does not trigger a layout request.
     * For more information check documentation for
     * {@code ViewGroup#addViewInLayout(View, int, LayoutParams, boolean)}
     *
     * @param child view to be added
     * @return true if the child was added, false otherwise
     */
    public boolean addViewInLayout(View child, LayoutParams layoutParams) {
        return super.addViewInLayout(child, -1, layoutParams, true);
    }

    public void setupLp(View child) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        lp.isFreeform = getFreeformPlacement(child) != null;
        if (isWidget(child)) {
            DeviceProfile profile = mActivity.getDeviceProfile();
            final PointF appWidgetScale = profile.getAppWidgetScale((ItemInfo) child.getTag());
            lp.setup(mCellWidth, mCellHeight, invertLayoutHorizontally(), mCountX, mCountY,
                    appWidgetScale.x, appWidgetScale.y, mBorderSpace, profile.widgetPadding);
        } else {
            lp.setup(mCellWidth, mCellHeight, invertLayoutHorizontally(), mCountX, mCountY,
                    mBorderSpace);
            expandCustomIconLayout(child, lp);
        }
        applyFreeformPlacement(child, lp);
    }

    private void expandCustomIconLayout(View child, CellLayoutLayoutParams lp) {
        if (mContainerType == WORKSPACE && child instanceof BubbleTextView icon) {
            int cellWidth = lp.width;
            int cellHeight = lp.height;
            icon.expandCustomIconLayout(lp);
            if (lp.width != cellWidth || lp.height != cellHeight) {
                // Keep enlarged icons at the edge of the grid within the workspace.
                int width = mCountX * mCellWidth + (mCountX - 1) * mBorderSpace.x;
                int height = mCountY * mCellHeight + (mCountY - 1) * mBorderSpace.y;
                lp.x = Math.max(0, Math.min(lp.x, width - lp.width));
                lp.y = Math.max(0, Math.min(lp.y, height - lp.height));
            }
        }
    }

    // Set whether or not to invert the layout horizontally if the layout is in RTL mode.
    public void setInvertIfRtl(boolean invert) {
        mInvertIfRtl = invert;
    }

    public int getCellContentHeight() {
        return Math.min(getMeasuredHeight(),
                mActivity.getDeviceProfile().getCellContentHeight(mContainerType));
    }

    public void measureChild(View child) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        final DeviceProfile dp = mActivity.getDeviceProfile();
        lp.isFreeform = getFreeformPlacement(child) != null;

        if (isWidget(child)) {
            final PointF appWidgetScale = dp.getAppWidgetScale((ItemInfo) child.getTag());
            lp.setup(mCellWidth, mCellHeight, invertLayoutHorizontally(), mCountX, mCountY,
                    appWidgetScale.x, appWidgetScale.y, mBorderSpace, dp.widgetPadding);
        } else if (isChildQsb(child)) {
            lp.setup(mCellWidth, mCellHeight, invertLayoutHorizontally(), mCountX, mCountY,
                    mBorderSpace);
            // No need to add padding for Qsb, which is either Smartspace (actual or preview), or
            // QsbContainerView.
        } else {
            lp.setup(mCellWidth, mCellHeight, invertLayoutHorizontally(), mCountX, mCountY,
                    mBorderSpace);
            // Center the icon/folder
            int cHeight = getCellContentHeight();
            int cellPaddingY =
                    dp.getWorkspaceIconProfile().getCellYPaddingPx() >= 0 && mContainerType == WORKSPACE
                            ? dp.getWorkspaceIconProfile().getCellYPaddingPx()
                            : (int) Math.max(0, ((lp.height - cHeight) / 2f));

            // No need to add padding when cell layout border spacing is present.
            boolean noPaddingX =
                    (dp.getWorkspaceIconProfile().getCellLayoutBorderSpacePx().x > 0
                            && mContainerType == WORKSPACE)
                            || (dp.getFolderProfile().getCellLayoutBorderSpacePx().x > 0
                                && mContainerType == FOLDER)
                            || (dp.hotseatBorderSpace > 0 && mContainerType == HOTSEAT);
            int cellPaddingX = noPaddingX
                    ? 0
                    : mContainerType == WORKSPACE
                            ? dp.mWorkspaceProfile.getWorkspaceCellPaddingXPx()
                            : (int) (dp.mWorkspaceProfile.getEdgeMarginPx() / 2f);
            child.setPadding(cellPaddingX, cellPaddingY, cellPaddingX, 0);
            expandCustomIconLayout(child, lp);
        }
        applyFreeformPlacement(child, lp);
        int childWidthMeasureSpec = MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY);
        int childheightMeasureSpec = MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY);
        child.measure(childWidthMeasureSpec, childheightMeasureSpec);
    }

    private boolean isChildQsb(View child) {
        return child.getId() == R.id.reserved_container_workspace;
    }

    private boolean isWidget(View child) {
        return child instanceof NavigableAppWidgetHostView || child instanceof WidgetStackView;
    }

    public boolean invertLayoutHorizontally() {
        return mInvertIfRtl && Utilities.isRtl(getResources());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        Trace.beginSection("ShortcutAndWidgetConteiner#onLayout");
        mHasOnLayoutBeenCalled = true; // b/349929393 - is the required call to onLayout not done?
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                layoutChild(child);
            }
        }
        if (mFreeformEnabled) updateFreeformDrawingOrder(count);
        Trace.endSection();
    }

    /**
     * Core logic to layout a child for this ViewGroup.
     */
    public void layoutChild(View child) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        if (isWidget(child)) {
            // Scale and center the widget to fit within its cells.
            DeviceProfile profile = mActivity.getDeviceProfile();
            final PointF appWidgetScale = profile.getAppWidgetScale((ItemInfo) child.getTag());
            float scaleX = appWidgetScale.x;
            float scaleY = appWidgetScale.y;
            Log.d(TAG, "appWidgetScale - [x,y]: [" + scaleX + "," + scaleY + "]");

            float scale = Math.min(scaleX, scaleY);
            if (child instanceof NavigableAppWidgetHostView widgetView) {
                widgetView.setScaleToFit(scale);
            } else if (child instanceof WidgetStackView stackView) {
                stackView.setScaleToFit(scale);
            }
            ((Reorderable) child).getTranslateDelegate().setTranslation(INDEX_WIDGET_CENTERING,
                    -(lp.width - (lp.width * scaleX)) / 2.0f,
                    -(lp.height - (lp.height * scaleY)) / 2.0f);
            updateReportedWidgetSize(child, lp);
        }

        int childLeft = lp.x;
        int childTop = lp.y;

        // We want to get the layout position of the widget, but layout() is a final function in
        // ViewGroup which makes it impossible to be overridden. Overriding onLayout() will have no
        // effect since it will not be called when the transition is enabled. The only possible
        // solution here seems to be sending the positions when CellLayout is laying out the views
        if (child instanceof LauncherAppWidgetHostView widgetView
                && widgetView.getCellChildViewPreLayoutListener() != null) {
            widgetView.getCellChildViewPreLayoutListener().notifyBoundChangeOnPreLayout(child,
                    childLeft, childTop, childLeft + lp.width, childTop + lp.height);
        }
        child.layout(childLeft, childTop, childLeft + lp.width, childTop + lp.height);
        if (child.getRotation() != 0f) updateRotationPivot(child);
        if (mTranslationProvider != null) {
            final float tx = mTranslationProvider.getTranslationX(lp.getCellX());
            if (child instanceof Reorderable) {
                ((Reorderable) child).getTranslateDelegate()
                        .getTranslationX(INDEX_BUBBLE_ADJUSTMENT_ANIM)
                        .setValue(tx);
            } else {
                child.setTranslationX(tx);
            }
        }

        if (lp.dropped) {
            lp.dropped = false;

            final int[] cellXY = mTmpCellXY;
            getLocationOnScreen(cellXY);
            mWallpaperManager.sendWallpaperCommand(getWindowToken(),
                    WallpaperManager.COMMAND_DROP,
                    cellXY[0] + childLeft + lp.width / 2,
                    cellXY[1] + childTop + lp.height / 2, 0, null);
        }
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected boolean onSetAlpha(int alpha) {
        setWidgetLayer(WIDGET_LAYER_PARENT_ALPHA, alpha < 0xFF);
        return super.onSetAlpha(alpha);
    }

    private void setWidgetLayer(int mask, boolean enabled) {
        boolean hadLayers = mWidgetLayerEnabledMask != 0;
        mWidgetLayerEnabledMask = enabled
                ? (mWidgetLayerEnabledMask | mask)
                : (mWidgetLayerEnabledMask & ~mask);
        boolean hasLayers = mWidgetLayerEnabledMask != 0;

        if (hadLayers == hasLayers) {
            return;
        }

        int layerType = hasLayers ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof LauncherAppWidgetHostView || child instanceof WidgetStackView) {
                child.setLayerType(layerType, null);
            }
        }
    }

    public void setWidgetLayersEnabled(boolean enabled) {
        setWidgetLayer(WIDGET_LAYER_MANUAL, enabled);
    }

    public boolean isWidgetLayersEnabled() {
        return (mWidgetLayerEnabledMask & WIDGET_LAYER_MANUAL) != 0;
    }

    public boolean supportsLandingImpact() {
        return ValueAnimator.areAnimatorsEnabled()
                && LauncherPrefs.ICON_LANDING_IMPACT.get(getContext());
    }

    void playLandingImpact(BubbleTextView icon, float dx, float dy, float speedPxPerMs,
            float durationScale) {
        if (!supportsLandingImpact() || !isAttachedToWindow()
                || mCellWidth <= 0 || mCellHeight <= 0) return;
        if (mLandingImpact == null) {
            mLandingImpact = new IconLandingImpact<>(View::setAnimationMatrix);
        } else {
            mLandingImpact.cancel();
        }
        if (icon.getAnimationMatrix() != null || icon.getAnimation() != null) return;

        Rect bounds = new Rect();
        icon.getIconBounds(bounds);
        float pivotX = bounds.exactCenterX();
        float pivotY = bounds.exactCenterY();
        mLandingImpact.prepare(icon, pivotX, pivotY, dx, dy, speedPxPerMs,
                getResources().getDisplayMetrics().density, 1f);

        float pitchX = mCellWidth + mBorderSpace.x;
        float pitchY = mCellHeight + mBorderSpace.y;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!(child instanceof BubbleTextView neighbor) || child == icon
                    || neighbor.isMultiSpan() || child.getVisibility() != VISIBLE
                    || child.isPressed() || child.getAnimation() != null
                    || child.getAnimationMatrix() != null) continue;
            neighbor.getIconBounds(bounds);
            float x = child.getLeft() + bounds.exactCenterX() - icon.getLeft() - pivotX;
            float y = child.getTop() + bounds.exactCenterY() - icon.getTop() - pivotY;
            float distance = (float) Math.hypot(x / pitchX, y / pitchY);
            if (distance < 0.5f || distance > 1.55f) continue;
            mLandingImpact.addNeighbor(child, x, y, distance > 1.2f);
        }
        mLandingImpact.start(durationScale);
    }

    @Override
    public void onViewRemoved(View child) {
        if (mLandingImpact != null) mLandingImpact.cancel();
        super.onViewRemoved(child);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mLandingImpact != null) mLandingImpact.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == ACTION_DOWN) {
            if (mLandingImpact != null) mLandingImpact.cancel();
            if (getAlpha() == 0) return true;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return false;
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        if (child != null) {
            Rect r = new Rect();
            child.getDrawingRect(r);
            requestRectangleOnScreen(r);
        }
    }

    @Override
    public void cancelLongPress() {
        super.cancelLongPress();

        // Cancel long press for all children
        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            final View child = getChildAt(i);
            child.cancelLongPress();
        }
    }

    @Override
    public void drawFolderLeaveBehindForIcon(FolderIcon child) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) child.getLayoutParams();
        // While the folder is open, the position of the icon cannot change.
        lp.canReorder = false;
        if (mContainerType == HOTSEAT) {
            CellLayout cl = (CellLayout) getParent();
            cl.setFolderLeaveBehindCell(lp.getCellX(), lp.getCellY());
        }
    }

    @Override
    public void clearFolderLeaveBehind(FolderIcon child) {
        ((CellLayoutLayoutParams) child.getLayoutParams()).canReorder = true;
        if (mContainerType == HOTSEAT) {
            CellLayout cl = (CellLayout) getParent();
            cl.clearFolderLeaveBehind();
        }
    }

    void setTranslationProvider(@Nullable TranslationProvider provider) {
        mTranslationProvider = provider;
    }

    /** Returns the current {@link TranslationProvider translation provider}. */
    public @Nullable TranslationProvider getTranslationProvider() {
        return mTranslationProvider;
    }

    /** Provides translation values to apply when laying out child views. */
    public interface TranslationProvider {
        float getTranslationX(int cellX);
    }
}
