/*
 * Copyright (C) 2025-2026 AxionOS Project
 * Copyright (C) 2026 Lunaris AOSP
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
package com.android.launcher3.widgets.cards

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.appwidget.AppWidgetHostView
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.ViewFlipper
import com.android.launcher3.R
import com.android.launcher3.anim.AnimatorListeners.forEndCallback
import com.android.launcher3.widgets.WidgetShapes
import kotlin.random.Random

object CardWidgetAnimator {

    private const val SPIN_DURATION_MS = 3_000L
    private const val MIN_SPIN_DEGREES = 1_080f
    private const val EXTRA_SPIN_DEGREES = 1_080f
    private const val RESULT_POP_SCALE = 0.75f
    private const val RESULT_POP_DURATION_MS = 280L
    private const val RINGER_SLIDE_DURATION_MS = 300L
    private val ringerInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    @JvmStatic
    fun onClick(host: AppWidgetHostView, view: View): Boolean {
        val provider = host.appWidgetInfo?.provider ?: return false
        if (provider.packageName != host.context.packageName) return false
        return when (provider.className) {
            BottleWidgetProvider::class.java.name -> spinBottle(host)
            RpsWidgetProvider::class.java.name -> playRps(host)
            RingerWidgetProvider::class.java.name -> {
                slideRinger(host, view.id)
                false
            }
            else -> false
        }
    }

    private fun startExclusive(view: View, animator: Animator, onFinished: () -> Unit) {
        (view.getTag(view.id) as? Animator)?.cancel()
        view.setTag(view.id, animator)
        val detachListener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) = animator.cancel()
            }
        view.addOnAttachStateChangeListener(detachListener)
        animator.addListener(
            forEndCallback { success: Boolean ->
                view.removeOnAttachStateChangeListener(detachListener)
                view.setTag(view.id, null)
                if (success) onFinished()
            }
        )
        animator.start()
    }

    private fun spinBottle(host: AppWidgetHostView): Boolean {
        val bottle = host.findViewById<View>(R.id.bottle_image) ?: return false
        val appWidgetId = host.appWidgetId
        val end =
            bottle.rotation + MIN_SPIN_DEGREES + Random.nextFloat() * EXTRA_SPIN_DEGREES
        val animator =
            ObjectAnimator.ofFloat(bottle, View.ROTATION, bottle.rotation, end).apply {
                duration = SPIN_DURATION_MS
                interpolator = DecelerateInterpolator(2f)
            }
        startExclusive(bottle, animator) {
            val angle = end % 360f
            bottle.rotation = angle
            BottleWidgetProvider.saveAngle(host.context, appWidgetId, angle)
        }
        return true
    }

    private fun playRps(host: AppWidgetHostView): Boolean {
        val flipper = host.findViewById<ViewFlipper>(R.id.rps_flipper) ?: return false
        val appWidgetId = host.appWidgetId
        flipper.animate().cancel()
        flipper.scaleX = 1f
        flipper.scaleY = 1f
        var frame = -1
        val animator =
            ValueAnimator.ofInt(0, RpsWidgetProvider.SHUFFLE_FRAMES).apply {
                duration = RpsWidgetProvider.SHUFFLE_FRAMES * RpsWidgetProvider.FRAME_MS
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val next = it.animatedValue as Int
                    if (next != frame) {
                        frame = next
                        flipper.displayedChild =
                            RpsWidgetProvider.nextChoice(flipper.displayedChild)
                    }
                }
            }
        startExclusive(flipper, animator) {
            flipper.scaleX = RESULT_POP_SCALE
            flipper.scaleY = RESULT_POP_SCALE
            flipper
                .animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(RESULT_POP_DURATION_MS)
                .setInterpolator(OvershootInterpolator())
                .start()
            RpsWidgetProvider.saveChoice(host.context, appWidgetId, flipper.displayedChild)
        }
        return true
    }

    private fun slideRinger(host: AppWidgetHostView, segmentId: Int) {
        val segments = RingerWidgetProvider.SEGMENTS
        val target = segments.firstOrNull { it.root == segmentId } ?: return
        val targetRoot = host.findViewById<View>(target.root) ?: return
        val targetThumb = host.findViewById<View>(target.thumb) ?: return
        val current =
            segments.firstOrNull {
                host.findViewById<View>(it.thumb)?.visibility == View.VISIBLE
            } ?: return
        if (current == target) return
        val currentRoot = host.findViewById<View>(current.root) ?: return
        val currentThumb = host.findViewById<View>(current.thumb) ?: return

        val start = currentRoot.left + currentThumb.translationX - targetRoot.left
        currentThumb.animate().cancel()
        currentThumb.translationX = 0f
        currentThumb.visibility = View.INVISIBLE
        targetThumb.visibility = View.VISIBLE
        targetThumb.translationX = start
        targetThumb
            .animate()
            .translationX(0f)
            .setDuration(RINGER_SLIDE_DURATION_MS)
            .setInterpolator(ringerInterpolator)
            .start()
        setSelected(host, current, false)
        setSelected(host, target, true)
    }

    private fun setSelected(
        host: AppWidgetHostView,
        segment: RingerWidgetProvider.Segment,
        selected: Boolean,
    ) {
        val icon = host.findViewById<ImageView>(segment.iconView) ?: return
        icon.imageTintList =
            host.context.getColorStateList(WidgetShapes.getIconColor(host.context, selected))
        icon.imageAlpha = RingerWidgetProvider.getIconAlpha(host.context, selected)
    }
}
