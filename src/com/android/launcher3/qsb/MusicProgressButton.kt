/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.qsb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.AttributeSet
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import com.android.launcher3.R
import kotlin.math.min

class MusicProgressButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ImageView(context, attrs) {

    private val ringWidth = resources.getDimension(R.dimen.music_panel_ring_width)
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = ringPaint()
    private val progressPaint = ringPaint().apply { strokeCap = Paint.Cap.ROUND }

    private var state: PlaybackState? = null
    private var durationMs = 0L
    private var playing = false
    private val tick = Runnable { invalidate() }

    private fun ringPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidth
    }

    fun setColors(disc: Int, icon: Int) {
        discPaint.color = disc
        trackPaint.color = ColorUtils.setAlphaComponent(icon, 0x33)
        invalidate()
    }

    fun setAccentColor(color: Int) {
        progressPaint.color = color
        invalidate()
    }

    fun setPlayback(state: PlaybackState?, durationMs: Long, playing: Boolean) {
        this.state = state
        this.durationMs = durationMs
        this.playing = playing
        invalidate()
    }

    private fun fraction(): Float {
        val state = state ?: return 0f
        if (durationMs <= 0L || state.position < 0L) return 0f
        val elapsed = if (playing && state.lastPositionUpdateTime > 0L) {
            (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed
        } else {
            0f
        }
        return ((state.position + elapsed) / durationMs).coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy)
        val ring = radius - ringWidth / 2f
        canvas.drawCircle(cx, cy, radius, discPaint)
        canvas.drawCircle(cx, cy, ring, trackPaint)
        val fraction = fraction()
        if (fraction > 0f) {
            canvas.drawArc(
                cx - ring, cy - ring, cx + ring, cy + ring, -90f, 360f * fraction, false,
                progressPaint,
            )
        }
        super.onDraw(canvas)
        removeCallbacks(tick)
        if (playing && durationMs > 0L && fraction < 1f) postDelayed(tick, TICK_MS)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
