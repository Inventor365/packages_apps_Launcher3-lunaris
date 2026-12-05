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

import android.Manifest
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.android.launcher3.R
import kotlin.math.roundToInt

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
    private lateinit var presetEditToggle: TextView
    private lateinit var presetResetButton: TextView
    private lateinit var presetScroll: View
    private lateinit var presetContainer: LinearLayout
    private lateinit var presetEmptyHint: View
    private lateinit var presetEditor: View
    private lateinit var presetInput: EditText
    private lateinit var presetAddButton: TextView
    private lateinit var presetError: TextView
    private var isEditingPresets = false

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            warnIfAlarmsCannotRing()
        }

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
        presetEditToggle = findViewById(R.id.dialog_preset_edit_toggle)
        presetResetButton = findViewById(R.id.dialog_preset_reset)
        presetScroll = findViewById(R.id.dialog_preset_scroll)
        presetContainer = findViewById(R.id.dialog_preset_container)
        presetEmptyHint = findViewById(R.id.dialog_preset_empty_hint)
        presetEditor = findViewById(R.id.dialog_preset_editor)
        presetInput = findViewById(R.id.dialog_preset_input)
        presetAddButton = findViewById(R.id.dialog_preset_add_btn)
        presetError = findViewById(R.id.dialog_preset_error)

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

        presetEditToggle.setOnClickListener {
            isEditingPresets = !isEditingPresets
            presetError.visibility = View.GONE
            renderPresets()
            if (isEditingPresets) {
                presetInput.requestFocus()
            } else {
                inputField.requestFocus()
            }
        }

        presetResetButton.setOnClickListener {
            ReminderStore.resetPresets(this)
            ReminderWidgetProvider.updateAllWidgets(this)
            presetError.visibility = View.GONE
            presetResetButton.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            renderPresets()
        }

        presetAddButton.setOnClickListener { submitNewPreset() }
        presetInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitNewPreset()
                true
            } else {
                false
            }
        }
        presetInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                presetError.visibility = View.GONE
            }
        })

        inputField.requestFocus()
        renderPresets()
        renderQueue()
        if (savedInstanceState == null) {
            ensureNotificationAccess()
        }
    }

    private fun ensureNotificationAccess() {
        if (!ReminderReceiver.hasNotificationPermission(this)) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            warnIfAlarmsCannotRing()
        }
    }

    private fun warnIfAlarmsCannotRing() {
        if (!ReminderReceiver.canPostNotifications(this)) {
            Toast.makeText(this, R.string.reminder_notifications_disabled, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        renderPresets()
        renderQueue()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderPresets()
        renderQueue()
        ensureNotificationAccess()
    }

    private fun renderPresets() {
        val presets = ReminderStore.getPresets(this)
        presetEditToggle.setText(
            if (isEditingPresets) R.string.reminder_presets_done else R.string.reminder_presets_edit
        )
        presetEditor.visibility = if (isEditingPresets) View.VISIBLE else View.GONE
        val showReset = isEditingPresets && !ReminderStore.isUsingDefaultPresets(this)
        presetResetButton.visibility = if (showReset) View.VISIBLE else View.GONE

        presetContainer.removeAllViews()
        if (presets.isEmpty()) {
            presetScroll.visibility = View.GONE
            presetEmptyHint.visibility = View.VISIBLE
            return
        }

        presetScroll.visibility = View.VISIBLE
        presetEmptyHint.visibility = View.GONE

        val density = resources.displayMetrics.density
        val heightPx = (32f * density).roundToInt()
        val padHPx = (12f * density).roundToInt()
        val marginEndPx = (6f * density).roundToInt()
        val normalTextColor = ContextCompat.getColor(this, R.color.reminder_text_primary)
        val editTextColor = ContextCompat.getColor(this, R.color.reminder_tonal_text)
        val typeFace = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        presets.forEachIndexed { index, preset ->
            val chip = TextView(this).apply {
                setBackgroundResource(
                    if (isEditingPresets) R.drawable.widget_reminder_badge_bg
                    else R.drawable.widget_reminder_chip_bg
                )
                isClickable = true
                isFocusable = true
                typeface = typeFace
                gravity = Gravity.CENTER
                isSingleLine = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(if (isEditingPresets) editTextColor else normalTextColor)
                setPadding(padHPx, 0, padHPx, 0)
                if (isEditingPresets) {
                    text = "${preset.chipLabel}  ×"
                    contentDescription = getString(R.string.reminder_preset_remove_cd, preset.chipLabel)
                    setOnClickListener {
                        ReminderStore.removePreset(this@ReminderInputActivity, preset.id)
                        ReminderWidgetProvider.updateAllWidgets(this@ReminderInputActivity)
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        presetError.visibility = View.GONE
                        renderPresets()
                    }
                } else {
                    text = preset.chipLabel
                    setOnClickListener {
                        addAndSchedule(
                            System.currentTimeMillis() + preset.durationMs,
                            preset.alarmLabel,
                        )
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, heightPx)
            if (index < presets.lastIndex) {
                lp.marginEnd = marginEndPx
            }
            presetContainer.addView(chip, lp)
        }
    }

    private fun submitNewPreset() {
        val raw = presetInput.text?.toString().orEmpty()
        val parsed = ReminderParser.parsePreset(raw) { getString(R.string.reminder_timer_label, it) }
        if (parsed == null) {
            presetError.setText(R.string.reminder_preset_invalid)
            presetError.visibility = View.VISIBLE
            return
        }
        val current = ReminderStore.getPresets(this)
        if (current.size >= ReminderStore.MAX_PRESETS) {
            presetError.text = getString(R.string.reminder_preset_max_reached, ReminderStore.MAX_PRESETS)
            presetError.visibility = View.VISIBLE
            return
        }
        val updated = ReminderStore.addPreset(
            context = this,
            durationMs = parsed.durationMs,
            chipLabel = parsed.chipLabel,
            alarmLabel = parsed.alarmLabel,
        )
        if (updated == null) {
            presetError.setText(R.string.reminder_preset_duplicate)
            presetError.visibility = View.VISIBLE
            return
        }
        presetInput.setText("")
        presetError.visibility = View.GONE
        presetAddButton.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        ReminderWidgetProvider.updateAllWidgets(this)
        renderPresets()
    }

    private fun submitInput() {
        val raw = inputField.text?.toString().orEmpty()
        val parsed = ReminderParser.parse(raw, getString(R.string.reminder_default_label))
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
        val parsed = ReminderParser.parse(trimmed, getString(R.string.reminder_default_label))
        previewText.visibility = View.VISIBLE
        if (parsed != null) {
            val previewItem = ReminderItem(0, parsed.triggerAtMillis, parsed.label, 0L)
            val timeStr = previewItem.formatTriggerTime(this)
            val countdownStr = previewItem.formatCountdown(this)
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
                item.formatCountdown(this, now)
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
