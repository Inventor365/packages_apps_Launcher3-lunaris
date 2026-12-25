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

import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

import androidx.core.content.ContextCompat

import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import com.android.launcher3.widgets.cards.CardWidgetMonitor

/**
 * Keeps the Rising widgets in sync with the system state they display.
 *
 * The widgets used to poll from a coroutine every 1-2 seconds, which kept the launcher process
 * busy and drained the battery. They are event driven instead: this receiver is only registered
 * while at least one of the widgets exists, and each widget also refreshes from its normal app
 * widget update period and when it is tapped.
 */
object WidgetRefreshReceiver : BroadcastReceiver() {

    private const val MOBILE_DATA_SETTING = "mobile_data"

    private val components = listOf(
        BatteryWidgetProvider::class.java,
        PhotoWidgetProvider::class.java,
        WifiWidgetProvider::class.java,
        BluetoothToggleWidgetProvider::class.java,
        DataToggleWidgetProvider::class.java,
    )

    private var registered = false

    private val mobileDataObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            appContext?.let { DataToggleWidgetProvider.refresh(it) }
        }
    }

    private var appContext: Context? = null

    private var glassContext: Context? = null

    private val glassListener = LauncherPrefChangeListener { key ->
        if (key == LauncherPrefs.WIDGET_BLUR.sharedPrefKey) {
            glassContext?.let { UI_HELPER_EXECUTOR.execute { refreshTiles(it) } }
        }
    }

    @Synchronized
    fun register(context: Context) {
        if (registered) return
        val appContext = context.applicationContext
        this.appContext = appContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
            addAction(TelephonyManager.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED)
        }
        ContextCompat.registerReceiver(
            appContext, this, filter, ContextCompat.RECEIVER_EXPORTED
        )
        observeMobileData(appContext)
        registered = true
    }

    private fun observeMobileData(appContext: Context) {
        val resolver = appContext.contentResolver
        resolver.unregisterContentObserver(mobileDataObserver)
        resolver.registerContentObserver(
            Settings.Global.getUriFor(MOBILE_DATA_SETTING), false, mobileDataObserver
        )
        val dataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
        if (SubscriptionManager.isValidSubscriptionId(dataSubId)) {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(MOBILE_DATA_SETTING + dataSubId),
                false,
                mobileDataObserver
            )
        }
    }

    @Synchronized
    private fun onDataSimChanged(appContext: Context) {
        if (registered) observeMobileData(appContext)
    }

    @Synchronized
    private fun observeGlass(context: Context) {
        if (glassContext != null) return
        val appContext = context.applicationContext
        glassContext = appContext
        LauncherPrefs.get(appContext).addListener(glassListener, LauncherPrefs.WIDGET_BLUR)
    }

    fun registerIfInUse(context: Context) {
        observeGlass(context)
        CardWidgetMonitor.sync(context, refresh = true)
        if (isInUse(context.applicationContext)) {
            register(context)
            refreshAll(context)
        }
    }

    @Synchronized
    fun unregisterIfUnused(context: Context) {
        if (!registered) return
        val appContext = context.applicationContext
        if (isInUse(appContext)) return
        appContext.unregisterReceiver(this)
        appContext.contentResolver.unregisterContentObserver(mobileDataObserver)
        registered = false
    }

    private fun isInUse(appContext: Context): Boolean {
        val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return false
        return components.any {
            appWidgetManager.getAppWidgetIds(ComponentName(appContext, it)).isNotEmpty()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        when (intent.action) {
            Intent.ACTION_BATTERY_CHANGED ->
                UI_HELPER_EXECUTOR.execute { BatteryWidgetProvider.refresh(appContext) }
            WifiManager.WIFI_STATE_CHANGED_ACTION -> WifiWidgetProvider.refresh(appContext)
            BluetoothAdapter.ACTION_STATE_CHANGED ->
                BluetoothToggleWidgetProvider.refresh(appContext)
            ConnectivityManager.CONNECTIVITY_ACTION -> DataToggleWidgetProvider.refresh(appContext)
            TelephonyManager.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED -> {
                onDataSimChanged(appContext)
                DataToggleWidgetProvider.refresh(appContext)
            }
        }
    }

    /** Refreshes every Rising widget. */
    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        BatteryWidgetProvider.refresh(appContext)
        PhotoWidgetProvider.refresh(appContext)
        refreshTiles(appContext)
    }

    private fun refreshTiles(appContext: Context) {
        WifiWidgetProvider.refresh(appContext)
        BluetoothToggleWidgetProvider.refresh(appContext)
        DataToggleWidgetProvider.refresh(appContext)
        CardWidgetMonitor.refreshTiles(appContext)
    }
}
