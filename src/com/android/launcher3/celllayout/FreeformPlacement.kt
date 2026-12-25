/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.celllayout

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class FreeformPlacement
@JvmOverloads
constructor(
    val centerX: Float,
    val centerY: Float,
    val width: Float = 0f,
    val height: Float = 0f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
) {
    fun hasSize(): Boolean = width > 0f && height > 0f

    fun hasSameSize(other: FreeformPlacement): Boolean =
        width == other.width && height == other.height && scale == other.scale

    fun withCenter(x: Float, y: Float) = copy(centerX = x, centerY = y)

    fun withSize(w: Float, h: Float) = copy(width = w, height = h)

    fun withScale(value: Float) = copy(scale = value.coerceIn(MIN_SCALE, MAX_SCALE))

    fun withRotation(degrees: Float) = copy(rotation = normalizeRotation(degrees))

    fun boundingWidth(w: Float, h: Float): Float = boundingExtent(w, h)

    fun boundingHeight(w: Float, h: Float): Float = boundingExtent(h, w)

    private fun boundingExtent(along: Float, across: Float): Float {
        if (rotation == 0f) return along
        val radians = Math.toRadians(rotation.toDouble())
        return (along * abs(cos(radians)) + across * abs(sin(radians))).toFloat()
    }

    fun serialize(): String =
        listOfNotNull(centerX, centerY, width, height, scale, rotation.takeIf { it != 0f })
            .joinToString(SEPARATOR)

    companion object {
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 4f
        private const val SEPARATOR = ","
        private const val FIELD_COUNT = 5
        private const val ROTATED_FIELD_COUNT = 6

        @JvmStatic
        fun normalizeRotation(degrees: Float): Float {
            val value = degrees % 360f
            return when {
                value > 180f -> value - 360f
                value <= -180f -> value + 360f
                value == 0f -> 0f
                else -> value
            }
        }

        @JvmStatic
        fun parse(value: String?): FreeformPlacement? {
            if (value.isNullOrEmpty()) return null
            val fields = value.split(SEPARATOR).map { it.toFloatOrNull() ?: return null }
            if (fields.size != FIELD_COUNT && fields.size != ROTATED_FIELD_COUNT) return null
            if (fields.any { !it.isFinite() }) return null
            return FreeformPlacement(
                centerX = fields[0].coerceIn(0f, 1f),
                centerY = fields[1].coerceIn(0f, 1f),
                width = fields[2].coerceIn(0f, 1f),
                height = fields[3].coerceIn(0f, 1f),
                scale = fields[4].coerceIn(MIN_SCALE, MAX_SCALE),
                rotation = normalizeRotation(fields.getOrElse(5) { 0f }),
            )
        }
    }
}
