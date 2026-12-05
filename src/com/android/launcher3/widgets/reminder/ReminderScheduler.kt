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

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import java.util.Calendar

/** Schedules, cancels, and restores exact alarms for queued Quick Alarms. */
object ReminderScheduler {

    private const val REFRESH_REQUEST_CODE = 1

    fun schedule(context: Context, item: ReminderItem) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerIntent = createTriggerPendingIntent(context, item)
        val showIntent = PendingIntent.getActivity(
            context,
            item.id,
            Intent(context, ReminderInputActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        if (alarmManager.canScheduleExactAlarms()) {
            try {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(item.triggerAtMillis, showIntent),
                    triggerIntent,
                )
                return
            } catch (_: SecurityException) {
                // Fall through to inexact allow-while-idle fallback below.
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            item.triggerAtMillis,
            triggerIntent,
        )
    }

    fun cancel(context: Context, id: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = createBaseTriggerIntent(context, id)
        val existing = PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    fun rescheduleAll(context: Context) {
        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager != null && !userManager.isUserUnlocked) {
            return
        }
        val now = System.currentTimeMillis()
        val items = ReminderStore.getAllIncludingExpired(context)
        for (item in items) {
            if (item.triggerAtMillis > now) {
                schedule(context, item)
            } else if (now - item.triggerAtMillis <= ReminderStore.MISSED_WINDOW_MS) {
                ReminderReceiver.fireNotification(context, item.id, item.label, item.triggerAtMillis)
                ReminderStore.remove(context, item.id)
            } else {
                ReminderStore.remove(context, item.id)
            }
        }
    }

    fun scheduleDayChangeRefresh(context: Context, hasReminders: Boolean) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(ReminderReceiver.ACTION_REFRESH_WIDGETS).apply {
            component = ComponentName(context, ReminderReceiver::class.java)
            `package` = context.packageName
        }
        if (!hasReminders) {
            PendingIntent.getBroadcast(
                context,
                REFRESH_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let {
                alarmManager.cancel(it)
                it.cancel()
            }
            return
        }
        val nextMidnight = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 1)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        alarmManager.set(
            AlarmManager.RTC,
            nextMidnight,
            PendingIntent.getBroadcast(
                context,
                REFRESH_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun createTriggerPendingIntent(context: Context, item: ReminderItem): PendingIntent {
        val intent = createBaseTriggerIntent(context, item.id).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_LABEL, item.label)
            putExtra(ReminderReceiver.EXTRA_TRIGGER_AT, item.triggerAtMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            item.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createBaseTriggerIntent(context: Context, id: Int): Intent =
        Intent(ReminderReceiver.ACTION_TRIGGER_REMINDER).apply {
            component = ComponentName(context, ReminderReceiver::class.java)
            `package` = context.packageName
            data = Uri.parse("quickalarm://reminder/$id")
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, id)
        }
}
