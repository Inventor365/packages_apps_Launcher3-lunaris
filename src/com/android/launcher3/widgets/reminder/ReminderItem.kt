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
package com.android.launcher3.widgets.reminder

import android.content.Context
import android.text.format.DateFormat
import com.android.launcher3.R
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Represents a queued Quick Alarm / Reminder entry persisted by the widget. */
data class ReminderItem(
    val id: Int,
    val triggerAtMillis: Long,
    val label: String,
    val createdAtMillis: Long,
) {
    fun formatTriggerTime(context: Context, nowMillis: Long = System.currentTimeMillis()): String {
        val remainingMs = triggerAtMillis - nowMillis
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAtMillis }
        val hasNonZeroSeconds = cal.get(Calendar.SECOND) != 0 && remainingMs < 5 * 60_000L
        val pattern = if (DateFormat.is24HourFormat(context)) {
            if (hasNonZeroSeconds) "HH:mm:ss" else "HH:mm"
        } else {
            if (hasNonZeroSeconds) "h:mm:ss a" else "h:mm a"
        }
        val locale = Locale.getDefault()
        val triggerDate = Date(triggerAtMillis)
        val formattedTime = SimpleDateFormat(pattern, locale).format(triggerDate)

        val daysAway = daysBetween(nowMillis, triggerAtMillis)
        if (daysAway <= 0L) return formattedTime
        if (daysAway == 1L) return context.getString(R.string.reminder_time_tomorrow, formattedTime)
        val datePattern =
            if (daysAway < 7L) "EEE" else DateFormat.getBestDateTimePattern(locale, "MMMd")
        return "${SimpleDateFormat(datePattern, locale).format(triggerDate)} $formattedTime"
    }

    fun formatCountdown(context: Context, nowMillis: Long = System.currentTimeMillis()): String {
        val diffSec = ((triggerAtMillis - nowMillis) + 999L) / 1000L
        if (diffSec <= 0L) return context.getString(R.string.reminder_countdown_now)
        val hours = diffSec / 3600L
        val minutes = (diffSec % 3600L) / 60L
        val seconds = diffSec % 60L
        val duration = when {
            hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
            hours > 0L -> "${hours}h"
            minutes > 0L -> "${minutes}m"
            else -> "${seconds}s"
        }
        return context.getString(R.string.reminder_countdown_in, duration)
    }

    private fun daysBetween(fromMillis: Long, toMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        return ChronoUnit.DAYS.between(
            Instant.ofEpochMilli(fromMillis).atZone(zone).toLocalDate(),
            Instant.ofEpochMilli(toMillis).atZone(zone).toLocalDate(),
        )
    }
}

/** Represents a user-customizable 1-tap preset timer chip for Quick Alarm. */
data class ReminderPreset(
    val id: String,
    val durationMs: Long,
    val chipLabel: String,
    val alarmLabel: String,
) {
    fun shortChipLabel(): String = "+${formatDurationShort(durationMs)}"

    companion object {
        fun formatDurationShort(durationMs: Long): String {
            val totalSec = (durationMs / 1000L).coerceAtLeast(1L)
            val hours = totalSec / 3600L
            val minutes = (totalSec % 3600L) / 60L
            val seconds = totalSec % 60L
            return buildString {
                if (hours > 0L) append("${hours}h")
                if (minutes > 0L) append("${minutes}m")
                if (seconds > 0L && hours == 0L) append("${seconds}s")
            }.ifEmpty { "1s" }
        }
    }
}
