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
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.android.axion.platform.AxPlatformClient
import com.android.launcher3.R
import com.android.launcher3.widgets.TileWidgetConfigActivity
import kotlin.math.roundToInt

class ToggleTileConfigActivity : CardConfigActivity(ToggleTileWidgetProvider()) {

    private val handler = Handler(Looper.getMainLooper())
    private val showUnavailable = Runnable { emptyView.visibility = View.VISIBLE }
    private lateinit var adapter: ArrayAdapter<ToggleTileSource.Toggle>
    private lateinit var emptyView: View

    private val chooseShape =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { finish() }

    private val listener =
        object : AxPlatformClient.Listener() {
            override fun onStateChanged(key: String, state: Bundle) = loadToggles()
        }

    override fun onCreateConfig(savedInstanceState: Bundle?) {
        setContentView(R.layout.activity_card_toggle)
        emptyView = findViewById(R.id.config_empty)
        adapter = ToggleAdapter()
        findViewById<ListView>(R.id.config_list).apply {
            adapter = this@ToggleTileConfigActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                this@ToggleTileConfigActivity.adapter.getItem(position)?.let(::select)
            }
        }
        val client = AxPlatformClient.getInstance()
        client.init(this)
        client.addListener(listener)
        handler.postDelayed(showUnavailable, UNAVAILABLE_DELAY_MS)
        loadToggles()
    }

    override fun onDestroy() {
        handler.removeCallbacks(showUnavailable)
        AxPlatformClient.getInstance().removeListener(listener)
        super.onDestroy()
    }

    private fun loadToggles() {
        if (!adapter.isEmpty) return
        val toggles = ToggleTileSource.getSupported()
        if (toggles.isEmpty()) return
        handler.removeCallbacks(showUnavailable)
        emptyView.visibility = View.GONE
        adapter.addAll(toggles)
    }

    private fun select(toggle: ToggleTileSource.Toggle) {
        ToggleTileWidgetProvider.setFeature(this, appWidgetId, toggle.feature)
        applyConfig()
        chooseShape.launch(
            Intent(this, TileWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        )
    }

    private inner class ToggleAdapter :
        ArrayAdapter<ToggleTileSource.Toggle>(
            this@ToggleTileConfigActivity,
            android.R.layout.simple_list_item_1,
        ) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = super.getView(position, convertView, parent) as TextView
            val toggle = getItem(position) ?: return view
            val density = resources.displayMetrics.density
            view.text = toggle.label
            view.compoundDrawablePadding = (16 * density).roundToInt()
            val size = (24 * density).roundToInt()
            val icon = getDrawable(toggle.icon.active)?.mutate()
            icon?.setBounds(0, 0, size, size)
            icon?.setTintList(view.textColors)
            view.setCompoundDrawablesRelative(icon, null, null, null)
            return view
        }
    }

    private companion object {
        const val UNAVAILABLE_DELAY_MS = 3_000L
    }
}
