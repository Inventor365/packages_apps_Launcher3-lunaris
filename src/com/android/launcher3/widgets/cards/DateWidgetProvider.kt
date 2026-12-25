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
import android.content.Intent
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.android.launcher3.R
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

class DateWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_date).apply {
            val today = LocalDate.now()
            val locale = Locale.getDefault()
            setTextViewText(
                R.id.date_day,
                NumberFormat.getIntegerInstance().format(today.dayOfMonth),
            )
            setTextViewText(
                R.id.date_weekday,
                today.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale),
            )
            setTextViewText(
                R.id.date_month,
                today.format(
                    DateTimeFormatter.ofPattern(
                        DateFormat.getBestDateTimePattern(locale, "MMMy"),
                        locale,
                    )
                ),
            )

            val openCalendar =
                CardActionReceiver.activityIntent(
                    context,
                    Intent(
                        Intent.ACTION_VIEW,
                        CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build(),
                    ),
                )
            setOnClickPendingIntent(android.R.id.background, openCalendar)

            if (!CalendarEvents.hasPermission(context)) {
                setTextViewText(
                    R.id.date_event_title,
                    context.getString(R.string.card_date_allow_calendar),
                )
                setTextViewText(R.id.date_event_time, null)
                setOnClickPendingIntent(
                    R.id.date_event,
                    CardPermissionActivity.pendingIntent(
                        context,
                        Manifest.permission.READ_CALENDAR,
                    ),
                )
                return@apply
            }

            setOnClickPendingIntent(R.id.date_event, openCalendar)
            val event = CalendarEvents.queryNext(context)
            setTextViewText(
                R.id.date_event_title,
                when {
                    event == null -> context.getString(R.string.card_date_no_events)
                    event.title.isBlank() -> context.getString(R.string.card_date_untitled_event)
                    else -> event.title
                },
            )
            setTextViewText(
                R.id.date_event_time,
                when {
                    event == null -> null
                    event.allDay -> context.getString(R.string.card_date_all_day)
                    else -> DateFormat.getTimeFormat(context).format(Date(event.begin))
                },
            )
        }
}
