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

import android.bluetooth.BluetoothManager
import android.content.Context

import com.android.launcher3.R

class BluetoothToggleWidgetProvider : BaseToggleTileWidgetProvider() {

    companion object {
        fun refresh(context: Context) {
            BluetoothToggleWidgetProvider().updateWidget(context)
        }
    }

    override fun getLayoutId() = R.layout.widget_bluetooth_tile

    private fun adapter(context: Context) =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun isServiceActive(context: Context): Boolean {
        return adapter(context)?.isEnabled == true
    }

    override fun toggleService(context: Context) {
        val bluetoothAdapter = adapter(context) ?: return
        if (bluetoothAdapter.isEnabled) {
            bluetoothAdapter.disable()
        } else {
            bluetoothAdapter.enable()
        }
    }

    override fun getIconResource(isActive: Boolean): Int {
        return if (isActive) R.drawable.ic_bluetooth_icon_on else R.drawable.ic_bluetooth_icon_off
    }

    override fun getActionString() = TileActionReceiver.ACTION_TOGGLE_BLUETOOTH
}
