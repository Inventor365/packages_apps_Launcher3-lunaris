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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.android.launcher3.util.Executors.MAIN_EXECUTOR

object CardWidgetMonitor : BroadcastReceiver() {

    private const val CALENDAR_REFRESH_DELAY_MS = 500L

    private val dateProvider = DateWidgetProvider()
    private val yearProvider = YearProgressWidgetProvider()
    private val countdownProvider = CountdownWidgetProvider()
    private val screenTimeProvider = ScreenTimeWidgetProvider()
    private val mediaProvider = MediaWidgetProvider()
    private val pedometerProvider = PedometerWidgetProvider()
    private val ringerProvider = RingerWidgetProvider()
    private val toggleProvider = ToggleTileWidgetProvider()

    private val providers =
        listOf(
            AnalogClockWidgetProvider(),
            DigitalClockWidgetProvider(),
            WorldClockWidgetProvider(),
            RpsWidgetProvider(),
            BottleWidgetProvider(),
            dateProvider,
            yearProvider,
            countdownProvider,
            screenTimeProvider,
            mediaProvider,
            pedometerProvider,
            ringerProvider,
            toggleProvider,
        )

    private val handler = Handler(Looper.getMainLooper())
    private var registeredActions = emptySet<String>()
    private var calendarContext: Context? = null

    private val calendarRefresh = Runnable { calendarContext?.let(dateProvider::refresh) }

    private val calendarObserver =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(calendarRefresh)
                handler.postDelayed(calendarRefresh, CALENDAR_REFRESH_DELAY_MS)
            }
        }

    fun sync(context: Context, refresh: Boolean = false) {
        val appContext = context.applicationContext
        CARD_EXECUTOR.execute {
            val used = providers.filter { it.getWidgetIds(appContext).isNotEmpty() }.toSet()
            if (refresh) used.forEach { it.updateAll(appContext) }
            MAIN_EXECUTOR.execute { apply(appContext, used) }
        }
    }

    fun refreshTiles(context: Context) {
        ringerProvider.refresh(context)
        toggleProvider.refresh(context)
    }

    private fun apply(context: Context, used: Set<CardWidgetProvider>) {
        val actions = mutableSetOf<String>()
        if (
            dateProvider in used ||
                yearProvider in used ||
                countdownProvider in used ||
                screenTimeProvider in used ||
                pedometerProvider in used
        ) {
            actions += Intent.ACTION_DATE_CHANGED
            actions += Intent.ACTION_TIME_CHANGED
            actions += Intent.ACTION_TIMEZONE_CHANGED
        }
        if (dateProvider in used || screenTimeProvider in used || pedometerProvider in used) {
            actions += Intent.ACTION_SCREEN_ON
        }
        if (ringerProvider in used) {
            actions += AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION
        }
        registerActions(context, actions)
        observeCalendar(context, dateProvider in used)

        if (mediaProvider in used) MediaCardSource.start(context) else MediaCardSource.stop()
        if (pedometerProvider in used) StepTracker.start(context) else StepTracker.stop()
        if (toggleProvider in used) ToggleTileSource.start(context) else ToggleTileSource.stop()
    }

    private fun registerActions(context: Context, actions: Set<String>) {
        if (actions == registeredActions) return
        if (registeredActions.isNotEmpty()) context.unregisterReceiver(this)
        registeredActions = actions
        if (actions.isEmpty()) return
        val filter = IntentFilter()
        actions.forEach(filter::addAction)
        ContextCompat.registerReceiver(
            context,
            this,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun observeCalendar(context: Context, used: Boolean) {
        val observe = used && CalendarEvents.hasPermission(context)
        if (observe == (calendarContext != null)) return
        if (observe) {
            calendarContext = context
            context.contentResolver.registerContentObserver(
                CalendarContract.CONTENT_URI,
                true,
                calendarObserver,
            )
        } else {
            context.contentResolver.unregisterContentObserver(calendarObserver)
            handler.removeCallbacks(calendarRefresh)
            calendarContext = null
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                dateProvider.refresh(context)
                yearProvider.refresh(context)
                countdownProvider.refresh(context)
                screenTimeProvider.refresh(context)
                pedometerProvider.refresh(context)
            }
            Intent.ACTION_SCREEN_ON -> {
                dateProvider.refresh(context)
                screenTimeProvider.refresh(context)
                StepTracker.refreshIfChanged(context)
            }
            AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION -> ringerProvider.refresh(context)
        }
    }
}
