/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import com.android.launcher3.DropTarget.DragObject
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.celllayout.FreeformPlacement
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.popup.PopupContainer
import com.android.launcher3.views.BaseDragLayer
import com.android.launcher3.widget.LauncherAppWidgetHostView
import com.android.launcher3.widget.RoundedCornerEnforcement
import com.android.launcher3.widget.WidgetStackView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class FreeformResizeFrame
private constructor(private val target: View, private val cellLayout: CellLayout) :
    AbstractFloatingView(target.context, null), DragController.DragListener {

    private enum class Gesture {
        NONE,
        MOVE,
        RESIZE,
        ROTATE,
    }

    private val launcher = Launcher.getLauncher(context)
    private val dragLayer = launcher.dragLayer
    private val container = cellLayout.shortcutsAndWidgets
    private val item = target.tag as ItemInfo
    private val isWidget = target is LauncherAppWidgetHostView || target is WidgetStackView
    private val density = resources.displayMetrics.density
    private val padding = resources.getDimension(R.dimen.folder_resize_handle_touch_size) / 2f
    private val rotateHandleOffset = ROTATE_HANDLE_OFFSET_DP * density
    private val rotateHandleRadius = ROTATE_HANDLE_RADIUS_DP * density
    private val verticalPadding =
        max(padding, rotateHandleOffset + ROTATE_HANDLE_TOUCH_RADIUS_DP * density)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val cornerRadius =
        if (isWidget) {
            max(RoundedCornerEnforcement.computeEnforcedRadius(context), 12 * density)
        } else {
            12 * density
        }
    private val outline = RectF()
    private val arcBounds = RectF()
    private val handles = Path()
    private val visualBounds = Rect()
    private val points = FloatArray(4)
    private val rotatedPoint = FloatArray(2)
    private val rotateIcon = Path()

    private val outlinePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = resources.getDimension(R.dimen.folder_resize_outline_stroke_width)
            color = context.getColor(R.color.materialColorPrimary)
        }
    private val handlePaint =
        Paint(outlinePaint).apply {
            strokeWidth = resources.getDimension(R.dimen.folder_resize_handle_stroke_width)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    private val rotateFillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.materialColorPrimary)
        }
    private val rotateIconPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2 * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = context.getColor(R.color.materialColorOnPrimary)
        }

    private var ignoreCurrentTouch = launcher.isTouchInProgress
    private var gesture = Gesture.NONE
    private var moved = false
    private var handleX = 0
    private var handleY = 0
    private var startX = 0f
    private var startY = 0f
    private var startItemPlacement: FreeformPlacement? = null
    private var startPlacement = FreeformPlacement(0.5f, 0.5f)
    private val startBounds = RectF()
    private var dragLayerScale = 1f
    private var rotateHandleBelow = false
    private var startTouchAngle = 0f
    private var snapped = false

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        if (!mIsOpen) {
            if (target.isAttachedToWindow) updateFrame()
        } else if (
            !target.isAttachedToWindow ||
                target.parent !== container ||
                target.tag !== item ||
                item.container != CONTAINER_DESKTOP ||
                !cellLayout.isFreeformEnabled
        ) {
            close(false)
        } else {
            updateFrame()
            if (ignoreCurrentTouch && !launcher.isTouchInProgress) reveal()
        }
        true
    }

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription =
            context.getString(
                R.string.freeform_frame_name,
                item.title ?: item.contentDescription ?: "",
            )
        alpha = if (ignoreCurrentTouch) 0f else 1f
    }

    private fun reveal() {
        if (!mIsOpen) return
        ignoreCurrentTouch = false
        animate().alpha(1f).setDuration(FADE_DURATION_MS).start()
    }

    private fun computeTargetBounds(out: RectF) {
        visualBounds.set(0, 0, target.width, target.height)
        if (!isWidget) {
            (target as? DraggableView)?.getWorkspaceVisualDragBounds(visualBounds)
        }
        points[0] = visualBounds.left.toFloat()
        points[1] = visualBounds.top.toFloat()
        points[2] = visualBounds.right.toFloat()
        points[3] = visualBounds.bottom.toFloat()
        dragLayer.getDescendantCoordRelativeToSelf(target, points)
        out.set(points[0], points[1], points[2], points[3])
    }

    private fun updateFrame() {
        computeTargetBounds(arcBounds)
        val lp = layoutParams as BaseDragLayer.LayoutParams
        val x = (arcBounds.left - padding).roundToInt()
        val y = (arcBounds.top - verticalPadding).roundToInt()
        val width = (arcBounds.width() + 2 * padding).roundToInt()
        val height = (arcBounds.height() + 2 * verticalPadding).roundToInt()
        if (rotation != target.rotation) rotation = target.rotation
        updateRotateHandleSide(arcBounds)
        val resized = lp.width != width || lp.height != height
        if (lp.x == x && lp.y == y && !resized) return
        lp.x = x
        lp.y = y
        lp.width = width
        lp.height = height
        layout(x, y, x + width, y + height)
        if (!resized) return
        outline.set(padding, verticalPadding, width - padding, height - verticalPadding)
        updateHandles(width, height)
        invalidate()
    }

    private fun rotate(x: Float, y: Float, degrees: Float): FloatArray {
        val radians = Math.toRadians(degrees.toDouble())
        val cosine = cos(radians).toFloat()
        val sine = sin(radians).toFloat()
        rotatedPoint[0] = x * cosine - y * sine
        rotatedPoint[1] = x * sine + y * cosine
        return rotatedPoint
    }

    private fun updateRotateHandleSide(bounds: RectF) {
        if (gesture != Gesture.NONE) return
        val distance = bounds.height() / 2f + rotateHandleOffset
        val below =
            !isRotateHandleVisible(bounds, -distance) && isRotateHandleVisible(bounds, distance)
        if (below == rotateHandleBelow) return
        rotateHandleBelow = below
        invalidate()
    }

    private fun isRotateHandleVisible(bounds: RectF, offset: Float): Boolean {
        val (dx, dy) = rotate(0f, offset, target.rotation)
        val x = bounds.centerX() + dx
        val y = bounds.centerY() + dy
        val insets = launcher.deviceProfile.insets
        return x >= insets.left + rotateHandleRadius &&
            x <= dragLayer.width - insets.right - rotateHandleRadius &&
            y >= insets.top + rotateHandleRadius &&
            y <= dragLayer.height - insets.bottom - rotateHandleRadius
    }

    private fun rotateHandleY() =
        if (rotateHandleBelow) outline.bottom + rotateHandleOffset
        else outline.top - rotateHandleOffset

    private fun outlineRadius() = min(cornerRadius, min(outline.width(), outline.height()) / 4f)

    private fun updateHandles(width: Int, height: Int) {
        val radius = outlineRadius()
        handles.reset()
        addCorner(outline.left, outline.top, radius, 180f)
        addCorner(outline.right - 2 * radius, outline.top, radius, 270f)
        addCorner(outline.right - 2 * radius, outline.bottom - 2 * radius, radius, 0f)
        addCorner(outline.left, outline.bottom - 2 * radius, radius, 90f)
        if (isWidget) {
            val halfX = min(EDGE_HANDLE_DP * density, outline.width() / 4f) / 2f
            val halfY = min(EDGE_HANDLE_DP * density, outline.height() / 4f) / 2f
            for (y in floatArrayOf(outline.top, outline.bottom)) {
                handles.moveTo(outline.centerX() - halfX, y)
                handles.lineTo(outline.centerX() + halfX, y)
            }
            for (x in floatArrayOf(outline.left, outline.right)) {
                handles.moveTo(x, outline.centerY() - halfY)
                handles.lineTo(x, outline.centerY() + halfY)
            }
        }
        systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    private fun addCorner(left: Float, top: Float, radius: Float, startAngle: Float) {
        arcBounds.set(left, top, left + 2 * radius, top + 2 * radius)
        handles.arcTo(arcBounds, startAngle, 90f, true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = outlineRadius()
        canvas.drawRoundRect(outline, radius, radius, outlinePaint)
        canvas.drawPath(handles, handlePaint)
        drawRotateHandle(canvas)
    }

    private fun drawRotateHandle(canvas: Canvas) {
        val x = outline.centerX()
        val y = rotateHandleY()
        val edge = if (rotateHandleBelow) outline.bottom else outline.top
        canvas.drawLine(x, edge, x, y, outlinePaint)
        canvas.drawCircle(x, y, rotateHandleRadius, rotateFillPaint)
        val radius = rotateHandleRadius * 0.5f
        val arrow = rotateHandleRadius * 0.3f
        rotateIcon.reset()
        arcBounds.set(x - radius, y - radius, x + radius, y + radius)
        rotateIcon.arcTo(arcBounds, 0f, 270f, true)
        rotateIcon.moveTo(x - arrow, y - radius - arrow)
        rotateIcon.lineTo(x, y - radius)
        rotateIcon.lineTo(x - arrow, y - radius + arrow)
        canvas.drawPath(rotateIcon, rotateIconPaint)
    }

    private fun beginGesture(event: MotionEvent): Boolean {
        val lp = layoutParams as BaseDragLayer.LayoutParams
        val centerX = lp.x + lp.width / 2f
        val centerY = lp.y + lp.height / 2f
        val (localX, localY) = rotate(event.x - centerX, event.y - centerY, -rotation)
        val x = localX + lp.width / 2f
        val y = localY + lp.height / 2f
        if (x < 0 || y < 0 || x > lp.width || y > lp.height) return false
        val insideX = min(padding, outline.width() / 3f)
        val insideY = min(padding, outline.height() / 3f)
        handleX =
            if (x < outline.left + insideX) -1 else if (x > outline.right - insideX) 1 else 0
        handleY =
            if (y < outline.top + insideY) -1 else if (y > outline.bottom - insideY) 1 else 0
        gesture =
            when {
                hypot(x - outline.centerX(), y - rotateHandleY()) <=
                    ROTATE_HANDLE_TOUCH_RADIUS_DP * density -> Gesture.ROTATE
                y < outline.top - padding || y > outline.bottom + padding -> return false
                isWidget && (handleX != 0 || handleY != 0) -> Gesture.RESIZE
                handleX != 0 && handleY != 0 -> Gesture.RESIZE
                outline.contains(x, y) -> Gesture.MOVE
                else -> return false
            }
        startX = event.x
        startY = event.y
        moved = false
        captureStart()
        startTouchAngle = touchAngle(event)
        snapped = isSnapAngle(startPlacement.rotation)
        requestFocus()
        return true
    }

    private fun touchAngle(event: MotionEvent): Float {
        val lp = layoutParams as BaseDragLayer.LayoutParams
        return Math.toDegrees(
                atan2(
                        event.y - lp.y - lp.height / 2f,
                        event.x - lp.x - lp.width / 2f,
                    )
                    .toDouble()
            )
            .toFloat()
    }

    private fun isSnapAngle(degrees: Float) = degrees % SNAP_ANGLE == 0f

    private fun rotateTo(degrees: Float) {
        container.rotateFreeform(
            target,
            startPlacement,
            degrees,
            startBounds.centerX(),
            startBounds.centerY(),
        )
    }

    private fun rotateWithTouch(event: MotionEvent) {
        val degrees = startPlacement.rotation + touchAngle(event) - startTouchAngle
        val nearest = (degrees / SNAP_ANGLE).roundToInt() * SNAP_ANGLE
        val snap = abs(degrees - nearest) <= SNAP_THRESHOLD
        if (snap && !snapped) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        snapped = snap
        rotateTo(if (snap) nearest else degrees)
    }

    private fun captureStart() {
        startItemPlacement = item.freeform
        startPlacement = container.getOrCreatePlacement(target)
        computeTargetBounds(startBounds)
        val origin = floatArrayOf(0f, 0f)
        dragLayerScale =
            dragLayer.getDescendantCoordRelativeToSelf(container, origin).coerceAtLeast(0.01f)
        startBounds.offset(-origin[0], -origin[1])
        startBounds.set(
            startBounds.left / dragLayerScale,
            startBounds.top / dragLayerScale,
            startBounds.right / dragLayerScale,
            startBounds.bottom / dragLayerScale,
        )
    }

    override fun onControllerInterceptTouchEvent(event: MotionEvent): Boolean {
        if (ignoreCurrentTouch) {
            if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
            ignoreCurrentTouch = false
            alpha = 1f
        }
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
        if (launcher.dragController.isDragging) return false
        val popup = PopupContainer.getOpen(launcher)
        if (popup != null && dragLayer.isEventOverView(popup, event)) return false
        if (launcher.workspace.batchEditor.isEventOverControls(event)) return false
        if (beginGesture(event)) return true
        popup?.close(true)
        close(true)
        return false
    }

    override fun onControllerTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (gesture == Gesture.NONE) return beginGesture(event)
            MotionEvent.ACTION_MOVE -> updateGesture(event)
            MotionEvent.ACTION_UP -> {
                updateGesture(event)
                val tapped = gesture == Gesture.MOVE && !moved
                finishGesture()
                if (tapped) {
                    PopupContainer.getOpen(launcher)?.close(true)
                    close(true)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    private fun updateGesture(event: MotionEvent) {
        if (gesture == Gesture.NONE) return
        val dx = event.x - startX
        val dy = event.y - startY
        if (!moved) {
            if (hypot(dx, dy) < touchSlop) return
            moved = true
            setResizing(gesture == Gesture.RESIZE)
            PopupContainer.getOpen(launcher)?.close(true)
        }
        val offsetX = dx / dragLayerScale
        val offsetY = dy / dragLayerScale
        when {
            gesture == Gesture.ROTATE -> rotateWithTouch(event)
            gesture == Gesture.MOVE ->
                moveTo(startBounds.centerX() + offsetX, startBounds.centerY() + offsetY)
            isWidget -> resizeWidget(offsetX, offsetY)
            else -> resizeIcon(offsetX, offsetY)
        }
    }

    private fun moveTo(centerX: Float, centerY: Float) {
        if (isWidget) {
            container.setFreeformPlacement(
                target,
                startPlacement.withCenter(
                    (centerX / container.gridWidth).coerceIn(0f, 1f),
                    (centerY / container.gridHeight).coerceIn(0f, 1f),
                ),
            )
        } else {
            container.placeFreeform(target, startPlacement, centerX, centerY)
        }
    }

    private fun resizeWidget(offsetX: Float, offsetY: Float) {
        val gridWidth = container.gridWidth.toFloat()
        val gridHeight = container.gridHeight.toFloat()
        val minSize = MIN_WIDGET_SIZE_DP * density
        if (startPlacement.rotation != 0f) {
            resizeRotatedWidget(offsetX, offsetY, minSize)
            return
        }
        var left = startBounds.left
        var top = startBounds.top
        var right = startBounds.right
        var bottom = startBounds.bottom
        if (handleX < 0) left = max(0f, min(left + offsetX, right - minSize))
        if (handleX > 0) right = min(gridWidth, max(right + offsetX, left + minSize))
        if (handleY < 0) top = max(0f, min(top + offsetY, bottom - minSize))
        if (handleY > 0) bottom = min(gridHeight, max(bottom + offsetY, top + minSize))
        setWidgetBounds(left, top, right, bottom)
    }

    private fun resizeRotatedWidget(offsetX: Float, offsetY: Float, minSize: Float) {
        val (localX, localY) = rotate(offsetX, offsetY, -startPlacement.rotation)
        val gridWidth = container.gridWidth.toFloat()
        val gridHeight = container.gridHeight.toFloat()
        val width =
            if (handleX == 0) startBounds.width()
            else
                (startBounds.width() + localX * handleX)
                    .coerceIn(min(minSize, gridWidth), gridWidth)
        val height =
            if (handleY == 0) startBounds.height()
            else
                (startBounds.height() + localY * handleY)
                    .coerceIn(min(minSize, gridHeight), gridHeight)
        val (shiftX, shiftY) =
            rotate(
                (width - startBounds.width()) / 2f * handleX,
                (height - startBounds.height()) / 2f * handleY,
                startPlacement.rotation,
            )
        val centerX = startBounds.centerX() + shiftX
        val centerY = startBounds.centerY() + shiftY
        setWidgetBounds(
            centerX - width / 2f,
            centerY - height / 2f,
            centerX + width / 2f,
            centerY + height / 2f,
        )
    }

    private fun setWidgetBounds(left: Float, top: Float, right: Float, bottom: Float) {
        val gridWidth = container.gridWidth.toFloat()
        val gridHeight = container.gridHeight.toFloat()
        container.setFreeformPlacement(
            target,
            startPlacement
                .withSize(
                    ((right - left) / gridWidth).coerceIn(0f, 1f),
                    ((bottom - top) / gridHeight).coerceIn(0f, 1f),
                )
                .withCenter(
                    ((left + right) / 2f / gridWidth).coerceIn(0f, 1f),
                    ((top + bottom) / 2f / gridHeight).coerceIn(0f, 1f),
                ),
        )
    }

    private fun resizeIcon(offsetX: Float, offsetY: Float) {
        val halfWidth = startBounds.width() / 2f
        val halfHeight = startBounds.height() / 2f
        val length = hypot(halfWidth, halfHeight).coerceAtLeast(1f)
        val (localX, localY) = rotate(offsetX, offsetY, -startPlacement.rotation)
        val growth =
            (localX * handleX * halfWidth + localY * handleY * halfHeight) / (length * length)
        scaleIcon(startPlacement.scale * (1f + growth))
    }

    private fun scaleIcon(scale: Float) {
        container.scaleFreeform(
            target,
            startPlacement,
            scale,
            max(startBounds.width(), startBounds.height()),
            startBounds.centerX(),
            startBounds.centerY(),
        )
    }

    private fun setResizing(resizing: Boolean) {
        (target.layoutParams as? CellLayoutLayoutParams)?.isFreeformResizing = resizing
    }

    private fun finishGesture() {
        val changed = gesture != Gesture.NONE && moved
        val rotated = gesture == Gesture.ROTATE
        gesture = Gesture.NONE
        moved = false
        setResizing(false)
        if (changed) commit(rotated)
    }

    fun releaseForTwist(): View? {
        if (!mIsOpen || target.parent !== container || gesture == Gesture.ROTATE) return null
        finishGesture()
        return target
    }

    private fun commit(rotated: Boolean = false) {
        container.commitPlacement(target)
        launcher.modelWriter.updateFreeformInDatabase(listOf(item))
        announceForAccessibility(
            if (rotated) {
                context.getString(
                    R.string.freeform_item_rotated,
                    item.freeform?.rotation?.roundToInt() ?: 0,
                )
            } else {
                context.getString(R.string.freeform_item_updated)
            }
        )
    }

    private fun cancelGesture() {
        if (gesture == Gesture.NONE) return
        gesture = Gesture.NONE
        setResizing(false)
        if (moved && target.parent === container) {
            container.setFreeformPlacement(target, startItemPlacement)
        }
        moved = false
    }

    private fun resizeBy(factor: Float) {
        captureStart()
        if (isWidget) {
            val minSize = MIN_WIDGET_SIZE_DP * density
            val width =
                (startBounds.width() * factor)
                    .coerceIn(min(minSize, container.gridWidth.toFloat()),
                        container.gridWidth.toFloat())
            val height =
                (startBounds.height() * factor)
                    .coerceIn(min(minSize, container.gridHeight.toFloat()),
                        container.gridHeight.toFloat())
            setWidgetBounds(
                startBounds.centerX() - width / 2f,
                startBounds.centerY() - height / 2f,
                startBounds.centerX() + width / 2f,
                startBounds.centerY() + height / 2f,
            )
        } else {
            scaleIcon(startPlacement.scale * factor)
        }
        commit()
    }

    private fun nudge(directionX: Int, directionY: Int) {
        captureStart()
        val step = NUDGE_DP * density
        moveTo(
            startBounds.centerX() + directionX * step,
            startBounds.centerY() + directionY * step,
        )
        commit()
    }

    private fun rotateBy(degrees: Float) {
        captureStart()
        rotateTo(startPlacement.rotation + degrees)
        commit(rotated = true)
    }

    private fun resetToGrid() {
        cellLayout.animateFreeformChange { container.setFreeformPlacement(target, null) }
        launcher.modelWriter.updateFreeformInDatabase(listOf(item))
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                context.getString(R.string.freeform_increase_size),
            )
        )
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                context.getString(R.string.freeform_decrease_size),
            )
        )
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                R.string.freeform_rotate_left,
                context.getString(R.string.freeform_rotate_left),
            )
        )
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                R.string.freeform_rotate_right,
                context.getString(R.string.freeform_rotate_right),
            )
        )
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                R.string.freeform_reset,
                context.getString(R.string.freeform_reset),
            )
        )
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> resizeBy(RESIZE_STEP)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> resizeBy(1f / RESIZE_STEP)
            R.string.freeform_rotate_left -> rotateBy(-ROTATE_STEP)
            R.string.freeform_rotate_right -> rotateBy(ROTATE_STEP)
            R.string.freeform_reset -> resetToGrid()
            else -> return super.performAccessibilityAction(action, arguments)
        }
        PopupContainer.getOpen(launcher)?.close(true)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> nudge(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0, 1)
            KeyEvent.KEYCODE_PLUS,
            KeyEvent.KEYCODE_EQUALS,
            KeyEvent.KEYCODE_NUMPAD_ADD -> resizeBy(RESIZE_STEP)
            KeyEvent.KEYCODE_MINUS,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> resizeBy(1f / RESIZE_STEP)
            KeyEvent.KEYCODE_LEFT_BRACKET -> rotateBy(-ROTATE_STEP)
            KeyEvent.KEYCODE_RIGHT_BRACKET -> rotateBy(ROTATE_STEP)
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_ESCAPE -> {
                close(true)
                target.requestFocus()
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun handleClose(animate: Boolean) {
        cancelGesture()
        this.animate().cancel()
        if (!animate || !isAttachedToWindow) {
            dragLayer.removeView(this)
            return
        }
        this.animate()
            .alpha(0f)
            .setDuration(FADE_DURATION_MS)
            .withEndAction { dragLayer.removeView(this) }
            .start()
    }

    override fun onDetachedFromWindow() {
        cancelGesture()
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(preDrawListener)
        launcher.dragController.removeDragListener(this)
        super.onDetachedFromWindow()
    }

    override fun isOfType(type: Int): Boolean = (type and TYPE_ICON_RESIZE_FRAME) != 0

    override fun onDragStart(dragObject: DragObject, options: DragOptions) = close(false)

    override fun onDragEnd() {
        if (mIsOpen) reveal()
    }

    companion object {
        private const val FADE_DURATION_MS = 150L
        private const val EDGE_HANDLE_DP = 32f
        private const val MIN_WIDGET_SIZE_DP = 40f
        private const val NUDGE_DP = 4f
        private const val RESIZE_STEP = 1.1f
        private const val ROTATE_HANDLE_OFFSET_DP = 36f
        private const val ROTATE_HANDLE_RADIUS_DP = 12f
        private const val ROTATE_HANDLE_TOUCH_RADIUS_DP = 22f
        private const val ROTATE_STEP = 15f
        private const val SNAP_ANGLE = 360f
        private const val SNAP_THRESHOLD = 2f

        @JvmStatic
        fun show(view: View, cellLayout: CellLayout): Boolean {
            if (!cellLayout.isFreeformEnabled) return false
            val launcher = cellLayout.mActivity as? Launcher ?: return false
            val item = view.tag as? ItemInfo ?: return false
            if (item.container != CONTAINER_DESKTOP) return false
            if (view.parent !== cellLayout.shortcutsAndWidgets || !view.isAttachedToWindow) {
                return true
            }
            closeAllOpenViewsExcept(launcher, TYPE_ACTION_POPUP)
            val frame = FreeformResizeFrame(view, cellLayout)
            frame.layoutParams = BaseDragLayer.LayoutParams(1, 1).apply { customPosition = true }
            launcher.dragLayer.addView(frame)
            frame.mIsOpen = true
            launcher.dragController.addDragListener(frame)
            frame.viewTreeObserver.addOnPreDrawListener(frame.preDrawListener)
            frame.updateFrame()
            return true
        }
    }
}
