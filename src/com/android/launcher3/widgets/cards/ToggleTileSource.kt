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

import android.content.Context
import android.os.Bundle
import com.android.axion.platform.AxPlatformClient
import com.android.launcher3.R
import java.util.concurrent.ConcurrentHashMap

object ToggleTileSource {

    data class Icon(val active: Int, val inactive: Int)

    data class Toggle(val feature: String, val label: String, val icon: Icon)

    private val provider = ToggleTileWidgetProvider()
    private val states = ConcurrentHashMap<String, Bundle>()
    private var context: Context? = null

    private val icons =
        linkedMapOf(
            AxPlatformClient.FEATURE_WIFI to
                Icon(R.drawable.ic_toggle_wifi_on, R.drawable.ic_toggle_wifi_off),
            AxPlatformClient.FEATURE_MOBILE_DATA to
                Icon(R.drawable.ic_toggle_mobile_data_on, R.drawable.ic_toggle_mobile_data_off),
            AxPlatformClient.FEATURE_BLUETOOTH to
                Icon(R.drawable.ic_toggle_bluetooth_on, R.drawable.ic_toggle_bluetooth_off),
            AxPlatformClient.FEATURE_AIRPLANE_MODE to
                Icon(R.drawable.ic_toggle_airplane_mode_on, R.drawable.ic_toggle_airplane_mode_off),
            AxPlatformClient.FEATURE_DARK_MODE to
                Icon(R.drawable.ic_toggle_dark_mode_on, R.drawable.ic_toggle_dark_mode_off),
            AxPlatformClient.FEATURE_FLASHLIGHT to
                Icon(R.drawable.ic_toggle_flashlight_on, R.drawable.ic_toggle_flashlight_off),
            AxPlatformClient.FEATURE_ZEN to
                Icon(R.drawable.ic_toggle_zen_on, R.drawable.ic_toggle_zen_off),
            AxPlatformClient.FEATURE_ROTATION to
                Icon(R.drawable.ic_toggle_rotation_on, R.drawable.ic_toggle_rotation_off),
            AxPlatformClient.FEATURE_HOTSPOT to
                Icon(R.drawable.ic_toggle_hotspot_on, R.drawable.ic_toggle_hotspot_off),
            AxPlatformClient.FEATURE_LOCATION to
                Icon(R.drawable.ic_toggle_location_on, R.drawable.ic_toggle_location_off),
            AxPlatformClient.FEATURE_BATTERY_SAVER to
                Icon(R.drawable.ic_toggle_battery_saver_on, R.drawable.ic_toggle_battery_saver_off),
            AxPlatformClient.FEATURE_COLOR_INVERSION to
                Icon(R.drawable.ic_toggle_color_inversion_on, R.drawable.ic_toggle_color_inversion_off),
            AxPlatformClient.FEATURE_COLOR_CORRECTION to
                Icon(R.drawable.ic_toggle_color_correction_on, R.drawable.ic_toggle_color_correction_off),
            AxPlatformClient.FEATURE_NIGHT_LIGHT to
                Icon(R.drawable.ic_toggle_night_light_on, R.drawable.ic_toggle_night_light_off),
            AxPlatformClient.FEATURE_NFC to
                Icon(R.drawable.ic_toggle_nfc_on, R.drawable.ic_toggle_nfc_off),
            AxPlatformClient.FEATURE_CAST to
                Icon(R.drawable.ic_toggle_cast_on, R.drawable.ic_toggle_cast_off),
            AxPlatformClient.FEATURE_DATA_SAVER to
                Icon(R.drawable.ic_toggle_data_saver_on, R.drawable.ic_toggle_data_saver_off),
            AxPlatformClient.FEATURE_REDUCE_BRIGHTNESS to
                Icon(R.drawable.ic_toggle_reduce_brightness_on, R.drawable.ic_toggle_reduce_brightness_off),
            AxPlatformClient.FEATURE_AOD to
                Icon(R.drawable.ic_toggle_aod_on, R.drawable.ic_toggle_aod_off),
            AxPlatformClient.FEATURE_WORK_PROFILE to
                Icon(R.drawable.ic_toggle_work_profile_on, R.drawable.ic_toggle_work_profile_off),
            AxPlatformClient.FEATURE_CAFFEINE to
                Icon(R.drawable.ic_toggle_caffeine_on, R.drawable.ic_toggle_caffeine_off),
            AxPlatformClient.FEATURE_HEADS_UP to
                Icon(R.drawable.ic_toggle_heads_up_on, R.drawable.ic_toggle_heads_up_off),
            AxPlatformClient.FEATURE_READING_MODE to
                Icon(R.drawable.ic_toggle_reading_mode_on, R.drawable.ic_toggle_reading_mode_off),
            AxPlatformClient.FEATURE_SCREEN_RECORD to
                Icon(R.drawable.ic_toggle_screen_record, R.drawable.ic_toggle_screen_record),
            AxPlatformClient.FEATURE_SCREENSHOT to
                Icon(R.drawable.ic_toggle_screenshot, R.drawable.ic_toggle_screenshot),
        )

    private val listener =
        object : AxPlatformClient.Listener() {
            override fun onStateChanged(key: String, state: Bundle) {
                if (key !in icons) return
                val wasActive = isActive(key)
                val wasKnown = states.put(key, state) != null
                if (wasKnown && wasActive == isActive(key)) return
                val context = context ?: return
                if (key in ToggleTileWidgetProvider.getFeatures(context)) provider.refresh(context)
            }
        }

    fun start(context: Context) {
        if (this.context != null) return
        this.context = context
        val client = AxPlatformClient.getInstance()
        client.init(context)
        client.addListener(listener)
    }

    fun stop() {
        if (context == null) return
        context = null
        AxPlatformClient.getInstance().removeListener(listener)
        states.clear()
    }

    fun isActive(feature: String): Boolean = states[feature]?.getBoolean("active") == true

    fun getIcon(feature: String): Icon? = icons[feature]

    fun getLabel(feature: String): String? = states[feature]?.let(AxPlatformClient::getLabel)

    fun getSupported(): List<Toggle> {
        val client = AxPlatformClient.getInstance()
        val supported = client.supportedFeatures.toSet()
        return icons
            .filterKeys { it in supported }
            .map { (feature, icon) ->
                val label = AxPlatformClient.getLabel(client.getState(feature))
                Toggle(
                    feature,
                    label ?: feature.replace('_', ' ').replaceFirstChar(Char::titlecase),
                    icon,
                )
            }
    }
}
