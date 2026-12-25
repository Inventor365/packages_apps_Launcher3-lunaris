/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.touch

import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.CellLayout
import com.android.launcher3.FreeformResizeFrame
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.LauncherState.NORMAL
import com.android.launcher3.R
import com.android.launcher3.ShortcutAndWidgetContainer
import com.android.launcher3.celllayout.FreeformPlacement
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.TouchController
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

class FreeformTwistTouchController(private val launcher: Launcher) : TouchController {

    private class Twist(
        val view: View,
        val item: ItemInfo,
        val container: ShortcutAndWidgetContainer,
        val firstPointerId: Int,
        val secondPointerId: Int,
        var lastAngle: Float,
    ) {
        val original = item.freeform
        val placement = container.getOrCreatePlacement(view)
        val center = FloatArray(2).also { container.getVisualCenter(view, it) }
        var total = 0f
        var started = false
        var straight = placement.rotation == 0f

        fun isValid() = view.parent === container && view.tag === item
    }

    private var twist: Twist? = null
    private var heldView: View? = null

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelTwist()
            heldView = null
        }
        return twist != null
    }

    fun start(ev: MotionEvent, activeController: TouchController?): Boolean {
        if (ev.pointerCount != 2 || !canTwist(ev)) return false
        twist =
            when {
                launcher.dragController.isDragging -> takeOverPreDrag(ev)
                activeController === this -> heldView?.let { createTwist(ev, it) }
                activeController is FreeformResizeFrame ->
                    activeController.releaseForTwist()?.let { createTwist(ev, it) }
                activeController != null || AbstractFloatingView.getTopOpenView(launcher) != null ->
                    null
                else -> findTwist(ev)
            }
        heldView = twist?.view
        return twist != null
    }

    private fun takeOverPreDrag(ev: MotionEvent): Twist? {
        val controller = launcher.dragController
        val dragInfo = launcher.workspace.dragInfo ?: return null
        val view = dragInfo.cell ?: return null
        if (!controller.isInPreDrag || dragInfo.container != CONTAINER_DESKTOP) return null
        if (launcher.workspace.getScreenWithId(dragInfo.screenId)?.isFreeformEnabled != true) {
            return null
        }
        controller.abortPreDrag()
        AbstractFloatingView.closeAllOpenViews(launcher)
        return createTwist(ev, view)
    }

    private fun createTwist(ev: MotionEvent, view: View): Twist? {
        val container = view.parent as? ShortcutAndWidgetContainer ?: return null
        val item = view.tag as? ItemInfo ?: return null
        if (!container.isFreeformEnabled || item.container != CONTAINER_DESKTOP) return null
        return Twist(
            view,
            item,
            container,
            ev.getPointerId(0),
            ev.getPointerId(1),
            angleBetween(ev, 0, 1),
        )
    }

    private fun canTwist(ev: MotionEvent): Boolean {
        val workspace = launcher.workspace
        return ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
            launcher.isInState(NORMAL) &&
            !launcher.isWorkspaceLocked &&
            !LauncherPrefs.WORKSPACE_LOCK.get(launcher) &&
            !workspace.isSwitchingState &&
            !workspace.isPageInTransition &&
            !workspace.batchEditor.isActive
    }

    private fun findTwist(ev: MotionEvent): Twist? {
        val x0 = ev.getX(0)
        val y0 = ev.getY(0)
        val x1 = ev.getX(1)
        val y1 = ev.getY(1)
        return findTwistAt(ev, x0, y0)
            ?: findTwistAt(ev, (x0 + x1) / 2f, (y0 + y1) / 2f)
            ?: findTwistAt(ev, x1, y1)
    }

    private fun findTwistAt(ev: MotionEvent, x: Float, y: Float): Twist? {
        val workspace = launcher.workspace
        for (i in 0 until workspace.childCount) {
            val page = workspace.getChildAt(i) as? CellLayout ?: continue
            if (!page.isFreeformEnabled || !workspace.isVisible(page)) continue
            val container = page.shortcutsAndWidgets
            val point = floatArrayOf(x, y)
            launcher.dragLayer.mapCoordInSelfToDescendant(container, point)
            val view = container.getFreeformChildAt(point[0], point[1]) ?: continue
            return createTwist(ev, view) ?: continue
        }
        return null
    }

    private fun angleBetween(ev: MotionEvent, first: Int, second: Int): Float {
        val dx = ev.getX(second) - ev.getX(first)
        val dy = ev.getY(second) - ev.getY(first)
        return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        val current = twist ?: return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> update(current, ev)
            MotionEvent.ACTION_POINTER_UP -> {
                val id = ev.getPointerId(ev.actionIndex)
                if (id == current.firstPointerId || id == current.secondPointerId) finishTwist()
            }
            MotionEvent.ACTION_UP -> {
                finishTwist()
                heldView = null
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTwist()
                heldView = null
            }
        }
        return true
    }

    private fun update(current: Twist, ev: MotionEvent) {
        if (!current.isValid()) {
            twist = null
            return
        }
        val first = ev.findPointerIndex(current.firstPointerId)
        val second = ev.findPointerIndex(current.secondPointerId)
        if (first < 0 || second < 0) return
        val angle = angleBetween(ev, first, second)
        current.total += FreeformPlacement.normalizeRotation(angle - current.lastAngle)
        current.lastAngle = angle
        if (!current.started) {
            if (abs(current.total) < TWIST_SLOP_DEGREES) return
            current.started = true
            current.total = 0f
        }
        val rotation =
            FreeformPlacement.normalizeRotation(current.placement.rotation + current.total)
        val straight = abs(rotation) <= STRAIGHT_THRESHOLD_DEGREES
        if (straight && !current.straight) {
            current.view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        current.straight = straight
        current.container.rotateFreeform(
            current.view,
            current.placement,
            if (straight) 0f else rotation,
            current.center[0],
            current.center[1],
        )
    }

    private fun finishTwist() {
        val current = twist ?: return
        twist = null
        if (!current.started || !current.isValid()) return
        current.container.commitPlacement(current.view)
        launcher.modelWriter.updateFreeformInDatabase(listOf(current.item))
        current.view.announceForAccessibility(
            launcher.getString(
                R.string.freeform_item_rotated,
                current.item.freeform?.rotation?.roundToInt() ?: 0,
            )
        )
    }

    private fun cancelTwist() {
        val current = twist ?: return
        twist = null
        if (current.started && current.isValid()) {
            current.container.setFreeformPlacement(current.view, current.original)
        }
    }

    override fun onTouchControllerDestroyed() {
        cancelTwist()
        heldView = null
    }

    companion object {
        private const val TWIST_SLOP_DEGREES = 3f
        private const val STRAIGHT_THRESHOLD_DEGREES = 2f
    }
}
