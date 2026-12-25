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
import android.content.Intent
import android.icu.text.TimeZoneNames
import android.provider.AlarmClock
import android.widget.RemoteViews
import com.android.launcher3.R
import java.util.Locale
import java.util.TimeZone

private fun RemoteViews.openAlarmsOnClick(context: Context) {
    setOnClickPendingIntent(
        android.R.id.background,
        CardActionReceiver.activityIntent(context, Intent(AlarmClock.ACTION_SHOW_ALARMS)),
    )
}

class AnalogClockWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_analog_clock).apply {
            openAlarmsOnClick(context)
        }
}

class DigitalClockWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_digital_clock).apply {
            openAlarmsOnClick(context)
        }
}

class WorldClockWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_world_clock).apply {
            val zoneId = getZone(context, appWidgetId) ?: TimeZone.getDefault().id
            setTextViewText(R.id.world_clock_city, getCityName(zoneId))
            setString(R.id.world_clock_time, "setTimeZone", zoneId)
            openAlarmsOnClick(context)
        }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context).edit().remove(KEY_ZONE + appWidgetId).apply()
    }

    companion object {
        private const val KEY_ZONE = "world_clock_zone_"

        fun getZone(context: Context, appWidgetId: Int): String? =
            CardWidgetPrefs.get(context).getString(KEY_ZONE + appWidgetId, null)

        fun setZone(context: Context, appWidgetId: Int, zoneId: String) {
            CardWidgetPrefs.get(context).edit().putString(KEY_ZONE + appWidgetId, zoneId).apply()
        }

        fun getCityName(
            zoneId: String,
            names: TimeZoneNames = TimeZoneNames.getInstance(Locale.getDefault()),
        ): String =
            names.getExemplarLocationName(zoneId)
                ?: zoneId.substringAfterLast('/').replace('_', ' ')
    }
}
