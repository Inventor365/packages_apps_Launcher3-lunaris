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

import java.util.Calendar
import java.util.Locale

data class ParsedReminder(
    val triggerAtMillis: Long,
    val label: String,
    val isRelative: Boolean,
)

data class ParsedPreset(
    val durationMs: Long,
    val chipLabel: String,
    val alarmLabel: String,
)

/**
 * Parses natural-language alarm/reminder strings such as:
 * - "11:45 lunch"
 * - "14:30 meeting"
 * - "7:30am gym"
 * - "8pm dinner"
 * - "in 10m tea"
 * - "1h 30m standup"
 * - "5s" / "30s"
 */
object ReminderParser {

    private const val MAX_DURATION_MS = 30L * 24L * 60L * 60L * 1000L
    private const val MAX_PRESET_DURATION_MS = 24L * 60L * 60L * 1000L

    private val DURATION_TOKEN_REGEX = Regex(
        """^(\d+)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m|seconds?|secs?|sec|s)(?=$|\s|\d)""",
        RegexOption.IGNORE_CASE,
    )

    private val CLOCK_COLON_REGEX = Regex(
        """^(?:at\s+)?(\d{1,2}):(\d{2})(?:\s*(am|pm))?(?=$|\s)(.*)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val CLOCK_MERIDIEM_ONLY_REGEX = Regex(
        """^(?:at\s+)?(\d{1,2})\s*(am|pm)(?=$|\s)(.*)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    fun parse(
        rawInput: String,
        defaultLabel: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): ParsedReminder? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val parsed = parseRelative(trimmed, nowMillis) ?: parseClockTime(trimmed, nowMillis)
            ?: return null
        return if (parsed.label.isEmpty()) parsed.copy(label = defaultLabel) else parsed
    }

    fun parsePreset(rawInput: String, timerLabel: (String) -> String): ParsedPreset? {
        var remaining = rawInput.trim().trimStart('+').trimStart()
        if (remaining.lowercase(Locale.US).startsWith("in ")) {
            remaining = remaining.substring(3).trimStart()
        }
        val (durationMs, rest) = parseDurationTokens(remaining, MAX_PRESET_DURATION_MS) ?: return null
        val shortDuration = ReminderPreset.formatDurationShort(durationMs)
        val cleaned = rest.trim().trimStart('-', ':', '•').trim()
            .removePrefix("(").removeSuffix(")").trim()
        val chipLabel = if (cleaned.isNotEmpty()) "+$shortDuration ($cleaned)" else "+$shortDuration"
        val alarmLabel = if (cleaned.isNotEmpty()) cleaned else timerLabel(shortDuration)
        return ParsedPreset(
            durationMs = durationMs,
            chipLabel = chipLabel,
            alarmLabel = alarmLabel,
        )
    }

    private fun parseRelative(input: String, nowMillis: Long): ParsedReminder? {
        var remaining = input
        val hadInPrefix = remaining.lowercase(Locale.US).startsWith("in ")
        if (hadInPrefix) {
            remaining = remaining.substring(3).trimStart()
        }

        val (totalMillis, rest) = parseDurationTokens(remaining, MAX_DURATION_MS) ?: return null
        val label = sanitizeLabel(rest)
        return ParsedReminder(
            triggerAtMillis = nowMillis + totalMillis,
            label = label,
            isRelative = true,
        )
    }

    private fun parseDurationTokens(input: String, maxDurationMs: Long): Pair<Long, String>? {
        var remaining = input
        var totalMillis = 0L
        var matchedAny = false

        while (remaining.isNotEmpty()) {
            val match = DURATION_TOKEN_REGEX.find(remaining) ?: break
            val value = match.groupValues[1].toLongOrNull() ?: return null
            val unit = match.groupValues[2].lowercase(Locale.US)
            val multiplier = when {
                unit.startsWith("h") -> 3_600_000L
                unit.startsWith("m") -> 60_000L
                unit.startsWith("s") -> 1_000L
                else -> return null
            }
            if (value <= 0L || value > Long.MAX_VALUE / multiplier) return null
            val addMs = value * multiplier
            if (totalMillis > maxDurationMs - addMs) return null
            totalMillis += addMs
            matchedAny = true
            remaining = remaining.substring(match.range.last + 1).trimStart()
        }

        if (!matchedAny || totalMillis <= 0L) return null
        return totalMillis to remaining
    }

    private fun parseClockTime(input: String, nowMillis: Long): ParsedReminder? {
        CLOCK_COLON_REGEX.matchEntire(input)?.let { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return null
            val minute = m.groupValues[2].toIntOrNull() ?: return null
            val meridiem = m.groupValues[3].lowercase(Locale.US)
            val rest = m.groupValues[4]
            return buildClockReminder(rawHour, minute, meridiem, rest, nowMillis)
        }

        CLOCK_MERIDIEM_ONLY_REGEX.matchEntire(input)?.let { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return null
            val meridiem = m.groupValues[2].lowercase(Locale.US)
            val rest = m.groupValues[3]
            return buildClockReminder(rawHour, 0, meridiem, rest, nowMillis)
        }

        return null
    }

    private fun buildClockReminder(
        rawHour: Int,
        minute: Int,
        meridiem: String,
        rest: String,
        nowMillis: Long,
    ): ParsedReminder? {
        if (minute !in 0..59) return null
        val hour24 = when (meridiem) {
            "am" -> {
                if (rawHour !in 1..12) return null
                if (rawHour == 12) 0 else rawHour
            }
            "pm" -> {
                if (rawHour !in 1..12) return null
                if (rawHour == 12) 12 else rawHour + 12
            }
            else -> {
                if (rawHour !in 0..23) return null
                rawHour
            }
        }

        val target = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        return ParsedReminder(
            triggerAtMillis = target.timeInMillis,
            label = sanitizeLabel(rest),
            isRelative = false,
        )
    }

    private fun sanitizeLabel(raw: String): String {
        val cleaned = raw.trim().trimStart('-', ':', '•').trim()
        return cleaned
    }
}
