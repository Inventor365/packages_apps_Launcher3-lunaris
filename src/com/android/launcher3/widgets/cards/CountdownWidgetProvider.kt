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
import android.widget.RemoteViews
import com.android.launcher3.R
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

class CountdownWidgetProvider : CardWidgetProvider() {

    data class Config(val name: String, val date: LocalDate)

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_countdown).apply {
            val config = getConfig(context, appWidgetId)
            val days =
                config
                    ?.let { ChronoUnit.DAYS.between(LocalDate.now(), it.date).coerceAtLeast(0) }
                    ?.toInt() ?: 0
            setTextViewText(R.id.countdown_days, NumberFormat.getIntegerInstance().format(days))
            setTextViewText(
                R.id.countdown_unit,
                context.resources.getQuantityText(R.plurals.card_countdown_unit, days),
            )
            setTextViewText(
                R.id.countdown_name,
                config?.name?.ifEmpty { null } ?: context.getString(R.string.card_countdown_label),
            )
            setTextViewText(R.id.countdown_date, config?.let { formatDate(it.date) })
        }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context)
            .edit()
            .remove(KEY_NAME + appWidgetId)
            .remove(KEY_DATE + appWidgetId)
            .apply()
    }

    companion object {
        private const val KEY_NAME = "countdown_name_"
        private const val KEY_DATE = "countdown_date_"

        fun getConfig(context: Context, appWidgetId: Int): Config? {
            val prefs = CardWidgetPrefs.get(context)
            if (!prefs.contains(KEY_DATE + appWidgetId)) return null
            return Config(
                prefs.getString(KEY_NAME + appWidgetId, null).orEmpty(),
                LocalDate.ofEpochDay(prefs.getLong(KEY_DATE + appWidgetId, 0)),
            )
        }

        fun setConfig(context: Context, appWidgetId: Int, config: Config) {
            CardWidgetPrefs.get(context)
                .edit()
                .putString(KEY_NAME + appWidgetId, config.name)
                .putLong(KEY_DATE + appWidgetId, config.date.toEpochDay())
                .apply()
        }

        fun formatDate(date: LocalDate): String =
            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}
