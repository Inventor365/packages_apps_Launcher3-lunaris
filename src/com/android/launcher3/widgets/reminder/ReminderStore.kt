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

import android.content.Context
import com.android.launcher3.R
import org.json.JSONArray
import org.json.JSONObject

/** Thread-safe SharedPreferences-backed storage for queued Quick Alarms. */
object ReminderStore {

    private const val PREFS_NAME = "quick_alarm_widget_prefs"
    private const val KEY_REMINDERS = "reminders_json"
    private const val KEY_NEXT_ID = "next_id"
    private const val KEY_PRESETS = "presets_json"
    private const val KEY_NEXT_PRESET_ID = "next_preset_id"
    private const val INITIAL_ID = 1000
    private const val MAX_ID = 900_000
    private const val EXPIRED_GRACE_MS = 60_000L
    const val MISSED_WINDOW_MS = 5 * 60_000L

    const val MAX_PRESETS = 5

    fun defaultPresets(context: Context): List<ReminderPreset> = listOf(
        ReminderPreset(
            "preset_5m",
            5 * 60_000L,
            context.getString(R.string.reminder_preset_5m),
            context.getString(R.string.reminder_timer_label, "5m"),
        ),
        ReminderPreset(
            "preset_10m",
            10 * 60_000L,
            context.getString(R.string.reminder_preset_10m),
            context.getString(R.string.reminder_timer_label, "10m"),
        ),
        ReminderPreset(
            "preset_15m",
            15 * 60_000L,
            context.getString(R.string.reminder_preset_15m),
            context.getString(R.string.reminder_timer_label, "15m"),
        ),
        ReminderPreset(
            "preset_25m",
            25 * 60_000L,
            context.getString(R.string.reminder_preset_25m),
            context.getString(R.string.reminder_pomodoro_label),
        ),
        ReminderPreset(
            "preset_1h",
            60 * 60_000L,
            context.getString(R.string.reminder_preset_1h),
            context.getString(R.string.reminder_timer_label, "1h"),
        ),
    )

    private val lock = Any()

    fun getAll(context: Context): List<ReminderItem> = synchronized(lock) {
        val now = System.currentTimeMillis()
        val raw = loadRawLocked(context)
        val retained = raw.filter { it.triggerAtMillis > now - MISSED_WINDOW_MS }
        if (retained.size != raw.size) {
            saveLocked(context, retained)
        }
        retained
            .filter { it.triggerAtMillis > now - EXPIRED_GRACE_MS }
            .sortedBy { it.triggerAtMillis }
    }

    fun getAllIncludingExpired(context: Context): List<ReminderItem> = synchronized(lock) {
        loadRawLocked(context).sortedBy { it.triggerAtMillis }
    }

