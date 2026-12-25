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

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews
import com.android.launcher3.R
import java.text.NumberFormat

class PedometerWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_pedometer).apply {
            val steps = StepTracker.getSteps(context)
            val goal = getGoal(context, appWidgetId)
            val format = NumberFormat.getIntegerInstance()
            val density = context.resources.displayMetrics.density
            setImageViewBitmap(
                R.id.pedometer_ring,
                createRing((RING_DP * density).toInt(), steps.toFloat() / goal),
            )
            val figureSize = (FIGURE_DP * density).toInt()
            val figure = Bitmap.createBitmap(figureSize, figureSize, Bitmap.Config.ARGB_8888)
            drawFigure(Canvas(figure), figureSize, steps / 4 % 4)
            setImageViewBitmap(R.id.pedometer_figure, figure)
            setTextViewText(R.id.pedometer_steps, format.format(steps))

            val needsPermission =
                StepTracker.hasSensor(context) && !StepTracker.hasPermission(context)
            setTextViewText(
                R.id.pedometer_goal,
                when {
                    needsPermission -> context.getString(R.string.card_pedometer_allow)
                    !StepTracker.hasSensor(context) ->
                        context.getString(R.string.card_pedometer_no_sensor)
                    else -> context.getString(R.string.card_pedometer_goal, format.format(goal))
                },
            )
            if (needsPermission) {
                setOnClickPendingIntent(
                    android.R.id.background,
                    CardPermissionActivity.pendingIntent(
                        context,
                        Manifest.permission.ACTIVITY_RECOGNITION,
                    ),
                )
            }
        }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context).edit().remove(KEY_GOAL + appWidgetId).apply()
    }

    private fun createRing(size: Int, progress: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = size * 0.06f
        val inset = stroke / 2f + size * 0.02f
        val bounds = RectF(inset, inset, size - inset, size - inset)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                color = Color.WHITE
                alpha = TRACK_ALPHA
            }
        canvas.drawOval(bounds, paint)
        if (progress > 0f) {
            paint.alpha = 255
            canvas.drawArc(bounds, -90f, progress.coerceAtMost(1f) * 360f, false, paint)
        }
        return bitmap
    }

    private fun drawFigure(canvas: Canvas, size: Int, frame: Int) {
        val dotR = size * 0.045f
        val cx = size / 2f
        val unit = size * 0.07f

        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }

        canvas.drawCircle(cx, unit * 1.8f, dotR * 1.8f, paint)

        canvas.drawCircle(cx, unit * 3.5f, dotR, paint)
        canvas.drawCircle(cx, unit * 5f, dotR, paint)
        canvas.drawCircle(cx, unit * 6.5f, dotR, paint)

        when (frame) {
            0 -> {
                canvas.drawCircle(cx - unit * 1.5f, unit * 4f, dotR, paint)
                canvas.drawCircle(cx - unit * 2.5f, unit * 3f, dotR, paint)

                canvas.drawCircle(cx + unit * 1.5f, unit * 5f, dotR, paint)
                canvas.drawCircle(cx + unit * 2.5f, unit * 5.5f, dotR, paint)

                canvas.drawCircle(cx - unit * 1f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx - unit * 2f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 2.5f, unit * 11f, dotR, paint)

                canvas.drawCircle(cx + unit * 1f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx + unit * 1.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 2f, unit * 11f, dotR, paint)
            }
            1 -> {
                canvas.drawCircle(cx - unit * 1.5f, unit * 4.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 2f, unit * 3.5f, dotR, paint)

                canvas.drawCircle(cx + unit * 1.5f, unit * 4.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 2f, unit * 5.5f, dotR, paint)

                canvas.drawCircle(cx - unit * 0.3f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx - unit * 0.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 0.5f, unit * 11f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.3f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.5f, unit * 11f, dotR, paint)
            }
            2 -> {
                canvas.drawCircle(cx - unit * 1.5f, unit * 5f, dotR, paint)
                canvas.drawCircle(cx - unit * 2.5f, unit * 5.5f, dotR, paint)

                canvas.drawCircle(cx + unit * 1.5f, unit * 4f, dotR, paint)
                canvas.drawCircle(cx + unit * 2.5f, unit * 3f, dotR, paint)

                canvas.drawCircle(cx - unit * 1f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx - unit * 1.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 2f, unit * 11f, dotR, paint)

                canvas.drawCircle(cx + unit * 1f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx + unit * 2f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 2.5f, unit * 11f, dotR, paint)
            }
            3 -> {
                canvas.drawCircle(cx - unit * 1.5f, unit * 4.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 2f, unit * 5.5f, dotR, paint)

                canvas.drawCircle(cx + unit * 1.5f, unit * 4.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 2f, unit * 3.5f, dotR, paint)

                canvas.drawCircle(cx - unit * 0.3f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx - unit * 0.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx - unit * 0.5f, unit * 11f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.3f, unit * 8f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.5f, unit * 9.5f, dotR, paint)
                canvas.drawCircle(cx + unit * 0.5f, unit * 11f, dotR, paint)
            }
        }
    }

    companion object {
        const val DEFAULT_GOAL = 10_000
        private const val KEY_GOAL = "pedometer_goal_"
        private const val RING_DP = 160
        private const val FIGURE_DP = 36
        private const val TRACK_ALPHA = 40

        fun getGoal(context: Context, appWidgetId: Int): Int =
            CardWidgetPrefs.get(context).getInt(KEY_GOAL + appWidgetId, DEFAULT_GOAL)

        fun setGoal(context: Context, appWidgetId: Int, goal: Int) {
            CardWidgetPrefs.get(context).edit().putInt(KEY_GOAL + appWidgetId, goal).apply()
        }
    }
}
