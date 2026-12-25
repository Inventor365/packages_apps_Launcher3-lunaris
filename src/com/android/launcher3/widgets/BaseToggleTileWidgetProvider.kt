/*
 * Copyright (C) 2023-2025 the risingOS Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews

import com.android.launcher3.R

abstract class BaseToggleTileWidgetProvider : BaseToggleWidgetProvider() {

    abstract fun toggleService(context: Context)

    protected abstract fun getIconResource(isActive: Boolean): Int

    protected abstract fun getActionString(): String

    fun toggleAndRefresh(context: Context) {
        toggleService(context)
        updateWidget(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val isActive = isServiceActive(context)
        val iconColor = WidgetShapes.getIconColor(context, isActive)
        val iconRes = getIconResource(isActive)
        val pendingIntent = createToggleIntent(context)
        updateSingleWidget(
            context, appWidgetManager, appWidgetId, newOptions, isActive, iconColor, iconRes,
            pendingIntent
        )
    }

    override fun updateWidget(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
        val appWidgetIds = appWidgetManager.getAppWidgetIds(ComponentName(context, this::class.java))
        if (appWidgetIds.isEmpty()) return
        val isActive = isServiceActive(context)
        val iconColor = WidgetShapes.getIconColor(context, isActive)
        val iconRes = getIconResource(isActive)
        val pendingIntent = createToggleIntent(context)
        appWidgetIds.forEach { appWidgetId ->
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            updateSingleWidget(
                context, appWidgetManager, appWidgetId, options, isActive, iconColor, iconRes,
                pendingIntent
            )
        }
    }

    private fun createToggleIntent(context: Context): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            0,
            TileActionReceiver.intent(context, getActionString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateSingleWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        options: Bundle?,
        isActive: Boolean,
        iconColor: Int,
        iconRes: Int,
        pendingIntent: PendingIntent,
    ) {
        val shape = WidgetShapes.getShape(context, appWidgetId)
        val backgroundRes = WidgetShapes.getBackground(shape, isActive)
        val remoteViews = WidgetShapes.buildResponsiveViews(context, options) { tileSize ->
            RemoteViews(context.packageName, getLayoutId()).apply {
                WidgetShapes.applyTileBounds(this, tileSize)
                // The shape lives on the view carrying android.R.id.background: the launcher
                // uses it as the widget background and clips the widget to its outline, so
                // setting the shape here is what makes the selected shape visible.
                setInt(android.R.id.background, "setBackgroundResource", backgroundRes)
                setColorStateList(R.id.widget_icon, "setImageTintList", iconColor)
                setImageViewResource(R.id.widget_icon, iconRes)
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
        }
        appWidgetManager.updateAppWidget(appWidgetId, remoteViews)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetShapes.clearShape(context, it) }
    }
}
