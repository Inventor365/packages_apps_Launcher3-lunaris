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

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import androidx.core.widget.doAfterTextChanged
import com.android.launcher3.R
import java.text.Collator
import java.util.Locale

class WorldClockConfigActivity : CardConfigActivity(WorldClockWidgetProvider()) {

    private data class City(val name: String, val zoneId: String) {
        override fun toString() = "$name  ·  ${zoneId.substringBefore('/').replace('_', ' ')}"
    }

    private lateinit var adapter: ArrayAdapter<City>
    private lateinit var search: EditText
    private lateinit var emptyView: View
    private var cities = emptyList<City>()

    override fun onCreateConfig(savedInstanceState: Bundle?) {
        setContentView(R.layout.activity_card_world_clock)
        search = findViewById(R.id.config_search)
        emptyView = findViewById(R.id.config_empty)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1)
        search.doAfterTextChanged { showMatches() }
        findViewById<ListView>(R.id.config_list).apply {
            adapter = this@WorldClockConfigActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val city = this@WorldClockConfigActivity.adapter.getItem(position)
                if (city != null) {
                    WorldClockWidgetProvider.setZone(context, appWidgetId, city.zoneId)
                    applyConfig()
                    finish()
                }
            }
        }
        CARD_EXECUTOR.execute {
            val loaded = loadCities()
            runOnUiThread {
                cities = loaded
                showMatches()
            }
        }
    }

    private fun showMatches() {
        if (cities.isEmpty()) return
        val query = search.text.toString().trim()
        val matches =
            cities.filter {
                it.toString().contains(query, ignoreCase = true) ||
                    it.zoneId.replace('_', ' ').contains(query, ignoreCase = true)
            }
        adapter.clear()
        adapter.addAll(matches)
        emptyView.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadCities(): List<City> {
        val names = TimeZoneNames.getInstance(Locale.getDefault())
        val collator = Collator.getInstance()
        return TimeZone.getAvailableIDs(
                TimeZone.SystemTimeZoneType.CANONICAL_LOCATION,
                null,
                null,
            )
            .map { City(WorldClockWidgetProvider.getCityName(it, names), it) }
            .sortedWith { first, second -> collator.compare(first.name, second.name) }
    }
}
