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

import android.content.Context
import android.telephony.TelephonyManager
import android.util.Log

import com.android.launcher3.R
import com.android.launcher3.util.MobileDataUtils

class DataToggleWidgetProvider : BaseToggleTileWidgetProvider() {

    companion object {
        private const val TAG = "DataToggleWidget"

        fun refresh(context: Context) {
            DataToggleWidgetProvider().updateWidget(context)
        }
    }

    override fun getLayoutId() = R.layout.widget_data_tile

    override fun isServiceActive(context: Context): Boolean {
        val telephonyManager = MobileDataUtils.getDataTelephonyManager(context) ?: return false
        return try {
            telephonyManager.isDataEnabled
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to read mobile data state", e)
            false
        }
    }

    override fun toggleService(context: Context) {
        val telephonyManager = MobileDataUtils.getDataTelephonyManager(context) ?: return
        try {
            telephonyManager.setDataEnabledForReason(
                TelephonyManager.DATA_ENABLED_REASON_USER,
                !telephonyManager.isDataEnabled
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle mobile data", e)
        }
    }

    override fun getIconResource(isActive: Boolean): Int {
        return if (isActive) R.drawable.ic_signal_cellular_alt_24 else R.drawable.ic_mobiledata_off_24
    }

    override fun getActionString() = TileActionReceiver.ACTION_TOGGLE_MOBILE_DATA
}
