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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.RemoteViews
import com.android.launcher3.R
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

class YearProgressWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_year).apply {
            val today = LocalDate.now()
            setImageViewBitmap(R.id.year_progress, createBitmap(context, today))
            setTextViewText(
                R.id.year_label,
                context.getString(
                    R.string.card_year_progress,
                    today.dayOfYear,
                    today.lengthOfYear(),
                ),
            )
        }

    private fun createBitmap(context: Context, today: LocalDate): Bitmap {
        val unit = context.resources.displayMetrics.density * BITMAP_SCALE
        val dot = DOT_DP * unit
        val step = (DOT_DP + GAP_DP) * unit
        val labelWidth = LABEL_DP * unit
        val width = (labelWidth + DAYS * step).toInt()
        val height = (MONTHS * step).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                alpha = LABEL_ALPHA
                textSize = LABEL_SIZE_DP * unit
                typeface = Typeface.create("nothingdot57", Typeface.NORMAL)
            }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val ringPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = dot / 4f
            }
        val locale = Locale.getDefault()

        Month.values().forEachIndexed { row, month ->
            val cy = row * step + step / 2f
            val label = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)
            val measured = textPaint.measureText(label)
            textPaint.textScaleX = minOf(1f, (labelWidth - step / 2f) / measured)
            canvas.drawText(label, 0f, cy + textPaint.textSize / 3f, textPaint)
            textPaint.textScaleX = 1f

            for (day in 1..YearMonth.of(today.year, month).lengthOfMonth()) {
                val cx = labelWidth + (day - 1) * step + step / 2f
                val date = LocalDate.of(today.year, month, day)
                if (date == today) {
                    canvas.drawCircle(cx, cy, dot * 3f / 8f, ringPaint)
                } else {
                    fillPaint.alpha = if (date.isBefore(today)) 255 else FUTURE_ALPHA
                    canvas.drawCircle(cx, cy, dot / 2f, fillPaint)
                }
            }
        }
        return bitmap
    }

    private companion object {
        const val BITMAP_SCALE = 1.5f
        const val DOT_DP = 3.5f
        const val GAP_DP = 3f
        const val LABEL_DP = 22f
        const val LABEL_SIZE_DP = 7f
        const val LABEL_ALPHA = 180
        const val FUTURE_ALPHA = 80
        const val DAYS = 31
        const val MONTHS = 12
    }
}
