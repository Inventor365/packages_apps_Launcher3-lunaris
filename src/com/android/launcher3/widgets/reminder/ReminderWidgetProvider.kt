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
import android.content.res.Configuration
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
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, options))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, newOptions))
    }

    override fun onEnabled(context: Context) {
        ReminderReceiver.ensureNotificationChannel(context)
        ReminderScheduler.rescheduleAll(context)
        updateAllWidgets(context)
    }

    override fun onDisabled(context: Context) {
        ReminderScheduler.scheduleDayChangeRefresh(context, hasReminders = false)
    }

    companion object {
        private const val NARROW_WIDTH_DP = 260
        private const val COMPACT_MAX_HEIGHT_DP = 115
        private const val MEDIUM_MIN_HEIGHT_DP = 155
        private const val LARGE_MIN_HEIGHT_DP = 210
        private const val TALL_MIN_HEIGHT_DP = 265

        private val PRESET_SLOT_IDS = intArrayOf(
            R.id.preset_slot_0,
            R.id.preset_slot_1,
            R.id.preset_slot_2,
            R.id.preset_slot_3,
            R.id.preset_slot_4,
        )

        private val ROW_CONTAINER_IDS = intArrayOf(
            R.id.reminder_row_0,
            R.id.reminder_row_1,
            R.id.reminder_row_2,
            R.id.reminder_row_3,
            R.id.reminder_row_4,
        )
        private val ROW_TIME_IDS = intArrayOf(
            R.id.reminder_row_0_time,
            R.id.reminder_row_1_time,
            R.id.reminder_row_2_time,
            R.id.reminder_row_3_time,
            R.id.reminder_row_4_time,
        )
        private val ROW_LABEL_IDS = intArrayOf(
            R.id.reminder_row_0_label,
            R.id.reminder_row_1_label,
            R.id.reminder_row_2_label,
            R.id.reminder_row_3_label,
            R.id.reminder_row_4_label,
        )
        private val ROW_CANCEL_IDS = intArrayOf(
            R.id.reminder_row_0_cancel,
            R.id.reminder_row_1_cancel,
            R.id.reminder_row_2_cancel,
            R.id.reminder_row_3_cancel,
            R.id.reminder_row_4_cancel,
        )

        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val componentName = ComponentName(context, ReminderWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            ReminderScheduler.scheduleDayChangeRefresh(
                context,
                appWidgetIds.isNotEmpty() && ReminderStore.getAll(context).isNotEmpty(),
            )
            if (appWidgetIds.isEmpty()) return
            for (appWidgetId in appWidgetIds) {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, options))
            }
        }

        private fun buildRemoteViews(context: Context, options: Bundle?): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_reminder)

            val isLandscape =
                context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val minWidthDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val maxWidthDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
            val minHeightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val maxHeightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0

            val currentWidthDp = if (isLandscape) {
                if (maxWidthDp > 0) maxWidthDp else minWidthDp
            } else {
                if (minWidthDp > 0) minWidthDp else maxWidthDp
            }
            val currentHeightDp = if (isLandscape) {
                if (minHeightDp > 0) minHeightDp else maxHeightDp
            } else {
                if (maxHeightDp > 0) maxHeightDp else minHeightDp
            }

            val presets = ReminderStore.getPresets(context)
            val isNarrow = currentWidthDp in 1 until NARROW_WIDTH_DP
            val isCompact = currentHeightDp in 1 until COMPACT_MAX_HEIGHT_DP
            val baseMaxRows = when {
                isCompact -> 0
                currentHeightDp >= TALL_MIN_HEIGHT_DP -> 5
                currentHeightDp >= LARGE_MIN_HEIGHT_DP -> 4
                currentHeightDp >= MEDIUM_MIN_HEIGHT_DP -> 3
                else -> 2
            }
            val maxVisibleRows = when {
                isCompact -> 0
                presets.isEmpty() -> (baseMaxRows + 1).coerceAtMost(ROW_CONTAINER_IDS.size)
                else -> baseMaxRows
            }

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
            rv.setOnClickPendingIntent(R.id.reminder_compact_next, openInputIntent)

            if (presets.isEmpty()) {
                rv.setViewVisibility(R.id.reminder_preset_row, View.GONE)
            } else {
                rv.setViewVisibility(R.id.reminder_preset_row, View.VISIBLE)
                for (i in PRESET_SLOT_IDS.indices) {
                    if (i < presets.size) {
                        val preset = presets[i]
                        rv.setViewVisibility(PRESET_SLOT_IDS[i], View.VISIBLE)
                        val label = if (isNarrow && presets.size >= 4) {
                            preset.shortChipLabel()
                        } else {
                            preset.chipLabel
                        }
                        rv.setTextViewText(PRESET_SLOT_IDS[i], label)
                        bindPresetChip(
                            context = context,
                            rv = rv,
                            viewId = PRESET_SLOT_IDS[i],
                            requestCode = 101 + i,
                            slotIndex = i,
                            durationMs = preset.durationMs,
                            label = preset.alarmLabel,
                        )
                    } else {
                        rv.setViewVisibility(PRESET_SLOT_IDS[i], View.GONE)
                    }
                }
            }

            val now = System.currentTimeMillis()
            val items = ReminderStore.getAll(context)
            if (items.isEmpty()) {
                rv.setViewVisibility(R.id.reminder_count_badge, View.GONE)
                rv.setViewVisibility(R.id.reminder_compact_next, View.GONE)
                rv.setViewVisibility(R.id.reminder_empty_state, if (isCompact) View.GONE else View.VISIBLE)
                rv.setViewVisibility(R.id.reminder_queue_container, View.GONE)
                rv.setViewVisibility(R.id.reminder_more_count, View.GONE)
            } else {
                rv.setViewVisibility(R.id.reminder_count_badge, View.VISIBLE)
                rv.setTextViewText(R.id.reminder_count_badge, items.size.toString())
                rv.setViewVisibility(R.id.reminder_empty_state, View.GONE)

                if (isCompact) {
                    val next = items.first()
                    rv.setViewVisibility(R.id.reminder_compact_next, View.VISIBLE)
                    rv.setTextViewText(
                        R.id.reminder_compact_next,
                        "${next.formatTriggerTime(context, now)} · ${next.label}",
                    )
                    rv.setViewVisibility(R.id.reminder_queue_container, View.GONE)
                    rv.setViewVisibility(R.id.reminder_more_count, View.GONE)
                } else {
                    rv.setViewVisibility(R.id.reminder_compact_next, View.GONE)
                    rv.setViewVisibility(R.id.reminder_queue_container, View.VISIBLE)

                    for (i in ROW_CONTAINER_IDS.indices) {
                        if (i < maxVisibleRows && i < items.size) {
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

                    val extra = items.size - maxVisibleRows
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
            }

            return rv
        }

        private fun bindPresetChip(
            context: Context,
            rv: RemoteViews,
            viewId: Int,
            requestCode: Int,
            slotIndex: Int,
            durationMs: Long,
            label: String,
        ) {
            val intent = Intent(ReminderReceiver.ACTION_QUICK_PRESET).apply {
                component = ComponentName(context, ReminderReceiver::class.java)
                `package` = context.packageName
                data = Uri.parse("quickalarm://preset/$slotIndex/$durationMs")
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
