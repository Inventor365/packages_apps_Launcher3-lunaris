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
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
import com.android.launcher3.R
import java.time.LocalDate
import java.time.ZoneId

class ScreenTimeWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_screen_time).apply {
            val screenTime = queryScreenTime(context)
            val showDetails =
                screenTime != null && CardWidgetPrefs.get(context).getBoolean(KEY_DETAILS, false)
            setViewVisibility(
                R.id.screen_time_face,
                if (showDetails) View.GONE else View.VISIBLE,
            )
            setViewVisibility(
                R.id.screen_time_details,
                if (showDetails) View.VISIBLE else View.GONE,
            )

            val minutes = (screenTime ?: 0L) / 60_000
            val hours = minutes / 60
            setImageViewResource(
                R.id.screen_time_face,
                when {
                    hours >= HIGH_HOURS -> R.drawable.card_screen_time_high
                    hours >= MEDIUM_HOURS -> R.drawable.card_screen_time_medium
                    else -> R.drawable.card_screen_time_low
                },
            )
            val text =
                context.getString(
                    R.string.card_screen_time_value,
                    hours.toInt(),
                    (minutes % 60).toInt(),
                )
            setTextViewText(R.id.screen_time_text, text)
            setContentDescription(
                android.R.id.background,
                if (screenTime != null) text
                else context.getString(R.string.card_screen_time_label),
            )
            if (showDetails) {
                setImageViewBitmap(R.id.screen_time_meter, createMeter(minutes / LIMIT_MINUTES))
            }
            setOnClickPendingIntent(
                android.R.id.background,
                if (screenTime != null) {
                    CardActionReceiver.pendingIntent(
                        context,
                        CardActionReceiver.ACTION_SCREEN_TIME,
                    )
                } else {
                    CardActionReceiver.activityIntent(
                        context,
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                    )
                },
            )
        }

    fun queryScreenTime(context: Context): Long? {
        if (!hasUsageAccess(context)) return null
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val start =
            LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val query =
            UsageEventsQuery.Builder(start, now)
                .setEventTypes(
                    UsageEvents.Event.SCREEN_INTERACTIVE,
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.DEVICE_SHUTDOWN,
                    UsageEvents.Event.KEYGUARD_SHOWN,
                    UsageEvents.Event.KEYGUARD_HIDDEN,
                )
                .build()
        val events = manager.queryEvents(query) ?: return null

        var screenOn: Boolean? = null
        var locked: Boolean? = null
        var total = 0L
        var last = start
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            val nextScreenOn: Boolean?
            val nextLocked: Boolean?
            when (event.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    nextScreenOn = true
                    nextLocked = locked
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    if (screenOn == null) screenOn = true
                    nextScreenOn = false
                    nextLocked = locked
                }
                UsageEvents.Event.KEYGUARD_SHOWN -> {
                    nextScreenOn = screenOn
                    nextLocked = true
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    if (locked == null) locked = true
                    nextScreenOn = screenOn
                    nextLocked = false
                }
                else -> continue
            }
            if (screenOn == true && locked != true) total += event.timeStamp - last
            last = event.timeStamp
            screenOn = nextScreenOn
            locked = nextLocked
        }
        val isScreenOn =
            screenOn ?: (context.getSystemService(PowerManager::class.java)?.isInteractive == true)
        if (isScreenOn && locked != true) total += now - last
        return total.coerceAtLeast(0L)
    }

    fun hasUsageAccess(context: Context): Boolean {
        val mode =
            context
                .getSystemService(AppOpsManager::class.java)
                ?.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
        return mode == AppOpsManager.MODE_ALLOWED ||
            mode == AppOpsManager.MODE_DEFAULT &&
                context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                    PackageManager.PERMISSION_GRANTED
    }

    private fun createMeter(progress: Float): Bitmap {
        val bitmap =
            Bitmap.createBitmap(
                METER_COLUMNS * METER_DOT_PX,
                METER_ROWS * METER_DOT_PX,
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val filled = (progress.coerceIn(0f, 1f) * METER_COLUMNS * METER_ROWS).toInt()
        val radius = METER_DOT_PX / 2f
        for (index in 0 until METER_COLUMNS * METER_ROWS) {
            val column = index / METER_ROWS
            val row = METER_ROWS - 1 - index % METER_ROWS
            paint.alpha = if (index < filled) 255 else METER_EMPTY_ALPHA
            canvas.drawCircle(
                column * METER_DOT_PX + radius,
                row * METER_DOT_PX + radius,
                radius * 0.9f,
                paint,
            )
        }
        return bitmap
    }

    companion object {
        private const val KEY_DETAILS = "screen_time_details"
        private const val MEDIUM_HOURS = 2
        private const val HIGH_HOURS = 8
        private const val LIMIT_MINUTES = HIGH_HOURS * 60f
        private const val METER_COLUMNS = 20
        private const val METER_ROWS = 3
        private const val METER_DOT_PX = 24
        private const val METER_EMPTY_ALPHA = 90

        fun toggleDetails(context: Context) {
            val prefs = CardWidgetPrefs.get(context)
            prefs.edit().putBoolean(KEY_DETAILS, !prefs.getBoolean(KEY_DETAILS, false)).apply()
            ScreenTimeWidgetProvider().refresh(context)
        }
    }
}
