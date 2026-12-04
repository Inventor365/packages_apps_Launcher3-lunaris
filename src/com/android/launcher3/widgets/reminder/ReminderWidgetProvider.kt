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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.android.launcher3.R

/** Home screen Quick Alarm widget provider with 1-tap presets and inline queued alarms. */
class ReminderWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context))
    }

    override fun onEnabled(context: Context) {
        ReminderReceiver.ensureNotificationChannel(context)
        ReminderScheduler.rescheduleAll(context)
        updateAllWidgets(context)
    }

    companion object {
        private const val MAX_VISIBLE_ROWS = 4

        private val ROW_CONTAINER_IDS = intArrayOf(
            R.id.reminder_row_0,
            R.id.reminder_row_1,
            R.id.reminder_row_2,
            R.id.reminder_row_3,
        )
        private val ROW_TIME_IDS = intArrayOf(
            R.id.reminder_row_0_time,
            R.id.reminder_row_1_time,
            R.id.reminder_row_2_time,
            R.id.reminder_row_3_time,
        )
        private val ROW_LABEL_IDS = intArrayOf(
            R.id.reminder_row_0_label,
            R.id.reminder_row_1_label,
            R.id.reminder_row_2_label,
            R.id.reminder_row_3_label,
        )
        private val ROW_CANCEL_IDS = intArrayOf(
            R.id.reminder_row_0_cancel,
            R.id.reminder_row_1_cancel,
            R.id.reminder_row_2_cancel,
            R.id.reminder_row_3_cancel,
        )

        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val componentName = ComponentName(context, ReminderWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isEmpty()) return
            val views = buildRemoteViews(context)
            for (appWidgetId in appWidgetIds) {
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_reminder)

            val openInputIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, ReminderInputActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            rv.setOnClickPendingIntent(R.id.reminder_header, openInputIntent)
            rv.setOnClickPendingIntent(R.id.reminder_input_box, openInputIntent)
            rv.setOnClickPendingIntent(R.id.reminder_add_btn, openInputIntent)
            rv.setOnClickPendingIntent(R.id.reminder_empty_state, openInputIntent)
            rv.setOnClickPendingIntent(R.id.reminder_more_count, openInputIntent)

            bindPresetChip(context, rv, R.id.preset_5m, 101, 5 * 60_000L, "5m Timer")
            bindPresetChip(context, rv, R.id.preset_10m, 102, 10 * 60_000L, "10m Timer")
            bindPresetChip(context, rv, R.id.preset_15m, 103, 15 * 60_000L, "15m Timer")
            bindPresetChip(context, rv, R.id.preset_25m, 104, 25 * 60_000L, "Pomodoro")
            bindPresetChip(context, rv, R.id.preset_1h, 105, 60 * 60_000L, "1h Timer")

            val now = System.currentTimeMillis()
            val items = ReminderStore.getAll(context)
            if (items.isEmpty()) {
                rv.setViewVisibility(R.id.reminder_count_badge, View.GONE)
                rv.setViewVisibility(R.id.reminder_empty_state, View.VISIBLE)
                rv.setViewVisibility(R.id.reminder_queue_container, View.GONE)
                rv.setViewVisibility(R.id.reminder_more_count, View.GONE)
            } else {
                rv.setViewVisibility(R.id.reminder_count_badge, View.VISIBLE)
                rv.setTextViewText(R.id.reminder_count_badge, items.size.toString())
                rv.setViewVisibility(R.id.reminder_empty_state, View.GONE)
                rv.setViewVisibility(R.id.reminder_queue_container, View.VISIBLE)

                for (i in 0 until MAX_VISIBLE_ROWS) {
                    if (i < items.size) {
                        val item = items[i]
                        rv.setViewVisibility(ROW_CONTAINER_IDS[i], View.VISIBLE)
                        rv.setTextViewText(ROW_TIME_IDS[i], item.formatTriggerTime(context, now))
                        rv.setTextViewText(ROW_LABEL_IDS[i], item.label)
                        rv.setOnClickPendingIntent(ROW_CONTAINER_IDS[i], openInputIntent)

                        val cancelIntent = PendingIntent.getBroadcast(
                            context,
                            5000 + item.id,
                            Intent(ReminderReceiver.ACTION_CANCEL_REMINDER).apply {
                                component = ComponentName(context, ReminderReceiver::class.java)
                                `package` = context.packageName
                                data = Uri.parse("quickalarm://cancel/${item.id}")
                                putExtra(ReminderReceiver.EXTRA_REMINDER_ID, item.id)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        rv.setOnClickPendingIntent(ROW_CANCEL_IDS[i], cancelIntent)
                    } else {
                        rv.setViewVisibility(ROW_CONTAINER_IDS[i], View.GONE)
                    }
                }

                val extra = items.size - MAX_VISIBLE_ROWS
                if (extra > 0) {
                    rv.setViewVisibility(R.id.reminder_more_count, View.VISIBLE)
                    rv.setTextViewText(
                        R.id.reminder_more_count,
                        context.getString(R.string.reminder_more_count, extra),
                    )
                } else {
                    rv.setViewVisibility(R.id.reminder_more_count, View.GONE)
                }
            }

            return rv
        }

        private fun bindPresetChip(
            context: Context,
            rv: RemoteViews,
            viewId: Int,
            requestCode: Int,
            durationMs: Long,
            label: String,
        ) {
            val intent = Intent(ReminderReceiver.ACTION_QUICK_PRESET).apply {
                component = ComponentName(context, ReminderReceiver::class.java)
                `package` = context.packageName
                data = Uri.parse("quickalarm://preset/$durationMs")
                putExtra(ReminderReceiver.EXTRA_DURATION_MS, durationMs)
                putExtra(ReminderReceiver.EXTRA_REMINDER_LABEL, label)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            rv.setOnClickPendingIntent(viewId, pendingIntent)
        }
    }
}
