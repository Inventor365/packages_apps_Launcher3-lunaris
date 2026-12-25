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
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews

abstract class CardWidgetProvider : AppWidgetProvider() {

    protected abstract fun buildViews(context: Context, appWidgetId: Int): RemoteViews

    protected open fun onRemoved(context: Context, appWidgetId: Int) {}

    fun getWidgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context)
            ?.getAppWidgetIds(ComponentName(context, javaClass)) ?: IntArray(0)

    fun update(context: Context, appWidgetIds: IntArray) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        appWidgetIds.forEach { id ->
            try {
                manager.updateAppWidget(id, buildViews(context, id))
            } catch (e: RuntimeException) {
                Log.e(TAG, "Failed to update ${javaClass.simpleName} $id", e)
            }
        }
    }

    fun updateAll(context: Context) = update(context, getWidgetIds(context))

    fun refresh(context: Context) {
        val appContext = context.applicationContext
        CARD_EXECUTOR.execute { updateAll(appContext) }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateAsync(context, appWidgetIds)
        CardWidgetMonitor.sync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateAsync(context, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { onRemoved(context, it) }
    }

    override fun onDisabled(context: Context) {
        CardWidgetMonitor.sync(context)
    }

    private fun updateAsync(context: Context, appWidgetIds: IntArray) {
        val appContext = context.applicationContext
        val pendingResult: PendingResult? = goAsync()
        CARD_EXECUTOR.execute {
            try {
                update(appContext, appWidgetIds)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private companion object {
        const val TAG = "CardWidgetProvider"
    }
}
