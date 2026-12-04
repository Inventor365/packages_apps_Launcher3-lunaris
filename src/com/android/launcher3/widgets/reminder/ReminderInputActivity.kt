/*
 * Copyright (C) 2026 The Android Open Source Project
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
package com.android.launcher3.widgets.reminder

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.android.launcher3.R

/**
 * Floating Quick Alarm composer & queue manager opened when tapping the widget input bar,
 * Add button, or header.
 */
class ReminderInputActivity : AppCompatActivity() {

    private lateinit var inputField: EditText
    private lateinit var addButton: TextView
    private lateinit var previewText: TextView
    private lateinit var queueList: LinearLayout
    private lateinit var emptyState: View
    private lateinit var countBadge: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reminder_input)

        findViewById<View>(R.id.reminder_dialog_backdrop).setOnClickListener { finish() }
        findViewById<View>(R.id.reminder_dialog_card).setOnClickListener { /* Consume taps */ }
        findViewById<View>(R.id.reminder_dialog_close).setOnClickListener { finish() }

        inputField = findViewById(R.id.reminder_dialog_input)
        addButton = findViewById(R.id.reminder_dialog_add)
        previewText = findViewById(R.id.reminder_dialog_preview)
        queueList = findViewById(R.id.reminder_dialog_queue_list)
        emptyState = findViewById(R.id.reminder_dialog_empty_state)
        countBadge = findViewById(R.id.reminder_dialog_count_badge)

        addButton.setOnClickListener { submitInput() }
        inputField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitInput()
                true
            } else {
                false
            }
        }
        inputField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updatePreview(s?.toString().orEmpty())
            }
        })

        bindPreset(R.id.dialog_preset_5m, 5 * 60_000L, "5m Timer")
        bindPreset(R.id.dialog_preset_10m, 10 * 60_000L, "10m Timer")
        bindPreset(R.id.dialog_preset_15m, 15 * 60_000L, "15m Timer")
        bindPreset(R.id.dialog_preset_25m, 25 * 60_000L, "Pomodoro")
        bindPreset(R.id.dialog_preset_1h, 60 * 60_000L, "1h Timer")

        inputField.requestFocus()
        renderQueue()
    }

    override fun onResume() {
        super.onResume()
        renderQueue()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderQueue()
    }

    private fun bindPreset(viewId: Int, durationMs: Long, label: String) {
        findViewById<View>(viewId).setOnClickListener {
            addAndSchedule(System.currentTimeMillis() + durationMs, label)
        }
    }

    private fun submitInput() {
        val raw = inputField.text?.toString().orEmpty()
        val parsed = ReminderParser.parse(raw)
        if (parsed == null) {
            previewText.visibility = View.VISIBLE
            previewText.setTextColor(ContextCompat.getColor(this, R.color.reminder_text_secondary))
            previewText.setText(R.string.reminder_invalid_format)
            return
        }
        addAndSchedule(parsed.triggerAtMillis, parsed.label)
        inputField.setText("")
        previewText.visibility = View.GONE
    }

    private fun addAndSchedule(triggerAtMillis: Long, label: String) {
        ReminderReceiver.ensureNotificationChannel(this)
        val item = ReminderStore.add(this, triggerAtMillis, label)
        ReminderScheduler.schedule(this, item)
        ReminderWidgetProvider.updateAllWidgets(this)
        addButton.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        renderQueue()
    }

    private fun updatePreview(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            previewText.visibility = View.GONE
            return
        }
        val parsed = ReminderParser.parse(trimmed)
        previewText.visibility = View.VISIBLE
        if (parsed != null) {
            val previewItem = ReminderItem(0, parsed.triggerAtMillis, parsed.label, 0L)
            val timeStr = previewItem.formatTriggerTime(this)
            val countdownStr = previewItem.formatCountdown()
            previewText.setTextColor(ContextCompat.getColor(this, R.color.reminder_accent_bg))
            previewText.text = getString(
                R.string.reminder_preview_format,
                timeStr,
                countdownStr,
                parsed.label,
            )
        } else {
            previewText.setTextColor(ContextCompat.getColor(this, R.color.reminder_text_secondary))
            previewText.setText(R.string.reminder_invalid_format)
        }
    }

    private fun renderQueue() {
        queueList.removeAllViews()
        val now = System.currentTimeMillis()
        val items = ReminderStore.getAll(this)
        if (items.isEmpty()) {
            countBadge.visibility = View.GONE
            emptyState.visibility = View.VISIBLE
            queueList.visibility = View.GONE
            return
        }

        countBadge.visibility = View.VISIBLE
        countBadge.text = items.size.toString()
        emptyState.visibility = View.GONE
        queueList.visibility = View.VISIBLE

        val inflater = LayoutInflater.from(this)
        for (item in items) {
            val row = inflater.inflate(R.layout.item_reminder_queue, queueList, false)
            row.findViewById<TextView>(R.id.item_reminder_time).text =
                item.formatTriggerTime(this, now)
            row.findViewById<TextView>(R.id.item_reminder_label).text = item.label
            row.findViewById<TextView>(R.id.item_reminder_countdown).text =
                item.formatCountdown(now)
            row.findViewById<ImageButton>(R.id.item_reminder_cancel).setOnClickListener {
                ReminderScheduler.cancel(this, item.id)
                ReminderStore.remove(this, item.id)
                ReminderWidgetProvider.updateAllWidgets(this)
                renderQueue()
            }
            queueList.addView(row)
        }
    }
}
