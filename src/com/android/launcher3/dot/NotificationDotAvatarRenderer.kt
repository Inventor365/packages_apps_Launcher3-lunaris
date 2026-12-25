/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

package com.android.launcher3.dot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.android.launcher3.icons.DotRenderer
import com.android.launcher3.icons.ShadowGenerator
import com.android.systemui.shared.Flags.notificationDotContrastBorder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object NotificationDotAvatarRenderer {

    private const val AVATAR_RADIUS_RATIO = 0.17f

    private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val avatarMatrix = Matrix()
    private val clipBounds = Rect()

    private var shadowSizePrimary = -1
    private var shadowBitmapPrimary: Bitmap? = null
    private var shadowSizeSecondary = -1
    private var shadowBitmapSecondary: Bitmap? = null

    @JvmStatic
    fun draw(
        canvas: Canvas,
        params: DotRenderer.DrawParams?,
        avatar: NotificationDotAvatarCache.Avatar?,
    ) {
        if (params == null || avatar == null || params.scale <= 0f) return
        val bmp = avatar.bitmap
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return

        val iconBounds = params.iconBounds
        val dotPosition = params.getDotPosition()
        val dotCenterX = iconBounds.left + iconBounds.width() * dotPosition.x
        val dotCenterY = iconBounds.top + iconBounds.height() * dotPosition.y

        val radius = max(1f, iconBounds.width() * AVATAR_RADIUS_RATIO)
        val diameter = max(1, (radius * 2f).roundToInt())
        val shadowBitmap = getShadowBitmap(diameter)
        val shadowHalf = shadowBitmap.width * 0.5f

        canvas.getClipBounds(clipBounds)
        val offsetX = if (params.leftAlign) {
            max(0f, clipBounds.left - (dotCenterX - shadowHalf))
        } else {
            min(0f, clipBounds.right - (dotCenterX + shadowHalf))
        }
        val offsetY = max(0f, clipBounds.top - (dotCenterY - shadowHalf))

        avatarMatrix.setScale(radius * 2f / bmp.width, radius * 2f / bmp.height)
        avatarMatrix.postTranslate(-radius, -radius)
        avatar.shader.setLocalMatrix(avatarMatrix)
        avatarPaint.shader = avatar.shader

        canvas.save()
        canvas.translate(dotCenterX + offsetX, dotCenterY + offsetY)
        canvas.scale(params.scale, params.scale)
        canvas.drawBitmap(shadowBitmap, -shadowHalf, -shadowHalf, shadowPaint)
        canvas.drawCircle(0f, 0f, radius, avatarPaint)
        avatarPaint.shader = null
        canvas.restore()
    }

    private fun getShadowBitmap(diameter: Int): Bitmap {
        if (shadowSizePrimary == diameter) {
            shadowBitmapPrimary?.let { return it }
        }
        if (shadowSizeSecondary == diameter) {
            shadowBitmapSecondary?.let { return it }
        }
        val builder = ShadowGenerator.Builder(Color.TRANSPARENT)
        builder.ambientShadowAlpha = if (notificationDotContrastBorder()) 255 else 88
        val created = builder.setupBlurForSize(diameter).createPill(diameter, diameter)
        shadowSizeSecondary = shadowSizePrimary
        shadowBitmapSecondary = shadowBitmapPrimary
        shadowSizePrimary = diameter
        shadowBitmapPrimary = created
        return created
    }
}
