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

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

abstract class CardConfigActivity(private val provider: CardWidgetProvider) : AppCompatActivity() {

    protected var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        private set

    protected abstract fun onCreateConfig(savedInstanceState: Bundle?)

    final override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        val info = AppWidgetManager.getInstance(this)?.getAppWidgetInfo(appWidgetId)
        if (info?.provider != ComponentName(this, provider.javaClass)) {
            finish()
            return
        }
        setResult(Activity.RESULT_CANCELED, resultIntent())
        onCreateConfig(savedInstanceState)
    }

    protected fun applyConfig() {
        val context = applicationContext
        val id = appWidgetId
        CARD_EXECUTOR.execute { provider.update(context, intArrayOf(id)) }
        CardWidgetMonitor.sync(context)
        setResult(Activity.RESULT_OK, resultIntent())
    }

    private fun resultIntent() =
        Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
}
