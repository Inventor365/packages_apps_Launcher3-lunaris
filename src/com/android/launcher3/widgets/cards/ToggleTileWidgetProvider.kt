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
import android.widget.RemoteViews
import com.android.axion.platform.AxPlatformClient
import com.android.launcher3.R
import com.android.launcher3.widgets.WidgetShapes

class ToggleTileWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
        val feature = getFeature(context, appWidgetId)
        val icon = feature?.let(ToggleTileSource::getIcon)
        val active = feature != null && ToggleTileSource.isActive(feature)
        val shape = WidgetShapes.getShape(context, appWidgetId)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        return WidgetShapes.buildResponsiveViews(context, options) { tileSize ->
            RemoteViews(context.packageName, R.layout.widget_card_toggle).apply {
                WidgetShapes.applyTileBounds(this, tileSize)
                setInt(
                    android.R.id.background,
                    "setBackgroundResource",
                    WidgetShapes.getBackground(shape, active),
                )
                setColorStateList(
                    R.id.widget_icon,
                    "setImageTintList",
                    WidgetShapes.getIconColor(context, active),
                )
                if (feature == null || icon == null) return@apply
                setImageViewResource(
                    R.id.widget_icon,
                    if (active) icon.active else icon.inactive,
                )
                setContentDescription(
                    R.id.widget_root,
                    ToggleTileSource.getLabel(feature)
                        ?: context.getString(R.string.card_toggle_label),
                )
                setOnClickPendingIntent(
                    R.id.widget_root,
                    CardActionReceiver.pendingIntent(
                        context,
                        CardActionReceiver.ACTION_TOGGLE,
                        appWidgetId,
                    ),
                )
            }
        }
    }

    override fun onRemoved(context: Context, appWidgetId: Int) {
        CardWidgetPrefs.get(context).edit().remove(KEY_FEATURE + appWidgetId).apply()
        WidgetShapes.clearShape(context, appWidgetId)
    }

    companion object {
        private const val KEY_FEATURE = "toggle_feature_"

        fun getFeature(context: Context, appWidgetId: Int): String? =
            CardWidgetPrefs.get(context).getString(KEY_FEATURE + appWidgetId, null)

        fun setFeature(context: Context, appWidgetId: Int, feature: String) {
            CardWidgetPrefs.get(context)
                .edit()
                .putString(KEY_FEATURE + appWidgetId, feature)
                .apply()
        }

        fun getFeatures(context: Context): Set<String> =
            CardWidgetPrefs.get(context)
                .all
                .filterKeys { it.startsWith(KEY_FEATURE) }
                .values
                .filterIsInstance<String>()
                .toSet()

        fun toggle(context: Context, appWidgetId: Int) {
            val feature = getFeature(context, appWidgetId) ?: return
            ToggleTileSource.start(context.applicationContext)
            AxPlatformClient.getInstance().toggle(feature)
        }
    }
}
