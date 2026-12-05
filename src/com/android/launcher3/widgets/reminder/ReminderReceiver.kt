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

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import androidx.core.content.ContextCompat
import com.android.launcher3.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Handles quick-preset clicks, row cancellations, alarm triggers, Snooze 5m, and Dismiss. */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_QUICK_PRESET -> {
                val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L)
                if (durationMs <= 0L) return
                val rawLabel = intent.getStringExtra(EXTRA_REMINDER_LABEL).orEmpty()
                val label = rawLabel.ifBlank { context.getString(R.string.reminder_default_label) }
                val triggerAt = System.currentTimeMillis() + durationMs
                val item = ReminderStore.add(context, triggerAt, label)
                ReminderScheduler.schedule(context, item)
                ReminderWidgetProvider.updateAllWidgets(context)
                if (!canPostNotifications(context)) {
                    context.startActivity(
                        Intent(context, ReminderInputActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                }
            }

            ACTION_CANCEL_REMINDER -> {
                val id = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
                if (id <= 0) return
                ReminderScheduler.cancel(context, id)
                ReminderStore.remove(context, id)
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(NOTIFICATION_TAG, id)
                ReminderWidgetProvider.updateAllWidgets(context)
            }

            ACTION_TRIGGER_REMINDER -> {
                val id = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
                val stored = if (id > 0) ReminderStore.remove(context, id) else null
                val label = stored?.label
                    ?: intent.getStringExtra(EXTRA_REMINDER_LABEL)
                    ?: context.getString(R.string.reminder_default_label)
                val triggerAt = stored?.triggerAtMillis
                    ?: intent.getLongExtra(EXTRA_TRIGGER_AT, System.currentTimeMillis())
                val notifId = if (id > 0) id else (System.currentTimeMillis() and 0x7FFFFF).toInt()
                fireNotification(context, notifId, label, triggerAt)
                ReminderWidgetProvider.updateAllWidgets(context)
            }

            ACTION_SNOOZE_REMINDER -> {
                val id = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
                val label = intent.getStringExtra(EXTRA_REMINDER_LABEL)
                    ?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.reminder_default_label)
                val nm = context.getSystemService(NotificationManager::class.java)
                if (id > 0) {
                    nm?.cancel(NOTIFICATION_TAG, id)
                }
                val item = ReminderStore.add(
                    context,
                    System.currentTimeMillis() + SNOOZE_DURATION_MS,
                    label,
                )
                ReminderScheduler.schedule(context, item)
                ReminderWidgetProvider.updateAllWidgets(context)
            }

            ACTION_REFRESH_WIDGETS -> ReminderWidgetProvider.updateAllWidgets(context)

            ACTION_DISMISS_REMINDER -> {
                val id = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
                if (id > 0) {
                    context.getSystemService(NotificationManager::class.java)
                        ?.cancel(NOTIFICATION_TAG, id)
                }
            }
        }
    }

    companion object {
        const val ACTION_QUICK_PRESET = "com.android.launcher3.widgets.reminder.ACTION_QUICK_PRESET"
        const val ACTION_CANCEL_REMINDER =
            "com.android.launcher3.widgets.reminder.ACTION_CANCEL_REMINDER"
        const val ACTION_TRIGGER_REMINDER =
            "com.android.launcher3.widgets.reminder.ACTION_TRIGGER_REMINDER"
        const val ACTION_SNOOZE_REMINDER =
            "com.android.launcher3.widgets.reminder.ACTION_SNOOZE_REMINDER"
        const val ACTION_DISMISS_REMINDER =
            "com.android.launcher3.widgets.reminder.ACTION_DISMISS_REMINDER"
        const val ACTION_REFRESH_WIDGETS =
            "com.android.launcher3.widgets.reminder.ACTION_REFRESH_WIDGETS"

        const val EXTRA_DURATION_MS = "extra_duration_ms"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_REMINDER_LABEL = "extra_reminder_label"
        const val EXTRA_TRIGGER_AT = "extra_trigger_at"

        private const val TAG = "ReminderReceiver"
        private const val CHANNEL_ID = "quick_alarm_alerts"
        private const val NOTIFICATION_TAG = "quick_alarm_notification"
        private const val SNOOZE_DURATION_MS = 5 * 60_000L

        fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.reminder_widget_description)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 500L, 300L, 500L, 300L, 500L)
                setSound(alarmUri, audioAttrs)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }

        fun hasNotificationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

        fun canPostNotifications(context: Context): Boolean {
            if (!hasNotificationPermission(context)) return false
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            if (!nm.areNotificationsEnabled()) return false
            val channel = nm.getNotificationChannel(CHANNEL_ID) ?: return true
            return channel.importance != NotificationManager.IMPORTANCE_NONE
        }

        fun fireNotification(context: Context, id: Int, label: String, triggerAtMillis: Long) {
            if (!hasNotificationPermission(context)) {
                Log.w(TAG, "Quick Alarm $id not shown: notification permission not granted")
                return
            }

            ensureNotificationChannel(context)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return

            val contentIntent = PendingIntent.getActivity(
                context,
                id,
                Intent(context, ReminderInputActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val snoozeIntent = PendingIntent.getBroadcast(
                context,
                10_000 + id,
                Intent(ACTION_SNOOZE_REMINDER).apply {
                    component = ComponentName(context, ReminderReceiver::class.java)
                    `package` = context.packageName
                    data = Uri.parse("quickalarm://snooze/$id")
                    putExtra(EXTRA_REMINDER_ID, id)
                    putExtra(EXTRA_REMINDER_LABEL, label)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val dismissIntent = PendingIntent.getBroadcast(
                context,
                20_000 + id,
                Intent(ACTION_DISMISS_REMINDER).apply {
                    component = ComponentName(context, ReminderReceiver::class.java)
                    `package` = context.packageName
                    data = Uri.parse("quickalarm://dismiss/$id")
                    putExtra(EXTRA_REMINDER_ID, id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val timePattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
            val formattedTime =
                SimpleDateFormat(timePattern, Locale.getDefault()).format(Date(triggerAtMillis))

            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_reminder_bell)
                .setContentTitle(label)
                .setContentText(context.getString(R.string.reminder_ringing_text, formattedTime))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setContentIntent(contentIntent)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        context.getString(R.string.reminder_snooze_5m),
                        snoozeIntent,
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        null,
                        context.getString(R.string.reminder_dismiss),
                        dismissIntent,
                    ).build()
                )
                .build()
            notification.flags = notification.flags or Notification.FLAG_INSISTENT

            try {
                nm.notify(NOTIFICATION_TAG, id, notification)
            } catch (_: SecurityException) {
                // Permission revoked dynamically.
            }
        }
    }
}
