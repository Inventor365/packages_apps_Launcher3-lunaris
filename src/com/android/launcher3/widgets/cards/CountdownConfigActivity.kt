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

import android.app.DatePickerDialog
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import com.android.launcher3.R
import java.time.LocalDate

class CountdownConfigActivity : CardConfigActivity(CountdownWidgetProvider()) {

    private lateinit var dateButton: Button
    private lateinit var date: LocalDate

    override fun onCreateConfig(savedInstanceState: Bundle?) {
        setContentView(R.layout.activity_card_countdown)
        val nameField = findViewById<EditText>(R.id.config_name)
        dateButton = findViewById(R.id.config_date)

        val config = CountdownWidgetProvider.getConfig(this, appWidgetId)
        if (savedInstanceState == null) nameField.setText(config?.name)
        val savedDay = savedInstanceState?.getLong(KEY_DATE)
        date =
            savedDay?.let(LocalDate::ofEpochDay)
                ?: config?.date
                ?: LocalDate.now().plusDays(DEFAULT_DAYS)
        showDate()

        dateButton.setOnClickListener { pickDate() }
        findViewById<Button>(R.id.btn_cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_apply).setOnClickListener {
            CountdownWidgetProvider.setConfig(
                this,
                appWidgetId,
                CountdownWidgetProvider.Config(nameField.text.toString().trim(), date),
            )
            applyConfig()
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::date.isInitialized) outState.putLong(KEY_DATE, date.toEpochDay())
    }

    private fun pickDate() {
        DatePickerDialog(
                this,
                { _, year, month, day ->
                    date = LocalDate.of(year, month + 1, day)
                    showDate()
                },
                date.year,
                date.monthValue - 1,
                date.dayOfMonth,
            )
            .apply { datePicker.minDate = System.currentTimeMillis() }
            .show()
    }

    private fun showDate() {
        dateButton.text = CountdownWidgetProvider.formatDate(date)
    }

    private companion object {
        const val KEY_DATE = "date"
        const val DEFAULT_DAYS = 7L
    }
}
