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

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CardActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val value = intent.getIntExtra(EXTRA_VALUE, -1)
        when (intent.action) {
            ACTION_RPS -> RpsWidgetProvider.play(context, value)
            ACTION_BOTTLE -> BottleWidgetProvider.spin(context, value)
            ACTION_SCREEN_TIME -> ScreenTimeWidgetProvider.toggleDetails(context)
            ACTION_MEDIA_PREVIOUS -> MediaCardSource.previous()
            ACTION_MEDIA_PLAY_PAUSE -> MediaCardSource.playPause()
            ACTION_MEDIA_NEXT -> MediaCardSource.next()
            ACTION_RINGER -> RingerWidgetProvider.setMode(context, value)
            ACTION_TOGGLE -> ToggleTileWidgetProvider.toggle(context, value)
        }
    }

    companion object {
        private const val PREFIX = "com.android.launcher3.widgets.cards.action."
        const val ACTION_RPS = PREFIX + "RPS"
        const val ACTION_BOTTLE = PREFIX + "BOTTLE"
        const val ACTION_SCREEN_TIME = PREFIX + "SCREEN_TIME"
        const val ACTION_MEDIA_PREVIOUS = PREFIX + "MEDIA_PREVIOUS"
        const val ACTION_MEDIA_PLAY_PAUSE = PREFIX + "MEDIA_PLAY_PAUSE"
        const val ACTION_MEDIA_NEXT = PREFIX + "MEDIA_NEXT"
        const val ACTION_RINGER = PREFIX + "RINGER"
        const val ACTION_TOGGLE = PREFIX + "TOGGLE"
        private const val EXTRA_VALUE = "value"

        fun pendingIntent(context: Context, action: String, value: Int = 0): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                value,
                Intent(context, CardActionReceiver::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_VALUE, value),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        fun activityIntent(context: Context, intent: Intent): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
