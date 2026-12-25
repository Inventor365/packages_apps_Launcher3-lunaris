/*
 * Copyright (C) 2023-2025 the risingOS Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.RemoteViews

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes

import com.android.launcher3.DeviceProfile
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.widget.util.WidgetSizes
import kotlin.math.min

/**
 * Shape used by the Rising widgets.
 *
 * Each widget keeps its own shape so changing one tile does not touch the others. A global
 * default is used when a widget has not been configured yet (or when the configure activity
 * was started without a valid app widget id).
 */
object WidgetShapes {

    const val ROUNDED = "rounded"
    const val SQUIRCLE = "squircle"
    const val CIRCLE = "circle"
    const val SQUARE = "square"
    const val HEART = "heart"

    val all = listOf(ROUNDED, SQUIRCLE, CIRCLE, SQUARE, HEART)

    private const val PREFS = "rising_widgets"
    private const val DEFAULT_KEY = "tile_shape"
    private const val KEY_PREFIX = "tile_shape_"
    private const val SINGLE_CELL_TOLERANCE = 1.15f
    private const val FALLBACK_SINGLE_CELL_MAX_WIDTH_DP = 115f
    private const val FALLBACK_SINGLE_CELL_MAX_HEIGHT_DP = 130f

    data class TileSize(
        val isSingleCell: Boolean,
        val sideDp: Float?,
        val hasExplicitSize: Boolean,
    )

    private fun key(appWidgetId: Int) = KEY_PREFIX + appWidgetId