    fun add(context: Context, triggerAtMillis: Long, label: String): ReminderItem =
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            var nextId = prefs.getInt(KEY_NEXT_ID, INITIAL_ID)
            if (nextId < INITIAL_ID || nextId >= MAX_ID) {
                nextId = INITIAL_ID
            }
            val now = System.currentTimeMillis()
            val item = ReminderItem(
                id = nextId,
                triggerAtMillis = triggerAtMillis,
                label = label,
                createdAtMillis = now,
            )
            val updated = (loadRawLocked(context)
                .filter { it.triggerAtMillis > now - MISSED_WINDOW_MS } + item)
                .sortedBy { it.triggerAtMillis }
            prefs.edit()
                .putInt(KEY_NEXT_ID, nextId + 1)
                .putString(KEY_REMINDERS, toJson(updated))
                .apply()
            item
        }

    fun remove(context: Context, id: Int): ReminderItem? = synchronized(lock) {
        val current = loadRawLocked(context)
        val removed = current.firstOrNull { it.id == id } ?: return@synchronized null
        val updated = current.filterNot { it.id == id }
        saveLocked(context, updated)
        removed
    }

    fun findById(context: Context, id: Int): ReminderItem? = synchronized(lock) {
        loadRawLocked(context).firstOrNull { it.id == id }
    }

    fun clearExpired(context: Context, nowMillis: Long = System.currentTimeMillis()): List<ReminderItem> =
        synchronized(lock) {
            val current = loadRawLocked(context)
            val active = current.filter { it.triggerAtMillis > nowMillis }.sortedBy { it.triggerAtMillis }
            if (active.size != current.size) {
                saveLocked(context, active)
            }
            active
        }

    fun getPresets(context: Context): List<ReminderPreset> = synchronized(lock) {
        loadPresetsLocked(context)
    }

    fun isUsingDefaultPresets(context: Context): Boolean = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_PRESETS)) return@synchronized true
        loadPresetsLocked(context).map { it.id to it.durationMs } ==
            defaultPresets(context).map { it.id to it.durationMs }
    }

    fun addPreset(
        context: Context,
        durationMs: Long,
        chipLabel: String,
        alarmLabel: String,
    ): List<ReminderPreset>? = synchronized(lock) {
        val current = loadPresetsLocked(context)
        if (current.size >= MAX_PRESETS) return@synchronized null
        if (current.any {
                it.durationMs == durationMs && it.alarmLabel.equals(alarmLabel, ignoreCase = true)
            }) {
            return@synchronized null
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextNum = prefs.getInt(KEY_NEXT_PRESET_ID, 1)
        val created = ReminderPreset(
            id = "custom_$nextNum",
            durationMs = durationMs,
            chipLabel = chipLabel,
            alarmLabel = alarmLabel,
        )
        val updated = current + created
        prefs.edit()
            .putInt(KEY_NEXT_PRESET_ID, nextNum + 1)
            .putString(KEY_PRESETS, presetsToJson(updated))
            .apply()
        updated
    }

    fun removePreset(context: Context, presetId: String): List<ReminderPreset> = synchronized(lock) {
        val current = loadPresetsLocked(context)
        val updated = current.filterNot { it.id == presetId }
        savePresetsLocked(context, updated)
        updated
    }

    fun resetPresets(context: Context): List<ReminderPreset> = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_PRESETS).apply()
        defaultPresets(context)
    }

    private fun loadPresetsLocked(context: Context): List<ReminderPreset> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_PRESETS)) return defaultPresets(context)
        val jsonStr = prefs.getString(KEY_PRESETS, null) ?: return defaultPresets(context)
        return try {
            val array = JSONArray(jsonStr)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val durationMs = obj.optLong("durationMs", -1L)
                    val chipLabel = obj.optString("chipLabel", "")
                    val alarmLabel = obj.optString("alarmLabel", "")
                    if (id.isNotEmpty() && durationMs > 0L && chipLabel.isNotEmpty()) {
                        add(
                            ReminderPreset(
                                id = id,
                                durationMs = durationMs,
                                chipLabel = chipLabel,
                                alarmLabel = alarmLabel.ifEmpty { chipLabel },
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            defaultPresets(context)
        }
    }

    private fun savePresetsLocked(context: Context, presets: List<ReminderPreset>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_PRESETS, presetsToJson(presets)).apply()
    }

    private fun presetsToJson(presets: List<ReminderPreset>): String {
        val array = JSONArray()
        for (preset in presets) {
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("durationMs", preset.durationMs)
                    .put("chipLabel", preset.chipLabel)
                    .put("alarmLabel", preset.alarmLabel)
            )
        }
        return array.toString()
    }

    private fun loadRawLocked(context: Context): List<ReminderItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonStr)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", -1)
                    val triggerAt = obj.optLong("triggerAtMillis", -1L)
                    val label = obj.optString("label", "")
                    val createdAt = obj.optLong("createdAtMillis", 0L)
                    if (id > 0 && triggerAt > 0L) {
                        add(ReminderItem(id, triggerAt, label, createdAt))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLocked(context: Context, items: List<ReminderItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_REMINDERS, toJson(items)).apply()
    }

    private fun toJson(items: List<ReminderItem>): String {
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject()
                .put("id", item.id)
                .put("triggerAtMillis", item.triggerAtMillis)
                .put("label", item.label)
                .put("createdAtMillis", item.createdAtMillis)
            array.put(obj)
        }
        return array.toString()
    }
}
