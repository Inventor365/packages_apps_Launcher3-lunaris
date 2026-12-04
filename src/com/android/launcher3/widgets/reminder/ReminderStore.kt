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
import org.json.JSONArray
import org.json.JSONObject

/** Thread-safe SharedPreferences-backed storage for queued Quick Alarms. */
object ReminderStore {

    private const val PREFS_NAME = "quick_alarm_widget_prefs"
    private const val KEY_REMINDERS = "reminders_json"
    private const val KEY_NEXT_ID = "next_id"
    private const val INITIAL_ID = 1000
    private const val MAX_ID = 900_000
    private const val EXPIRED_GRACE_MS = 60_000L

    private val lock = Any()

    fun getAll(context: Context): List<ReminderItem> = synchronized(lock) {
        val now = System.currentTimeMillis()
        val raw = loadRawLocked(context)
        val active = raw
            .filter { it.triggerAtMillis > now - EXPIRED_GRACE_MS }
            .sortedBy { it.triggerAtMillis }
        if (active.size != raw.size) {
            saveLocked(context, active)
        }
        active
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
                .filter { it.triggerAtMillis > now - EXPIRED_GRACE_MS } + item)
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
