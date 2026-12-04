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
        val formattedTime = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(triggerAtMillis))

        val today = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val isTomorrow = cal.get(Calendar.YEAR) > today.get(Calendar.YEAR) ||
            (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) > today.get(Calendar.DAY_OF_YEAR))
        return if (isTomorrow) {
            context.getString(R.string.reminder_time_tomorrow, formattedTime)
        } else {
            formattedTime
        }
    }

    fun formatCountdown(nowMillis: Long = System.currentTimeMillis()): String {
        val diffSec = ((triggerAtMillis - nowMillis) + 999L) / 1000L
        if (diffSec <= 0L) return "now"
        val hours = diffSec / 3600L
        val minutes = (diffSec % 3600L) / 60L
        val seconds = diffSec % 60L
        return buildString {
            append("in ")
            when {
                hours > 0L && minutes > 0L -> append("${hours}h ${minutes}m")
                hours > 0L -> append("${hours}h")
                minutes > 0L -> append("${minutes}m")
                else -> append("${seconds}s")
            }
        }
    }
}