    fun getShape(context: Context, appWidgetId: Int): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            prefs.getString(key(appWidgetId), null)?.let { return it }
        }
        return prefs.getString(DEFAULT_KEY, ROUNDED) ?: ROUNDED
    }

    fun getStoredShape(context: Context, appWidgetId: Int): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) DEFAULT_KEY
            else key(appWidgetId),
            null
        )
    }

    fun restoreShape(context: Context, appWidgetId: Int, shape: String?) {
        if (shape != null) {
            setShape(context, appWidgetId, shape)
            return
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(
                if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) DEFAULT_KEY
                else key(appWidgetId)
            )
            .apply()
    }

    fun setShape(context: Context, appWidgetId: Int, shape: String) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            editor.putString(DEFAULT_KEY, shape)
        } else {
            editor.putString(key(appWidgetId), shape)
        }
        editor.apply()
    }

    fun clearShape(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(key(appWidgetId))
            .apply()
    }

    fun isGlassEnabled(context: Context): Boolean = LauncherPrefs.WIDGET_BLUR.get(context)

    @ColorRes
    fun getIconColor(context: Context, active: Boolean): Int {
        return when {
            isGlassEnabled(context) ->
                if (active) android.R.color.white else R.color.widget_glass_icon_inactive_color
            active -> R.color.battery_device_secondary_color
            else -> R.color.battery_device_primary_color
        }
    }

    @DrawableRes
    fun getBackground(shape: String, active: Boolean): Int {
        return when (shape) {
            SQUIRCLE -> if (active) R.drawable.widget_tile_squircle_on
                else R.drawable.widget_tile_squircle_off
            CIRCLE -> if (active) R.drawable.widget_tile_circle_on
                else R.drawable.widget_tile_circle_off
            SQUARE -> if (active) R.drawable.widget_tile_square_on
                else R.drawable.widget_tile_square_off
            HEART -> if (active) R.drawable.widget_tile_heart_on
                else R.drawable.widget_tile_heart_off
            else -> if (active) R.drawable.widget_tile_rounded_on
                else R.drawable.widget_tile_rounded_off
        }
    }

    fun buildResponsiveViews(
        context: Context,
        options: Bundle?,
        builder: (TileSize) -> RemoteViews,
    ): RemoteViews {
        val density = context.resources.displayMetrics.density
        val profiles = runCatching {
            InvariantDeviceProfile.INSTANCE.get(context).supportedProfiles
        }.getOrNull().orEmpty()
        val sizes = options?.getParcelableArrayList(
            AppWidgetManager.OPTION_APPWIDGET_SIZES,
            SizeF::class.java
        )
        if (!sizes.isNullOrEmpty()) {
            var firstTileSize: TileSize? = null
            var allSame = true
            val resolved = ArrayList<Pair<SizeF, TileSize>>(sizes.size)
            for (i in sizes.indices) {
                val size = sizes[i]
                if (size.width <= 0f || size.height <= 0f) continue
                val tileSize = resolveTileSize(profiles, density, size.width, size.height)
                if (firstTileSize == null) {
                    firstTileSize = tileSize
                } else if (tileSize != firstTileSize) {
                    allSame = false
                }
                resolved.add(size to tileSize)
            }
            if (resolved.isNotEmpty()) {
                if (allSame) {
                    return builder(resolved[0].second)
                }
                val map = LinkedHashMap<SizeF, RemoteViews>(resolved.size)
                for (i in resolved.indices) {
                    val (size, tileSize) = resolved[i]
                    map[size] = builder(tileSize)
                }
                return RemoteViews(map)
            }
        }
        val currentSize = resolveCurrentSizeDp(context, options)
        val tileSize = if (currentSize != null) {
            resolveTileSize(profiles, density, currentSize.width, currentSize.height)
        } else {
            TileSize(isSingleCell = false, sideDp = null, hasExplicitSize = false)
        }
        return builder(tileSize)
    }

    fun applyTileBounds(remoteViews: RemoteViews, tileSize: TileSize) {
        if (!tileSize.hasExplicitSize) return
        val sideDp = tileSize.sideDp
        if (sideDp != null && sideDp > 0f) {
            remoteViews.setViewLayoutWidth(
                android.R.id.background, sideDp, TypedValue.COMPLEX_UNIT_DIP
            )
            remoteViews.setViewLayoutHeight(
                android.R.id.background, sideDp, TypedValue.COMPLEX_UNIT_DIP
            )
        } else {
            remoteViews.setViewLayoutWidth(
                android.R.id.background,
                ViewGroup.LayoutParams.MATCH_PARENT.toFloat(),
                TypedValue.COMPLEX_UNIT_PX
            )
            remoteViews.setViewLayoutHeight(
                android.R.id.background,
                ViewGroup.LayoutParams.MATCH_PARENT.toFloat(),
                TypedValue.COMPLEX_UNIT_PX
            )
        }
    }

    private fun resolveTileSize(
        profiles: List<DeviceProfile>,
        density: Float,
        widthDp: Float,
        heightDp: Float,
    ): TileSize {
        val singleCell = isSingleCell(profiles, density, widthDp, heightDp)
        val sideDp = if (singleCell) min(widthDp, heightDp).coerceAtLeast(1f) else null
        return TileSize(isSingleCell = singleCell, sideDp = sideDp, hasExplicitSize = true)
    }

    private fun resolveCurrentSizeDp(context: Context, options: Bundle?): SizeF? {
        if (options == null) return null
        val isLandscape =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        val width = if (isLandscape) {
            if (maxWidth > 0) maxWidth else minWidth
        } else {
            if (minWidth > 0) minWidth else maxWidth
        }
        val height = if (isLandscape) {
            if (minHeight > 0) minHeight else maxHeight
        } else {
            if (maxHeight > 0) maxHeight else minHeight
        }
        return if (width > 0 && height > 0) SizeF(width.toFloat(), height.toFloat()) else null
    }

    private fun isSingleCell(
        profiles: List<DeviceProfile>,
        density: Float,
        widthDp: Float,
        heightDp: Float,
    ): Boolean {
        if (widthDp <= 0f || heightDp <= 0f) return false
        if (density > 0f && profiles.isNotEmpty()) {
            val isLandscapeSize = widthDp > heightDp
            var hasOrientationMatch = false
            for (i in profiles.indices) {
                val dp = profiles[i]
                if (dp.deviceProperties.isLandscape != isLandscapeSize) continue
                hasOrientationMatch = true
                if (matchesSingleCell(dp, density, widthDp, heightDp)) return true
            }
            if (hasOrientationMatch) return false
            for (i in profiles.indices) {
                if (matchesSingleCell(profiles[i], density, widthDp, heightDp)) return true
            }
            return false
        }
        return widthDp <= FALLBACK_SINGLE_CELL_MAX_WIDTH_DP &&
            heightDp <= FALLBACK_SINGLE_CELL_MAX_HEIGHT_DP
    }

    private fun matchesSingleCell(
        dp: DeviceProfile,
        density: Float,
        widthDp: Float,
        heightDp: Float,
    ): Boolean {
        val oneCell = WidgetSizes.getWidgetSizePx(dp, 1, 1)
        val oneW = oneCell.width / density
        val oneH = oneCell.height / density
        return oneW > 0f && oneH > 0f &&
            widthDp <= oneW * SINGLE_CELL_TOLERANCE &&
            heightDp <= oneH * SINGLE_CELL_TOLERANCE
    }
}
