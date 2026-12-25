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

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.widget.RemoteViews
import com.android.launcher3.R
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

private val frameHandler = Handler(CARD_EXECUTOR.looper)

private fun postFrame(token: Any, time: Long, frame: () -> Unit) {
    frameHandler.postAtTime(frame, token, time)
}

private fun partiallyUpdate(context: Context, appWidgetId: Int, views: RemoteViews) {
    AppWidgetManager.getInstance(context)?.partiallyUpdateAppWidget(appWidgetId, views)
}

class RpsWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        choiceViews(
                context,
                CardWidgetPrefs.get(context).getInt(KEY_CHOICE + appWidgetId, NO_CHOICE),
            )
            .apply {
                setOnClickPendingIntent(
                    android.R.id.background,
                    CardActionReceiver.pendingIntent(
                        context,
                        CardActionReceiver.ACTION_RPS,
                        appWidgetId,
                    ),
                )
            }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context).edit().remove(KEY_CHOICE + appWidgetId).apply()
    }

    companion object {
        const val SHUFFLE_FRAMES = 12
        const val FRAME_MS = 80L
        private const val KEY_CHOICE = "rps_choice_"
        private const val NO_CHOICE = 0
        private const val CHOICES = 3
        private val tokens = ConcurrentHashMap<Int, Any>()

        fun nextChoice(shown: Int): Int =
            if (shown == NO_CHOICE) Random.nextInt(1, CHOICES + 1)
            else (shown - 1 + Random.nextInt(1, CHOICES)) % CHOICES + 1

        fun saveChoice(context: Context, appWidgetId: Int, choice: Int) {
            val appContext = context.applicationContext
            CardWidgetPrefs.get(appContext)
                .edit()
                .putInt(KEY_CHOICE + appWidgetId, choice)
                .apply()
            CARD_EXECUTOR.execute { RpsWidgetProvider().update(appContext, intArrayOf(appWidgetId)) }
        }

        private fun choiceViews(context: Context, choice: Int) =
            RemoteViews(context.packageName, R.layout.widget_card_rps).apply {
                setDisplayedChild(R.id.rps_flipper, choice)
            }

        fun play(context: Context, appWidgetId: Int) {
            val appContext = context.applicationContext
            val token = tokens.computeIfAbsent(appWidgetId) { Any() }
            frameHandler.removeCallbacksAndMessages(token)
            val start = SystemClock.uptimeMillis()
            var shown = NO_CHOICE
            for (frame in 0 until SHUFFLE_FRAMES) {
                val choice = nextChoice(shown)
                shown = choice
                postFrame(token, start + frame * FRAME_MS) {
                    partiallyUpdate(appContext, appWidgetId, choiceViews(appContext, choice))
                }
            }
            val result = nextChoice(shown)
            postFrame(token, start + SHUFFLE_FRAMES * FRAME_MS) {
                saveChoice(appContext, appWidgetId, result)
            }
        }
    }
}

class BottleWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        angleViews(context, getAngle(context, appWidgetId)).apply {
            setOnClickPendingIntent(
                android.R.id.background,
                CardActionReceiver.pendingIntent(
                    context,
                    CardActionReceiver.ACTION_BOTTLE,
                    appWidgetId,
                ),
            )
        }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context).edit().remove(KEY_ANGLE + appWidgetId).apply()
    }

    companion object {
        private const val KEY_ANGLE = "bottle_angle_"
        private const val FRAME_MS = 40L
        private const val MIN_VELOCITY = 8f
        private const val SLOW_VELOCITY = 100f
        private val tokens = ConcurrentHashMap<Int, Any>()

        private fun getAngle(context: Context, appWidgetId: Int): Float =
            CardWidgetPrefs.get(context).getFloat(KEY_ANGLE + appWidgetId, 0f)

        fun saveAngle(context: Context, appWidgetId: Int, angle: Float) {
            val appContext = context.applicationContext
            CardWidgetPrefs.get(appContext)
                .edit()
                .putFloat(KEY_ANGLE + appWidgetId, angle)
                .apply()
            CARD_EXECUTOR.execute {
                BottleWidgetProvider().update(appContext, intArrayOf(appWidgetId))
            }
        }

        private fun angleViews(context: Context, angle: Float) =
            RemoteViews(context.packageName, R.layout.widget_card_bottle).apply {
                setFloat(R.id.bottle_image, "setRotation", angle)
            }

        fun spin(context: Context, appWidgetId: Int) {
            val appContext = context.applicationContext
            val token = tokens.computeIfAbsent(appWidgetId) { Any() }
            frameHandler.removeCallbacksAndMessages(token)
            var angle = getAngle(appContext, appWidgetId)
            var velocity = 700f + Random.nextFloat() * 600f
            var time = SystemClock.uptimeMillis()
            while (velocity > MIN_VELOCITY) {
                angle += velocity * FRAME_MS / 1000f
                velocity *= if (velocity > SLOW_VELOCITY) 0.94f else 0.91f
                time += FRAME_MS
                val frameAngle = angle % 360f
                postFrame(token, time) {
                    partiallyUpdate(appContext, appWidgetId, angleViews(appContext, frameAngle))
                }
            }
            val result = angle % 360f
            postFrame(token, time + FRAME_MS) { saveAngle(appContext, appWidgetId, result) }
        }
    }
}
