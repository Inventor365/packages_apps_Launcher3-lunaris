/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.launcher3.util

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import androidx.core.graphics.ColorUtils
import com.android.internal.R as InternalR
import com.android.internal.graphics.drawable.AxBlurCustomization
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.launcher3.R
import com.android.launcher3.dagger.ActivityContextSingleton
import com.android.launcher3.util.WindowBlurState.WINDOW_BLUR_STATE
import com.android.launcher3.views.ActivityContext
import javax.inject.Inject
import javax.inject.Named

/**
 * Quickstep implementation of the helper class that creates and updates the blur drawable used for
 * the homescreen popup and customization bottom sheets.
 */
@ActivityContextSingleton
class QuickstepBackgroundBlurHelper
@Inject
constructor(
    private val activityContext: ActivityContext,
    @Named(WINDOW_BLUR_STATE) private val blurState: ListenableRef<Boolean>,
) : BlurBackgroundHelper() {

    private val context = activityContext.asContext()

    private val folderBlurRadius = context.resources.getDimension(R.dimen.folder_blur_radius)

    private val popupBlurRadius = context.resources.getDimensionPixelSize(R.dimen.popup_blur_radius)

    override fun isBlurEnabled(): Boolean = blurState.value

    private fun drawBackgroundSnapshot(canvas: Canvas) {
        val dragLayer = activityContext.dragLayer
        val width = dragLayer.width
        val height = dragLayer.height
        if (
            !canvas.isHardwareAccelerated ||
                !dragLayer.isHardwareAccelerated ||
                width <= 0 ||
                height <= 0
        ) {
            return
        }

        val snapshot = RenderNode("launcherBackgroundSnapshot")
        snapshot.setPosition(0, 0, width, height)
        snapshot.setForceDarkAllowed(false)
        try {
            val recordingCanvas = snapshot.beginRecording(width, height)
            try {
                dragLayer.draw(recordingCanvas)
            } finally {
                snapshot.endRecording()
            }
            val bitmap = HardwareRenderer.createHardwareBitmap(snapshot, width, height) ?: return
            canvas.drawBitmap(bitmap, 0f, 0f, null)
        } finally {
            snapshot.discardDisplayList()
        }
    }

    override fun isPopupBlurEnabled(): Boolean = isBlurEnabled()

    override fun createBottomSheetBlurBackground(background: Drawable, view: View): Drawable? {
        val dragLayer = activityContext.dragLayer
        if (
            !isBlurEnabled() ||
                !dragLayer.isHardwareAccelerated ||
                dragLayer.width == 0 ||
                dragLayer.height == 0 ||
                background !is GradientDrawable
        ) {
            return null
        }
        val viewRoot = dragLayer.viewRootImpl ?: return null
        val surface =
            background.constantState?.newDrawable()?.mutate() as? GradientDrawable ?: return null
        val radii = getBlurCornerRadii(surface, view)
        val blurDrawable =
            viewRoot.createBackgroundBlurDrawable()?.apply {
                setVisible(false, false)
                applyCustomizationToBlurDrawable(this, folderBlurRadius)
                radii.applyTo(this)
            } ?: return null

        // Each sheet owns its snapshot so the icon picker can sit above the app info sheet.
        val backdrop = RenderNode("bottomSheetBlur")
        val recordingCanvas = backdrop.beginRecording(dragLayer.width, dragLayer.height)
        try {
            drawBackgroundSnapshot(recordingCanvas)
        } finally {
            backdrop.endRecording()
        }
        backdrop.setPosition(0, 0, dragLayer.width, dragLayer.height)
        val resolvedBackdropRadius =
            AxBlurCustomization.getInstance(context).state.resolveRadius(context, folderBlurRadius)
        backdrop.setRenderEffect(
            if (resolvedBackdropRadius > 0.5f) {
                RenderEffect.createBlurEffect(
                    resolvedBackdropRadius,
                    resolvedBackdropRadius,
                    Shader.TileMode.CLAMP,
                )
            } else {
                null
            }
        )
        surface.setColor(getBlurSurfaceColor())

        return object : LayerDrawable(arrayOf(blurDrawable, surface)) {
            private val clipPath = Path()
            private val cornerRadii =
                floatArrayOf(
                    radii.topLeft,
                    radii.topLeft,
                    radii.topRight,
                    radii.topRight,
                    radii.bottomRight,
                    radii.bottomRight,
                    radii.bottomLeft,
                    radii.bottomLeft,
                )

            override fun onBoundsChange(bounds: Rect) {
                super.onBoundsChange(bounds)
                background.bounds = bounds
                clipPath.reset()
                clipPath.addRoundRect(
                    bounds.left.toFloat(),
                    bounds.top.toFloat(),
                    bounds.right.toFloat(),
                    bounds.bottom.toFloat(),
                    cornerRadii,
                    Path.Direction.CW,
                )
            }

            override fun draw(canvas: Canvas) {
                if (!isVisible) {
                    return
                }
                // Software snapshots must not disable a blur region still used on screen.
                if (!canvas.isHardwareAccelerated) {
                    background.draw(canvas)
                    return
                }
                if (!isBlurEnabled()) {
                    blurDrawable.setVisible(false, false)
                    background.draw(canvas)
                    return
                }
                blurDrawable.setVisible(true, false)
                blurDrawable.bounds = bounds
                blurDrawable.draw(canvas)
                val saveCount = canvas.save()
                canvas.clipPath(clipPath)
                canvas.translate(-view.left.toFloat(), -view.top.toFloat())
                canvas.drawRenderNode(backdrop)
                canvas.restoreToCount(saveCount)
                surface.draw(canvas)
            }

            override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
                if (!visible) {
                    backdrop.discardDisplayList()
                }
                return super.setVisible(visible, restart)
            }
        }
    }

    override fun applyPopupBlurBackground(view: View) {
        if (!isPopupBlurEnabled()) {
            return
        }
        val surfaceDrawable = view.background ?: return
        if (
            surfaceDrawable is LayerDrawable &&
                surfaceDrawable.numberOfLayers > 1 &&
                surfaceDrawable.getDrawable(0) is BackgroundBlurDrawable
        ) {
            return
        }

        val viewRoot = activityContext.dragLayer.viewRootImpl ?: return
        val surface = surfaceDrawable.mutate()
        val blurDrawable =
            viewRoot.createBackgroundBlurDrawable()?.apply {
                applyCustomizationToBlurDrawable(this, popupBlurRadius.toFloat())
                getBlurCornerRadii(surface, view).applyTo(this)
                setVisible(true, false)
            } ?: return
        view.background =
            object : LayerDrawable(arrayOf(blurDrawable, surface)) {
                override fun draw(canvas: Canvas) {
                    if (canvas.isHardwareAccelerated) {
                        super.draw(canvas)
                    } else {
                        surface.draw(canvas)
                    }
                }
            }
        view.invalidate()
    }

    private data class BlurCornerRadii(
        val topLeft: Float,
        val topRight: Float,
        val bottomLeft: Float,
        val bottomRight: Float,
    ) {
        fun applyTo(blurDrawable: BackgroundBlurDrawable) {
            blurDrawable.setCornerRadius(topLeft, topRight, bottomLeft, bottomRight)
        }
    }

    private fun getBlurCornerRadii(drawable: Drawable, view: View): BlurCornerRadii {
        if (drawable is GradientDrawable) {
            drawable.cornerRadii?.let { radii ->
                if (radii.size >= 8) {
                    return BlurCornerRadii(
                        maxOf(radii[0], radii[1]),
                        maxOf(radii[2], radii[3]),
                        maxOf(radii[6], radii[7]),
                        maxOf(radii[4], radii[5]),
                    )
                }
            }
            val radius = drawable.cornerRadius
            if (radius > 0f) {
                return BlurCornerRadii(radius, radius, radius, radius)
            }
        }
        val fallback = Themes.getDialogCornerRadius(view.context)
        return BlurCornerRadii(fallback, fallback, fallback, fallback)
    }

    override fun getPopupBlurSurfaceColor(fallbackColor: Int): Int {
        if (!isPopupBlurEnabled() || fallbackColor == Color.TRANSPARENT) {
            return fallbackColor
        }
        return getBlurSurfaceColor()
    }

    private fun applyCustomizationToBlurDrawable(
        blurDrawable: BackgroundBlurDrawable,
        defaultRadiusPx: Float,
    ) {
        val state = AxBlurCustomization.getInstance(context).state
        blurDrawable.setBlurRadius(state.resolveRadius(context, defaultRadiusPx).toInt())
        val rim = state.rim
        if (rim != null && rim.isLiquidGlass()) {
            val density = context.resources.displayMetrics.density
            blurDrawable.setLiquidGlass(
                rim.resolveLiquidRefractionPx(density),
                rim.resolveLiquidBevelWidthPx(density),
                rim.resolveLiquidChroma(),
                rim.resolveLiquidEdgePower(),
            )
        } else {
            blurDrawable.setLiquidGlass(0f, 0f, 0f, 0f)
        }
    }

    private fun getBlurSurfaceColor(): Int {
        val color =
            try {
                context.getColor(InternalR.color.surface_effect_0)
            } catch (_: Exception) {
                context.getColor(R.color.materialColorSurfaceContainer)
            }
        return if (Color.alpha(color) < 255) {
            color
        } else {
            ColorUtils.setAlphaComponent(color, (0.60f * 255).toInt())
        }
    }
}
