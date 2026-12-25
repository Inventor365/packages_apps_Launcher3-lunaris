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
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import java.time.LocalDate

object StepTracker : SensorEventListener {

    private const val KEY_DAY = "steps_day"
    private const val KEY_RAW = "steps_raw"
    private const val KEY_STEPS = "steps_today"
    private const val REPORT_LATENCY_US = 2_000_000
    private const val PUBLISH_DELAY_MS = 1_000L

    private val handler = Handler(Looper.getMainLooper())
    private val provider = PedometerWidgetProvider()
    private var context: Context? = null

    private var publishedSteps = -1

    private val publish = Runnable { context?.let(::refreshIfChanged) }

    fun refreshIfChanged(context: Context) {
        val steps = getSteps(context)
        if (steps == publishedSteps) return
        publishedSteps = steps
        provider.refresh(context)
    }

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSensor(context: Context): Boolean = getSensor(context) != null

    private fun getSensor(context: Context): Sensor? =
        context
            .getSystemService(SensorManager::class.java)
            ?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    fun start(context: Context) {
        if (this.context != null || !hasPermission(context)) return
        val sensor = getSensor(context) ?: return
        val registered =
            context
                .getSystemService(SensorManager::class.java)
                .registerListener(
                    this,
                    sensor,
                    SensorManager.SENSOR_DELAY_NORMAL,
                    REPORT_LATENCY_US,
                    handler,
                )
        if (registered) this.context = context
    }

    fun stop() {
        val context = context ?: return
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        handler.removeCallbacks(publish)
        CardWidgetPrefs.get(context).edit().remove(KEY_RAW).apply()
        this.context = null
    }

    fun getSteps(context: Context): Int {
        val prefs = CardWidgetPrefs.get(context)
        return if (prefs.getLong(KEY_DAY, -1) == LocalDate.now().toEpochDay()) {
            prefs.getInt(KEY_STEPS, 0)
        } else {
            0
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val context = context ?: return
        val prefs = CardWidgetPrefs.get(context)
        val raw = event.values[0].toLong()
        val lastRaw = prefs.getLong(KEY_RAW, -1)
        val today = LocalDate.now().toEpochDay()
        val sameDay = prefs.getLong(KEY_DAY, -1) == today
        val delta =
            when {
                !sameDay || lastRaw < 0 -> 0L
                raw < lastRaw -> raw
                else -> raw - lastRaw
            }
        if (sameDay && raw == lastRaw) return
        val steps = (if (sameDay) prefs.getInt(KEY_STEPS, 0) else 0) + delta.toInt()
        prefs
            .edit()
            .putLong(KEY_DAY, today)
            .putLong(KEY_RAW, raw)
            .putInt(KEY_STEPS, steps)
            .apply()
        if (
            context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
                !handler.hasCallbacks(publish)
        ) {
            handler.postDelayed(publish, PUBLISH_DELAY_MS)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
