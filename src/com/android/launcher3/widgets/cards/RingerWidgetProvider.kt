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
import android.media.AudioManager
import android.os.Vibrator
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.android.launcher3.R
import com.android.launcher3.widgets.WidgetShapes

class RingerWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
        val hasVibrator = hasVibrator(context)
        val mode = getMode(context, hasVibrator)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        return WidgetShapes.buildResponsiveViews(context, options) { tileSize ->
            if (tileSize.isSingleCell) {
                buildTile(context, appWidgetId, tileSize, mode, hasVibrator)
            } else {
                buildSlider(context, mode, hasVibrator)
            }
        }
    }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        WidgetShapes.clearShape(context, appWidgetId)
    }

    private fun buildTile(
        context: Context,
        appWidgetId: Int,
        tileSize: WidgetShapes.TileSize,
        mode: Int,
        hasVibrator: Boolean,
    ): RemoteViews {
        val segment = SEGMENTS.first { it.mode == mode }
        val active = mode == AudioManager.RINGER_MODE_NORMAL
        val nextMode =
            when (mode) {
                AudioManager.RINGER_MODE_NORMAL ->
                    if (hasVibrator) AudioManager.RINGER_MODE_VIBRATE
                    else AudioManager.RINGER_MODE_SILENT
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
        return RemoteViews(context.packageName, R.layout.widget_card_toggle).apply {
            WidgetShapes.applyTileBounds(this, tileSize)
            setInt(
                android.R.id.background,
                "setBackgroundResource",
                WidgetShapes.getBackground(WidgetShapes.getShape(context, appWidgetId), active),
            )
            setImageViewResource(R.id.widget_icon, segment.icon)
            setIconTint(context, R.id.widget_icon, active)
            setContentDescription(R.id.widget_root, context.getString(segment.label))
            setOnClickPendingIntent(R.id.widget_root, modeIntent(context, nextMode))
        }
    }

    private fun buildSlider(context: Context, mode: Int, hasVibrator: Boolean) =
        RemoteViews(context.packageName, R.layout.widget_card_ringer).apply {
            SEGMENTS.forEach { segment ->
                val selected = segment.mode == mode
                val available = hasVibrator || segment.mode != AudioManager.RINGER_MODE_VIBRATE
                setViewVisibility(segment.root, if (available) View.VISIBLE else View.GONE)
                setViewVisibility(segment.thumb, if (selected) View.VISIBLE else View.INVISIBLE)
                setIconTint(context, segment.iconView, selected)
                setInt(
                    segment.iconView,
                    "setImageAlpha",
                    getIconAlpha(context, selected),
                )
                setOnClickPendingIntent(segment.root, modeIntent(context, segment.mode))
            }
        }

    private fun RemoteViews.setIconTint(context: Context, viewId: Int, active: Boolean) {
        setColorStateList(
            viewId,
            "setImageTintList",
            WidgetShapes.getIconColor(context, active),
        )
    }

    private fun modeIntent(context: Context, mode: Int) =
        CardActionReceiver.pendingIntent(context, CardActionReceiver.ACTION_RINGER, mode)

    data class Segment(
        val mode: Int,
        val root: Int,
        val thumb: Int,
        val iconView: Int,
        val icon: Int,
        val label: Int,
    )

    companion object {
        private const val TAG = "RingerWidgetProvider"
        private const val UNSELECTED_ICON_ALPHA = 150

        val SEGMENTS =
            listOf(
                Segment(
                    AudioManager.RINGER_MODE_NORMAL,
                    R.id.ringer_normal,
                    R.id.ringer_normal_thumb,
                    R.id.ringer_normal_icon,
                    R.drawable.ic_card_ringer_normal,
                    R.string.card_ringer_normal,
                ),
                Segment(
                    AudioManager.RINGER_MODE_VIBRATE,
                    R.id.ringer_vibrate,
                    R.id.ringer_vibrate_thumb,
                    R.id.ringer_vibrate_icon,
                    R.drawable.ic_card_ringer_vibrate,
                    R.string.card_ringer_vibrate,
                ),
                Segment(
                    AudioManager.RINGER_MODE_SILENT,
                    R.id.ringer_silent,
                    R.id.ringer_silent_thumb,
                    R.id.ringer_silent_icon,
                    R.drawable.ic_card_ringer_silent,
                    R.string.card_ringer_silent,
                ),
            )

        fun getIconAlpha(context: Context, selected: Boolean): Int =
            if (selected || WidgetShapes.isGlassEnabled(context)) 255 else UNSELECTED_ICON_ALPHA

        private fun hasVibrator(context: Context): Boolean =
            context.getSystemService(Vibrator::class.java)?.hasVibrator() == true

        private fun getMode(context: Context, hasVibrator: Boolean): Int {
            val mode =
                context.getSystemService(AudioManager::class.java)?.ringerModeInternal
                    ?: AudioManager.RINGER_MODE_NORMAL
            return when {
                mode == AudioManager.RINGER_MODE_VIBRATE && !hasVibrator ->
                    AudioManager.RINGER_MODE_SILENT
                SEGMENTS.any { it.mode == mode } -> mode
                else -> AudioManager.RINGER_MODE_NORMAL
            }
        }

        fun setMode(context: Context, mode: Int) {
            if (SEGMENTS.none { it.mode == mode }) return
            val appContext = context.applicationContext
            CARD_EXECUTOR.execute {
                val audioManager =
                    appContext.getSystemService(AudioManager::class.java) ?: return@execute
                try {
                    audioManager.ringerModeInternal = mode
                    if (
                        mode == AudioManager.RINGER_MODE_NORMAL &&
                            audioManager.getStreamVolume(AudioManager.STREAM_RING) == 0
                    ) {
                        audioManager.setStreamVolume(AudioManager.STREAM_RING, 1, 0)
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "Cannot change the ringer mode", e)
                }
                RingerWidgetProvider().updateAll(appContext)
            }
        }
    }
}
