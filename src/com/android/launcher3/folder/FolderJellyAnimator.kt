/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.folder

import android.animation.ValueAnimator
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.android.launcher3.ShortcutAndWidgetContainer
import kotlin.math.abs
import kotlin.math.hypot

class FolderJellyAnimator(private val view: View) {

    data class HandoffState(
        val scaleX: Float,
        val scaleY: Float,
        val velocityX: Float,
        val velocityY: Float,
    )

    private val directionalDistPx = DIRECTIONAL_DISTANCE_DP * view.resources.displayMetrics.density
    private var lastVelocityX = 0f
    private var lastVelocityY = 0f

    private val scaleXSpring =
        SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f)
            addUpdateListener { _, _, velocity -> lastVelocityX = velocity }
            addEndListener { _, canceled, _, _ ->
                lastVelocityX = 0f
                if (!canceled) maybeResetPivot()
            }
        }

    private val scaleYSpring =
        SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f)
            addUpdateListener { _, _, velocity -> lastVelocityY = velocity }
            addEndListener { _, canceled, _, _ ->
                lastVelocityY = 0f
                if (!canceled) maybeResetPivot()
            }
        }

    val isRunning: Boolean
        get() = scaleXSpring.isRunning || scaleYSpring.isRunning

    @JvmOverloads
    fun playOpenJelly(
        travelDx: Float,
        travelDy: Float,
        targetScale: Float = 1f,
        pivotX: Float =
            if (view.width > 0) view.width / 2f else (view.layoutParams?.width ?: 0) / 2f,
        pivotY: Float =
            if (view.height > 0) view.height / 2f else (view.layoutParams?.height ?: 0) / 2f,
    ) {
        if (!canAnimate()) return

        if (pivotX > 0f && pivotY > 0f) {
            setPivot(pivotX, pivotY)
        }

        val axisBias = resolveAxisBias(travelDx, travelDy)
        val directional = OPEN_DIRECTIONAL_IMPULSE * targetScale
        val expansion = OPEN_EXPANSION_IMPULSE * targetScale
        val velocityX = -axisBias * directional + expansion
        val velocityY = axisBias * directional + expansion

        startSprings(
            startScaleX = view.scaleX,
            startScaleY = view.scaleY,
            targetScale = targetScale,
            velocityX = velocityX,
            velocityY = velocityY,
            stiffness = SCALE_STIFFNESS,
            dampingRatio = SCALE_DAMPING,
        )
    }

    @JvmOverloads
    fun playCloseJelly(
        travelDx: Float,
        travelDy: Float,
        pivotX: Float,
        pivotY: Float,
        targetScale: Float = 1f,
        amplitudeScale: Float = 1f,
    ) {
        if (!canAnimate()) return

        if (pivotX > 0f && pivotY > 0f) {
            setPivot(pivotX, pivotY)
        }

        val axisBias = resolveAxisBias(travelDx, travelDy)
        val directional = CLOSE_DIRECTIONAL_IMPULSE * amplitudeScale * targetScale
        val compression = CLOSE_COMPRESSION_IMPULSE * amplitudeScale * targetScale
        val velocityX = -axisBias * directional - compression
        val velocityY = axisBias * directional - compression

        startSprings(
            startScaleX = targetScale,
            startScaleY = targetScale,
            targetScale = targetScale,
            velocityX = velocityX,
            velocityY = velocityY,
            stiffness = SCALE_STIFFNESS,
            dampingRatio = SCALE_DAMPING,
        )
    }

    @JvmOverloads
    fun continueCloseJelly(
        state: HandoffState,
        pivotX: Float,
        pivotY: Float,
        targetScale: Float = 1f,
    ) {
        if (!canAnimate()) return

        if (pivotX > 0f && pivotY > 0f) {
            setPivot(pivotX, pivotY)
        }

        startSprings(
            startScaleX = state.scaleX * targetScale,
            startScaleY = state.scaleY * targetScale,
            targetScale = targetScale,
            velocityX = state.velocityX * targetScale,
            velocityY = state.velocityY * targetScale,
            stiffness = SCALE_STIFFNESS,
            dampingRatio = SCALE_DAMPING,
        )
    }

    fun consumeHandoffState(): HandoffState? {
        if (!isRunning) {
            reset()
            return null
        }
        val state =
            HandoffState(
                scaleX = view.scaleX,
                scaleY = view.scaleY,
                velocityX = lastVelocityX,
                velocityY = lastVelocityY,
            )
        reset()
        return state
    }

    fun cancel() {
        if (scaleXSpring.isRunning) scaleXSpring.cancel()
        if (scaleYSpring.isRunning) scaleYSpring.cancel()
        lastVelocityX = 0f
        lastVelocityY = 0f
    }

    @JvmOverloads
    fun reset(targetScale: Float = 1f) {
        cancel()
        if (view.scaleX != targetScale) {
            view.scaleX = targetScale
        }
        if (view.scaleY != targetScale) {
            view.scaleY = targetScale
        }
        maybeResetPivot()
    }

    private val isRotatedItem: Boolean
        get() = view.rotation != 0f && view.parent is ShortcutAndWidgetContainer

    private fun setPivot(pivotX: Float, pivotY: Float) {
        if (isRotatedItem) return
        view.pivotX = pivotX
        view.pivotY = pivotY
    }

    private fun maybeResetPivot() {
        if (isRotatedItem) return
        if (!isRunning && abs(view.scaleX - 1f) < PIVOT_RESET_EPSILON
            && abs(view.scaleY - 1f) < PIVOT_RESET_EPSILON
        ) {
            view.resetPivot()
        }
    }

    private fun canAnimate(): Boolean {
        return ValueAnimator.areAnimatorsEnabled() && view.isAttachedToWindow
    }

    private fun startSprings(
        startScaleX: Float,
        startScaleY: Float,
        targetScale: Float,
        velocityX: Float,
        velocityY: Float,
        stiffness: Float,
        dampingRatio: Float,
    ) {
        if (!startScaleX.isFinite() || !startScaleY.isFinite() || !targetScale.isFinite()
            || !velocityX.isFinite() || !velocityY.isFinite() || targetScale <= 0f
        ) {
            return
        }
        cancel()

        val minScale = MIN_SAFE_SCALE * targetScale
        val maxScale = MAX_SAFE_SCALE * targetScale
        val clampedStartX = startScaleX.coerceIn(minScale, maxScale)
        val clampedStartY = startScaleY.coerceIn(minScale, maxScale)
        view.scaleX = clampedStartX
        view.scaleY = clampedStartY

        scaleXSpring.spring.apply {
            this.stiffness = stiffness
            this.dampingRatio = dampingRatio
        }
        scaleYSpring.spring.apply {
            this.stiffness = stiffness
            this.dampingRatio = dampingRatio
        }

        scaleXSpring.setStartValue(clampedStartX)
        scaleYSpring.setStartValue(clampedStartY)
        scaleXSpring.setStartVelocity(velocityX)
        scaleYSpring.setStartVelocity(velocityY)
        scaleXSpring.animateToFinalPosition(targetScale)
        scaleYSpring.animateToFinalPosition(targetScale)
    }

    private fun resolveAxisBias(dx: Float, dy: Float): Float {
        val dist = hypot(dx, dy)
        if (dist <= 1f) return DEFAULT_AXIS_BIAS

        val normDx = dx / dist
        val normDy = dy / dist
        val rawBias = (normDx * normDx) - (normDy * normDy)
        val distWeight = if (directionalDistPx > 0f) (dist / directionalDistPx).coerceIn(0f, 1f) else 1f
        val blended = DEFAULT_AXIS_BIAS * (1f - distWeight) + rawBias * distWeight
        return if (abs(blended) < MIN_AXIS_BIAS) {
            if (blended >= 0f) MIN_AXIS_BIAS else -MIN_AXIS_BIAS
        } else {
            blended
        }
    }

    companion object {
        const val OPEN_TRIGGER_PROGRESS = 0.86f
        const val SPRING_CLOSE_IMPACT_PROGRESS = 0.96f
        const val SPRING_OPEN_FALLBACK_FRACTION = 0.35f
        const val SPRING_CLOSE_FALLBACK_FRACTION = 0.48f
        const val MULTI_SPAN_CLOSE_AMPLITUDE = 0.6f

        private const val DIRECTIONAL_DISTANCE_DP = 72f
        private const val DEFAULT_AXIS_BIAS = -0.80f
        private const val MIN_AXIS_BIAS = 0.65f

        private const val SCALE_STIFFNESS = 300f
        private const val SCALE_DAMPING = 0.38f

        private const val OPEN_DIRECTIONAL_IMPULSE = 1.05f
        private const val OPEN_EXPANSION_IMPULSE = 0.28f

        private const val CLOSE_DIRECTIONAL_IMPULSE = 1.75f
        private const val CLOSE_COMPRESSION_IMPULSE = 0.55f

        private const val MIN_SAFE_SCALE = 0.75f
        private const val MAX_SAFE_SCALE = 1.25f
        private const val PIVOT_RESET_EPSILON = 0.001f
    }
}
