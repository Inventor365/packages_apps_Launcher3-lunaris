/*
 * Copyright (C) 2026 Lunaris AOSP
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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TileActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE_WIFI -> WifiWidgetProvider().toggleAndRefresh(context)
            ACTION_TOGGLE_BLUETOOTH -> BluetoothToggleWidgetProvider().toggleAndRefresh(context)
            ACTION_TOGGLE_MOBILE_DATA -> DataToggleWidgetProvider().toggleAndRefresh(context)
            ACTION_BATTERY_CLICK -> BatteryWidgetProvider.onClick(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_WIFI = "com.android.launcher3.widgets.action.TOGGLE_WIFI"
        const val ACTION_TOGGLE_BLUETOOTH = "com.android.launcher3.widgets.action.TOGGLE_BLUETOOTH"
        const val ACTION_TOGGLE_MOBILE_DATA =
            "com.android.launcher3.widgets.action.TOGGLE_MOBILE_DATA"
        const val ACTION_BATTERY_CLICK = "com.android.launcher3.widgets.action.BATTERY_WIDGET_CLICK"

        fun intent(context: Context, action: String): Intent =
            Intent(action).setClass(context, TileActionReceiver::class.java)
    }
}
