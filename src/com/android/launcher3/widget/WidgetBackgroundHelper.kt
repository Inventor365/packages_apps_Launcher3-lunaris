/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

package com.android.launcher3.widget

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ScaleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.VectorDrawable
import android.util.TypedValue
import android.view.CrossWindowBlurListeners
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.AnalogClock
import android.widget.ImageView
import android.widget.RemoteViews.RemoteViewOutlineProvider
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.android.axion.blur.ui.view.AxViewBackdropBlur
import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class WidgetBackgroundHelper(private val hostView: LauncherAppWidgetHostView) {

    private val backdropBlur = AxViewBackdropBlur(hostView, false)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackPath = Path()
    private val targetRect = RectF()
    private val frameBounds = RectF()
    private val panelFrame = RectF()
    private val contentRect = RectF()
    private val imageRect = RectF()
    private val panelRadii = FloatArray(8)

    private var widgetBlurEnabled = false
    private var clearBackgroundEnabled = false
    private var blurDepth = 0
    private var resolvedTintColor = Color.TRANSPARENT
    private var crossWindowBlurEnabled = false
    private var panelTargets: List<View> = emptyList()
    private var attached = false
    private var eligible = false
    private var suppressGlassBackdrop = false

    private val crossWindowBlurListener = Consumer<Boolean> { enabled ->
        crossWindowBlurEnabled = enabled
        updateBlurState()
        hostView.invalidate()
    }

    private val prefChangeListener = LauncherPrefChangeListener { key ->
        if (key == LauncherPrefs.WIDGET_BLUR.sharedPrefKey ||
            key == LauncherPrefs.WIDGET_CLEAR_BACKGROUND.sharedPrefKey ||
            key == LauncherPrefs.BLUR_DEPTH.sharedPrefKey
        ) {
            updatePreferences()
        }
    }

    private val reapplyRunnable = Runnable {
        if (!attached || !eligible) return@Runnable
        if (shouldClearBackgrounds()) {
            applyPassAndRefresh()
            updateBlurState()
            hostView.invalidate()
        }
    }

    init {
        backdropBlur.setOnInvalidationListener { hostView.invalidate() }
    }

    fun hasActiveGlass(): Boolean =
        widgetBlurEnabled && eligible && panelTargets.isNotEmpty()

    fun shouldClearBackgrounds(): Boolean =
        (widgetBlurEnabled || clearBackgroundEnabled) && eligible

    fun getTintColor(): Int = resolvedTintColor

    fun getBlurDepth(): Int = blurDepth

    fun getGlassCornerRadius(): Float {
        val target = panelTargets.singleOrNull() ?: return defaultWidgetCornerRadius()
        if (!targetBounds(target, targetRect, narrow = true)) return defaultWidgetCornerRadius()
        val shape = target.panelShape()
        val maxRadius = min(targetRect.width(), targetRect.height()) / 2f
        val ownRadius = when {
            shape?.shape == GradientDrawable.OVAL -> maxRadius
            shape != null && shape.cornerRadius > 0f -> shape.cornerRadius
            target.clipToOutline && target.outlineProvider is RemoteViewOutlineProvider ->
                (target.outlineProvider as RemoteViewOutlineProvider).radius.takeIf { it > 0f }
            else -> null
        }
        return min(ownRadius ?: defaultWidgetCornerRadius(), maxRadius)
    }

    fun setSuppressGlassBackdrop(suppress: Boolean) {
        if (suppressGlassBackdrop == suppress) return
        suppressGlassBackdrop = suppress
        if (suppress) {
            backdropBlur.setEnabled(false)
        } else if (attached && eligible) {
            updateBlurState()
            hostView.invalidate()
        }
    }

    fun onConfigurationChanged() {
        if (!attached || !eligible || !widgetBlurEnabled) return
        resolvedTintColor = computeWidgetTintColor(hostView.context)
        backdropBlur.setOverlayColor(resolvedTintColor)
        fallbackPaint.color = resolvedTintColor
        hostView.invalidate()
    }

    fun onAttachedToWindow() {
        attached = true
        eligible = computeEligible()
        if (!eligible) {
            backdropBlur.setEnabled(false)
            return
        }
        backdropBlur.setOnCustomizationChangedListener {
            updateBlurState()
            hostView.invalidate()
        }
        backdropBlur.onAttachedToWindow()
        val blurListeners = CrossWindowBlurListeners.getInstance()
        crossWindowBlurEnabled = blurListeners.isCrossWindowBlurEnabled
        blurListeners.addListener(hostView.context.mainExecutor, crossWindowBlurListener)
        LauncherPrefs.get(hostView.context).addListener(
            prefChangeListener,
            LauncherPrefs.WIDGET_BLUR,
            LauncherPrefs.WIDGET_CLEAR_BACKGROUND,
            LauncherPrefs.BLUR_DEPTH,
        )
        updatePreferences()
    }

    fun onDetachedFromWindow() {
        attached = false
        eligible = false
        suppressGlassBackdrop = false
        hostView.removeCallbacks(reapplyRunnable)
        backdropBlur.setOnCustomizationChangedListener(null)
        backdropBlur.setEnabled(false)
        backdropBlur.onDetachedFromWindow()
        CrossWindowBlurListeners.getInstance().removeListener(crossWindowBlurListener)
        LauncherPrefs.get(hostView.context).removeListener(
            prefChangeListener,
            LauncherPrefs.WIDGET_BLUR,
            LauncherPrefs.WIDGET_CLEAR_BACKGROUND,
            LauncherPrefs.BLUR_DEPTH,
        )
        panelTargets = emptyList()
    }

    fun onWindowVisibilityChanged(visibility: Int) {
        if (!attached || !eligible) return
        if (visibility == View.VISIBLE) {
            updatePreferences()
        } else {
            backdropBlur.setEnabled(false)
        }
    }

    fun onVisibilityAggregated(isVisible: Boolean) {
        backdropBlur.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            backdropBlur.setEnabled(false)
        } else if (attached && eligible) {
            updateBlurState()
        }
    }

    fun verifyDrawable(who: Drawable): Boolean = backdropBlur.verifyDrawable(who)

    fun onUpdateAppWidget() {
        if (!attached || !eligible || !shouldClearBackgrounds()) return
        if (hostView.width > 0 && hostView.height > 0 && !hostView.isLayoutRequested) {
            applyPassAndRefresh()
            updateBlurState()
            hostView.invalidate()
        } else {
            hostView.removeCallbacks(reapplyRunnable)
            hostView.post(reapplyRunnable)
        }
    }

    fun onLayout() {
        if (!attached || !eligible) return
        if (!shouldClearBackgrounds()) {
            if (panelTargets.isNotEmpty()) {
                panelTargets = emptyList()
                backdropBlur.clear()
            }
            return
        }
        if (applyPassAndRefresh()) {
            hostView.invalidate()
        }
        updateBlurState()
    }

    fun drawGlassBackdrop(canvas: Canvas) {
        if (suppressGlassBackdrop || !widgetBlurEnabled || !eligible || hostView.visibility != View.VISIBLE) {
            if (canvas.isHardwareAccelerated && backdropBlur.isEnabled()) {
                backdropBlur.setEnabled(false)
            }
            return
        }
        if (hostView.width <= 0 || hostView.height <= 0) {
            if (canvas.isHardwareAccelerated && backdropBlur.isEnabled()) {
                backdropBlur.setEnabled(false)
            }
            return
        }

        val targets = resolveActiveTargets()
        if (targets.isEmpty()) {
            if (canvas.isHardwareAccelerated && backdropBlur.isEnabled()) {
                backdropBlur.setEnabled(false)
            }
            return
        }

        val hardware = canvas.isHardwareAccelerated
        if (hardware) {
            updateBlurState()
        }
        val blurActive = hardware && backdropBlur.isEnabled()

        computePanelFrame(targets)
        for (i in targets.indices) {
            drawTargetPanel(canvas, targets[i], blurActive)
        }
    }

    private fun updatePreferences() {
        if (!eligible) {
            backdropBlur.setEnabled(false)
            return
        }
        val context = hostView.context
        val prevBlur = widgetBlurEnabled
        val prevShouldClear = prevBlur || clearBackgroundEnabled

        widgetBlurEnabled = LauncherPrefs.WIDGET_BLUR.get(context)
        clearBackgroundEnabled = LauncherPrefs.WIDGET_CLEAR_BACKGROUND.get(context)
        blurDepth = maxOf(0, LauncherPrefs.BLUR_DEPTH.get(context))

        resolvedTintColor = computeWidgetTintColor(context)
        backdropBlur.setBlurRadiusPx(blurDepth.toFloat())
        backdropBlur.setOverlayColor(resolvedTintColor)
        fallbackPaint.color = resolvedTintColor

        val nowShouldClear = widgetBlurEnabled || clearBackgroundEnabled
        if (prevShouldClear && (prevBlur != widgetBlurEnabled || !nowShouldClear)) {
            restoreClearedBackgrounds(hostView)
            panelTargets = emptyList()
            backdropBlur.clear()
        }

        if (nowShouldClear) {
            if (hostView.width > 0 && hostView.height > 0) {
                applyPassAndRefresh()
            } else {
                hostView.removeCallbacks(reapplyRunnable)
                hostView.post(reapplyRunnable)
            }
        }

        updateBlurState()
        hostView.invalidate()
    }

    private fun computeEligible(): Boolean {
        if (hostView is PendingAppWidgetHostView) return false
        var current = hostView.parent
        while (current is View) {
            if (current is WidgetCell) return false
            current = current.parent
        }
        return true
    }

    private fun canBlur(): Boolean {
        return !suppressGlassBackdrop &&
            widgetBlurEnabled &&
            crossWindowBlurEnabled &&
            eligible &&
            panelTargets.isNotEmpty() &&
            (backdropBlur.resolveBlurRadiusPx(blurDepth.toFloat()) > 0f ||
                backdropBlur.isTintOverrideEnabled() ||
                backdropBlur.isLiquidGlassActive()) &&
            hostView.isAttachedToWindow &&
            hostView.isHardwareAccelerated &&
            hostView.isShown &&
            hostView.windowVisibility == View.VISIBLE &&
            hostView.width > 0 &&
            hostView.height > 0
    }

    private fun updateBlurState() {
        backdropBlur.setEnabled(canBlur())
    }

    private fun applyPassAndRefresh(): Boolean {
        val hostArea = contentArea()
        if (hostArea <= 0) return false
        val sections = sectionPanels(hostArea)
        clearLargeBackgrounds(hostArea, sections)
        return refreshTargets(hostArea, sections)
    }

    private fun refreshTargets(hostArea: Int, sections: List<View>): Boolean {
        val next = findPanelTargets(hostArea, sections)
        if (next == panelTargets) return false
        for (i in panelTargets.indices) {
            val old = panelTargets[i]
            if (old !in next) {
                backdropBlur.clear(old)
            }
        }
        panelTargets = next
        return true
    }

    private fun resolveActiveTargets(): List<View> {
        if (panelTargets.isNotEmpty()) {
            var allValid = true
            for (i in panelTargets.indices) {
                val target = panelTargets[i]
                if (!target.isAttachedToWindow || !target.isInside(hostView)) {
                    allValid = false
                    break
                }
            }
            if (allValid) return panelTargets
        }
        val hostArea = contentArea()
        if (hostArea > 0) {
            refreshTargets(hostArea, sectionPanels(hostArea))
        }
        return panelTargets
    }

    private fun drawTargetPanel(canvas: Canvas, target: View, blurActive: Boolean) {
        if (!targetBounds(target, targetRect, narrow = true)) return

        val left = targetRect.left.roundToInt()
        val top = targetRect.top.roundToInt()
        val right = targetRect.right.roundToInt()
        val bottom = targetRect.bottom.roundToInt()
        if (right <= left || bottom <= top) return

        val shape = target.panelShape()
        val isOval = shape?.shape == GradientDrawable.OVAL
        val maxRadius = min(targetRect.width(), targetRect.height()) / 2f
        val ownRadius = when {
            isOval -> maxRadius
            shape != null && shape.cornerRadius > 0f -> shape.cornerRadius
            target.clipToOutline && target.outlineProvider is RemoteViewOutlineProvider ->
                (target.outlineProvider as RemoteViewOutlineProvider).radius.takeIf { it > 0f }
            else -> null
        }
        val cornerRadius = min(ownRadius ?: defaultWidgetCornerRadius(), maxRadius)
        val cornerRadii = when {
            isOval -> null
            else -> shape?.perCornerRadii(targetRect)
                ?: if (ownRadius == null) {
                    frameRadii(targetRect, cornerRadius) ?: target.joinedRadii(cornerRadius)
                } else {
                    null
                }
        }

        val drewBlur = if (blurActive) {
            if (cornerRadii != null) {
                backdropBlur.draw(canvas, target, left, top, right, bottom, cornerRadii)
            } else {
                backdropBlur.draw(canvas, target, left, top, right, bottom, cornerRadius)
            }
        } else {
            false
        }

        if (!drewBlur && Color.alpha(resolvedTintColor) > 0) {
            if (cornerRadii != null) {
                fallbackPath.rewind()
                fallbackPath.addRoundRect(targetRect, cornerRadii, Path.Direction.CW)
                canvas.drawPath(fallbackPath, fallbackPaint)
            } else if (cornerRadius > 0f) {
                canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, fallbackPaint)
            } else {
                canvas.drawRect(targetRect, fallbackPaint)
            }
        }
    }

    private fun computeWidgetTintColor(context: Context): Int {
        val baseColor = materialWidgetColor(context) ?: context.getColor(R.color.appseat_color)
        val alpha = (255f * DEFAULT_OPACITY / 100f).roundToInt()
        return ColorUtils.setAlphaComponent(baseColor, alpha)
    }

    private fun materialWidgetColor(context: Context): Int? {
        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val name = if (isNight) "system_widget_background_dark" else "system_widget_background_light"
        val id = context.resources.getIdentifier(name, "color", "android")
        if (id == 0) return null
        return runCatching { context.getColor(id) }.getOrNull()
    }

    private fun defaultWidgetCornerRadius(): Float {
        if (hostView.hasEnforcedCornerRadius() && hostView.enforcedCornerRadius > 0f) {
            return hostView.enforcedCornerRadius
        }
        return runCatching {
            Resources.getSystem().getDimension(android.R.dimen.system_app_widget_background_radius)
        }.getOrElse {
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                DEFAULT_WIDGET_CORNER_DP,
                hostView.resources.displayMetrics,
            )
        }
    }

    private fun clearLargeBackgrounds(hostArea: Int, sections: List<View>) {
        if (hostArea <= 0) return
        val colors = LinkedHashSet<Int>()
        val sectionSet = if (sections.isEmpty()) emptySet() else sections.toSet()
        clearLargeBackgrounds(hostView, hostArea, colors, sectionSet)
        if (colors.isNotEmpty()) {
            clearMatchingBackgrounds(hostView, colors)
        }
    }

    private fun clearLargeBackgrounds(
        group: ViewGroup,
        hostArea: Int,
        colors: MutableSet<Int>,
        sections: Set<View>,
    ) {
        if (group is AdapterView<*>) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val isLargeArea = child.width * child.height >= hostArea * LARGE_BACKGROUND_RATIO
            val isLarge = isLargeArea || (sections.isNotEmpty() && child in sections)

            if (isLarge && widgetBlurEnabled && child.hasNonRectangularShape()) {
                if (child.getTag(R.id.widget_bg_cleared) == true) {
                    child.setTag(R.id.widget_bg_cleared, null)
                    child.setTag(R.id.widget_bg_original_alpha, null)
                    child.setTag(R.id.widget_bg_original_image_alpha, null)
                }
                if (child is ViewGroup) {
                    clearLargeBackgrounds(child, hostArea, colors, sections)
                }
                continue
            }

            if (isLarge) {
                child.background?.takeIf { it.isFilled() }?.let { bg ->
                    if (isLargeArea) {
                        (child.backgroundTintList?.defaultColor ?: bg.fillColor())?.let {
                            colors.add(it)
                        }
                    }
                    if (child.getTag(R.id.widget_bg_original_alpha) == null) {
                        child.setTag(R.id.widget_bg_original_alpha, bg.alpha)
                    }
                    val mutated = bg.mutate()
                    mutated.alpha = 0
                    if (mutated !== bg) {
                        child.background = mutated
                    }
                    child.setTag(R.id.widget_bg_cleared, true)
                }

                if (child is ImageView && child.imageAlpha != 0) {
                    val isVectorShape = child.isShapeImage()
                    val isPlainShapeImage = !isVectorShape &&
                        child.drawable?.let {
                            it.isPlainShape() && it.isFilled() && !it.isLevelBased()
                        } == true
                    if (isVectorShape || isPlainShapeImage) {
                        (child.imageTintList?.defaultColor ?: child.drawable?.fillColor())?.let {
                            colors.add(it)
                        }
                        if (child.getTag(R.id.widget_bg_original_image_alpha) == null) {
                            child.setTag(R.id.widget_bg_original_image_alpha, child.imageAlpha)
                        }
                        child.imageAlpha = 0
                        child.setTag(R.id.widget_bg_cleared, true)
                    }
                }
            }

            if (child is ViewGroup) {
                clearLargeBackgrounds(child, hostArea, colors, sections)
            }
        }
    }

    private fun clearMatchingBackgrounds(group: ViewGroup, colors: Set<Int>) {
        if (group is AdapterView<*>) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is TextView || child is ViewGroup) {
                child.background?.takeIf { it.isFilled() && it.alpha != 0 }?.let { bg ->
                    val color = child.backgroundTintList?.defaultColor ?: bg.fillColor()
                    if (color != null && colors.any { it.matchesColor(color) }) {
                        if (child.getTag(R.id.widget_bg_original_alpha) == null) {
                            child.setTag(R.id.widget_bg_original_alpha, bg.alpha)
                        }
                        val mutated = bg.mutate()
                        mutated.alpha = 0
                        if (mutated !== bg) {
                            child.background = mutated
                        }
                    }
                }
            }
            if (child is ViewGroup) {
                clearMatchingBackgrounds(child, colors)
            }
        }
    }

    private fun restoreClearedBackgrounds(group: ViewGroup) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            (child.getTag(R.id.widget_bg_original_alpha) as? Int)?.let { alpha ->
                child.background?.let { bg ->
                    val mutated = bg.mutate()
                    mutated.alpha = alpha
                    if (mutated !== bg) {
                        child.background = mutated
                    }
                }
                child.setTag(R.id.widget_bg_original_alpha, null)
            }
            (child.getTag(R.id.widget_bg_original_image_alpha) as? Int)?.let { alpha ->
                (child as? ImageView)?.imageAlpha = alpha
                child.setTag(R.id.widget_bg_original_image_alpha, null)
            }
            if (child.getTag(R.id.widget_bg_cleared) == true) {
                child.setTag(R.id.widget_bg_cleared, null)
            }
            if (child is ViewGroup) {
                restoreClearedBackgrounds(child)
            }
        }
    }

    private fun findPanelTargets(hostArea: Int, rawSections: List<View>): List<View> {
        val single = findPanelTarget(hostArea)
        val sections = withoutStacked(rawSections)
        if (sections.isEmpty() || single == null) {
            return sections.ifEmpty { listOfNotNull(single) }
        }
        if (single in sections) return sections
        var sectionAreaSum = 0
        for (i in sections.indices) {
            sectionAreaSum += sections[i].area()
        }
        return if (single.area() > sectionAreaSum) listOf(single) else sections
    }

    private fun findPanelTarget(hostArea: Int): View? {
        if (hostArea <= 0) return null

        var best: View? = null
        var bestArea = 0

        fun visit(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue

                val area = child.area()
                if (child.hasPanel() && area >= hostArea * LARGE_BACKGROUND_RATIO && area >= bestArea) {
                    best = child
                    bestArea = area
                }
                if (child is ViewGroup) visit(child)
            }
        }

        visit(hostView)
        return best
    }

    private fun sectionPanels(hostArea: Int): List<View> {
        if (hostArea <= 0) return emptyList()

        fun visit(group: ViewGroup): List<View>? {
            if (group is AdapterView<*>) return null
            var matches: ArrayList<View>? = null
            var areaSum = 0
            val minWidth = group.width * SECTION_SPAN
            val minHeight = group.height * SECTION_SPAN
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                val area = child.area()
                if (child.visibility == View.VISIBLE &&
                    area > 0 &&
                    (child.width >= minWidth || child.height >= minHeight) &&
                    child.hasPanel()
                ) {
                    if (matches == null) matches = ArrayList(group.childCount)
                    matches.add(child)
                    areaSum += area
                }
            }
            if (matches != null && matches.size >= 2 && areaSum >= hostArea * LARGE_BACKGROUND_RATIO) {
                return matches
            }
            for (i in 0 until group.childCount) {
                (group.getChildAt(i) as? ViewGroup)?.let { child ->
                    visit(child)?.let { return it }
                }
            }
            return null
        }

        return visit(hostView).orEmpty()
    }

    private fun withoutStacked(sections: List<View>): List<View> {
        if (sections.size < 2) return sections
        val bounds = Array(sections.size) { i -> RectF().also { targetBounds(sections[i], it) } }
        val kept = ArrayList<View>(sections.size)
        for (index in sections.indices) {
            var covered = false
            for (other in bounds.indices) {
                if (other != index &&
                    bounds[other].covers(bounds[index]) &&
                    (other < index || !bounds[index].covers(bounds[other]))
                ) {
                    covered = true
                    break
                }
            }
            if (!covered) kept.add(sections[index])
        }
        return kept
    }

    private fun contentArea(): Int {
        contentRect.setEmpty()
        for (i in 0 until hostView.childCount) {
            val child = hostView.getChildAt(i)
            if (child.visibility != View.VISIBLE || child.width == 0 || child.height == 0) continue
            contentRect.union(
                child.left + child.translationX,
                child.top + child.translationY,
                child.right + child.translationX,
                child.bottom + child.translationY,
            )
        }
        if (!contentRect.intersect(0f, 0f, hostView.width.toFloat(), hostView.height.toFloat())) {
            return hostView.width * hostView.height
        }
        return (contentRect.width() * contentRect.height()).toInt()
    }

    private fun computePanelFrame(targets: List<View>) {
        panelFrame.setEmpty()
        for (i in targets.indices) {
            if (targetBounds(targets[i], frameBounds)) {
                panelFrame.union(frameBounds)
            }
        }
    }

    private fun frameRadii(bounds: RectF, corner: Float): FloatArray? {
        if (panelFrame.isEmpty) return null
        val left = bounds.left - panelFrame.left <= FRAME_EDGE_SLACK
        val top = bounds.top - panelFrame.top <= FRAME_EDGE_SLACK
        val right = panelFrame.right - bounds.right <= FRAME_EDGE_SLACK
        val bottom = panelFrame.bottom - bounds.bottom <= FRAME_EDGE_SLACK
        if (left && top && right && bottom) return null

        panelRadii.fill(if (left && top) corner else 0f, 0, 2)
        panelRadii.fill(if (top && right) corner else 0f, 2, 4)
        panelRadii.fill(if (right && bottom) corner else 0f, 4, 6)
        panelRadii.fill(if (bottom && left) corner else 0f, 6, 8)
        return panelRadii
    }

    private fun View.joinedRadii(corner: Float): FloatArray? {
        val group = parent as? ViewGroup ?: return null
        var joinedLeft = false
        var joinedTop = false
        var joinedRight = false
        var joinedBottom = false
        for (i in 0 until group.childCount) {
            val other = group.getChildAt(i)
            if (other === this || other.visibility != View.VISIBLE || other.width == 0 || other.height == 0) {
                continue
            }
            if (other !is ImageView && !other.hasPanel()) continue
            val rows = other.top < bottom && other.bottom > top
            val columns = other.left < right && other.right > left
            if (rows && abs(other.right - left) <= FRAME_EDGE_SLACK) joinedLeft = true
            if (rows && abs(other.left - right) <= FRAME_EDGE_SLACK) joinedRight = true
            if (columns && abs(other.bottom - top) <= FRAME_EDGE_SLACK) joinedTop = true
            if (columns && abs(other.top - bottom) <= FRAME_EDGE_SLACK) joinedBottom = true
        }
        if (!joinedLeft && !joinedTop && !joinedRight && !joinedBottom) return null

        panelRadii.fill(if (joinedLeft || joinedTop) 0f else corner, 0, 2)
        panelRadii.fill(if (joinedTop || joinedRight) 0f else corner, 2, 4)
        panelRadii.fill(if (joinedRight || joinedBottom) 0f else corner, 4, 6)
        panelRadii.fill(if (joinedBottom || joinedLeft) 0f else corner, 6, 8)
        return panelRadii
    }

    private fun GradientDrawable.perCornerRadii(bounds: RectF): FloatArray? {
        val radii = runCatching { cornerRadii }.getOrNull()?.takeIf { it.size == 8 } ?: return null
        val limit = min(bounds.width(), bounds.height()) / 2f
        for (i in 0 until 8) {
            panelRadii[i] = min(radii[i], limit)
        }
        return panelRadii
    }

    private fun targetBounds(target: View, out: RectF, narrow: Boolean = true): Boolean {
        var left = 0f
        var top = 0f
        var current: View? = target
        while (current != null && current !== hostView) {
            left += current.left + current.translationX
            top += current.top + current.translationY
            current = current.parent as? View
        }
        if (current !== hostView) return false

        out.set(left, top, left + target.width, top + target.height)
        if (narrow) {
            target.narrowToImage(out)
        }
        return !out.isEmpty
    }

    private fun View.narrowToImage(out: RectF) {
        val imageView = this as? ImageView ?: return
        val image = imageView.drawable ?: return
        if (image.intrinsicWidth <= 0 || image.intrinsicHeight <= 0) return

        imageRect.set(image.bounds)
        imageView.imageMatrix.mapRect(imageRect)
        imageRect.offset(out.left + paddingLeft, out.top + paddingTop)
        if (!imageRect.isEmpty) {
            out.intersect(imageRect)
        }
    }

    private fun View.hasNonRectangularShape(): Boolean {
        if (this is AnalogClock) return true
        if (isShapeImage()) return true
        val bg = background
        if (bg != null && bg.isVectorDrawable()) return true
        if (bg != null && bg.isPlainShape() && !bg.isRoundedRectOrOval()) return true
        if (this is ImageView) {
            val d = drawable
            if (d != null && d.isPlainShape() && !d.isRoundedRectOrOval()) return true
        }
        return false
    }

    private fun View.hasPanel(): Boolean {
        if (widgetBlurEnabled && hasNonRectangularShape()) return false
        if (getTag(R.id.widget_bg_cleared) == true) return true
        if (isShapeImage()) return true
        if (background?.isFilled() == true) return true
        return this is ImageView &&
            imageAlpha != 0 &&
            drawable?.let { it.isPlainShape() && it.isFilled() && !it.isLevelBased() } == true
    }

    private fun View.isShapeImage(): Boolean {
        if (this !is ImageView) return false
        val group = parent as? ViewGroup ?: return false
        if (group.childCount < 2 || group.getChildAt(0) !== this) return false
        if (drawable?.isLevelBased() == true) return false
        return drawable?.isVectorDrawable() == true
    }

    private fun View.panelShape(): GradientDrawable? =
        (this as? ImageView)?.drawable?.gradientShape() ?: background?.gradientShape()

    private fun View.isInside(ancestor: View): Boolean {
        var current = parent
        while (current is View) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    private fun View.area(): Int = width * height

    private fun RectF.covers(other: RectF): Boolean {
        return left - other.left <= FRAME_EDGE_SLACK &&
            top - other.top <= FRAME_EDGE_SLACK &&
            other.right - right <= FRAME_EDGE_SLACK &&
            other.bottom - bottom <= FRAME_EDGE_SLACK
    }

    private fun Int.matchesColor(other: Int): Boolean {
        return abs(Color.red(this) - Color.red(other)) <= COLOR_TOLERANCE &&
            abs(Color.green(this) - Color.green(other)) <= COLOR_TOLERANCE &&
            abs(Color.blue(this) - Color.blue(other)) <= COLOR_TOLERANCE
    }

    private fun Drawable.gradientShape(): GradientDrawable? = when (this) {
        is GradientDrawable -> this
        is DrawableWrapper -> drawable?.gradientShape()
        is DrawableContainer -> current?.gradientShape()
        is LayerDrawable -> {
            var found: GradientDrawable? = null
            for (i in 0 until numberOfLayers) {
                found = layerOrNull(i)?.gradientShape()
                if (found != null) break
            }
            found
        }
        else -> null
    }

    private fun Drawable.fillColor(): Int? = when (this) {
        is ColorDrawable -> color
        is GradientDrawable -> color?.defaultColor ?: colors?.firstOrNull()
        is ShapeDrawable -> paint.color
        is DrawableWrapper -> drawable?.fillColor()
        is DrawableContainer -> current?.fillColor()
        is LayerDrawable -> {
            var found: Int? = null
            for (i in numberOfLayers - 1 downTo 0) {
                found = layerOrNull(i)?.fillColor()
                if (found != null) break
            }
            found
        }
        else -> null
    }

    private fun Drawable.isFilled(): Boolean {
        if (alpha == 0) return false
        return when (this) {
            is ColorDrawable -> Color.alpha(color) != 0
            is GradientDrawable -> colors?.any { Color.alpha(it) != 0 }
                ?: color?.let { Color.alpha(it.defaultColor) != 0 || it.isStateful }
                ?: false
            is ShapeDrawable -> Color.alpha(paint.color) != 0 || paint.shader != null
            is DrawableWrapper -> drawable?.isFilled() == true
            is DrawableContainer -> current?.isFilled() == true
            is LayerDrawable -> {
                for (i in 0 until numberOfLayers) {
                    if (layerOrNull(i)?.isFilled() == true) return true
                }
                false
            }
            else -> true
        }
    }

    private fun Drawable.isPlainShape(): Boolean {
        return when (this) {
            is ColorDrawable, is GradientDrawable, is ShapeDrawable -> true
            is DrawableWrapper -> drawable?.isPlainShape() != false
            is DrawableContainer -> current?.isPlainShape() != false
            is LayerDrawable -> {
                for (i in 0 until numberOfLayers) {
                    if (layerOrNull(i)?.isPlainShape() == false) return false
                }
                true
            }
            else -> false
        }
    }

    private fun Drawable.isRoundedRectOrOval(): Boolean {
        return when (this) {
            is ColorDrawable -> true
            is GradientDrawable -> shape == GradientDrawable.RECTANGLE || shape == GradientDrawable.OVAL
            is DrawableWrapper -> drawable?.isRoundedRectOrOval() != false
            is DrawableContainer -> current?.isRoundedRectOrOval() != false
            is LayerDrawable -> {
                for (i in 0 until numberOfLayers) {
                    if (layerOrNull(i)?.isRoundedRectOrOval() == false) return false
                }
                true
            }
            else -> false
        }
    }

    private fun Drawable.isVectorDrawable(): Boolean = when (this) {
        is VectorDrawable -> true
        is DrawableWrapper -> drawable?.isVectorDrawable() == true
        is DrawableContainer -> current?.isVectorDrawable() == true
        else -> false
    }

    private fun Drawable.isLevelBased(): Boolean {
        return when (this) {
            is ClipDrawable, is ScaleDrawable -> true
            is DrawableWrapper -> drawable?.isLevelBased() == true
            is DrawableContainer -> current?.isLevelBased() == true
            is LayerDrawable -> {
                for (i in 0 until numberOfLayers) {
                    if (getDrawable(i)?.isLevelBased() == true) return true
                }
                false
            }
            else -> false
        }
    }

    private fun LayerDrawable.layerOrNull(index: Int): Drawable? =
        if (getId(index) == android.R.id.mask) null else getDrawable(index)

    companion object {
        private const val DEFAULT_OPACITY = 40
        private const val DEFAULT_WIDGET_CORNER_DP = 24f
        private const val LARGE_BACKGROUND_RATIO = 0.5f
        private const val SECTION_SPAN = 0.9f
        private const val FRAME_EDGE_SLACK = 1f
        private const val COLOR_TOLERANCE = 6
    }
}
