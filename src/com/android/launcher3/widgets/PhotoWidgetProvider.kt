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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews

import com.android.launcher3.R

import java.io.File

class PhotoWidgetProvider : BaseWidgetProvider() {

    companion object {
        const val ACTION_SELECT_PHOTO = "com.android.launcher3.action.SELECT_PHOTO"
        const val MAX_IMAGE_SIZE = 500

        private const val MAX_CACHED_BITMAPS = 4
        private val cachedBitmaps = LruCache<String, Bitmap>(MAX_CACHED_BITMAPS)

        fun refresh(context: Context) {
            PhotoWidgetProvider().onWidgetUpdate(context)
        }

        @Synchronized
        private fun loadBitmap(path: String?, grayscale: Boolean): Bitmap? {
            if (path.isNullOrEmpty()) return null
            val file = File(path)
            if (!file.isFile) return null
            val key = "$path|${file.lastModified()}|${file.length()}|$grayscale"
            cachedBitmaps.get(key)?.let { return it }
            val bitmap = decodeSampled(path)
                ?.let { scaleBitmap(it) }
                ?.let { if (grayscale) applyGrayscale(it) else it }
            if (bitmap != null) cachedBitmaps.put(key, bitmap)
            return bitmap
        }

        private fun decodeSampled(path: String): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= MAX_IMAGE_SIZE &&
                bounds.outHeight / (sampleSize * 2) >= MAX_IMAGE_SIZE
            ) {
                sampleSize *= 2
            }
            return BitmapFactory.decodeFile(
                path, BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
        }

        private fun applyGrayscale(bitmap: Bitmap): Bitmap {
            val grayscaleBitmap =
                Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            Canvas(grayscaleBitmap).drawBitmap(bitmap, 0f, 0f, paint)
            return grayscaleBitmap
        }

        private fun scaleBitmap(bitmap: Bitmap): Bitmap {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= MAX_IMAGE_SIZE && height <= MAX_IMAGE_SIZE) return bitmap
            val scale = MAX_IMAGE_SIZE.toFloat() / maxOf(width, height)
            return Bitmap.createScaledBitmap(
                bitmap,
                (width * scale).toInt().coerceAtLeast(1),
                (height * scale).toInt().coerceAtLeast(1),
                true
            )
        }
    }

    override fun getLayoutId(): Int = R.layout.widget_photo

    override fun onWidgetUpdate(context: Context) {
        update(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val bitmap = loadConfiguredBitmap(context, appWidgetId)
        val pendingIntent = createPickerIntent(context, appWidgetId)
        updateSingleWidget(context, appWidgetManager, appWidgetId, newOptions, bitmap, pendingIntent)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach {
            WidgetShapes.clearShape(context, it)
            WidgetPhotoStore.clear(context, it)
        }
    }

    private fun createPickerIntent(context: Context, appWidgetId: Int): PendingIntent {
        val intent = Intent(context, PhotoPickerActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        return PendingIntent.getActivity(
            context, appWidgetId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun loadConfiguredBitmap(context: Context, appWidgetId: Int): Bitmap? {
        return loadBitmap(
            WidgetPhotoStore.getCurrentPhoto(context, appWidgetId),
            WidgetPhotoStore.isGrayscale(context, appWidgetId),
        )
    }

    private fun update(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
        val appWidgetIds = appWidgetManager.getAppWidgetIds(
            ComponentName(context, PhotoWidgetProvider::class.java)
        )
        if (appWidgetIds.isEmpty()) return
        appWidgetIds.forEach { appWidgetId ->
            val bitmap = loadConfiguredBitmap(context, appWidgetId)
            val pendingIntent = createPickerIntent(context, appWidgetId)
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            updateSingleWidget(context, appWidgetManager, appWidgetId, options, bitmap, pendingIntent)
        }
    }

    private fun updateSingleWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        options: Bundle?,
        bitmap: Bitmap?,
        pendingIntent: PendingIntent,
    ) {
        val shape = WidgetShapes.getShape(context, appWidgetId)
        val backgroundRes = WidgetShapes.getBackground(shape, false)
        // The heart is a non-convex path, so the framework cannot clip the photo to it.
        // Inset the photo instead so the heart stays visible around it.
        val heartInset = if (shape == WidgetShapes.HEART) {
            (8 * context.resources.displayMetrics.density).toInt()
        } else {
            0
        }
        val remoteViews = WidgetShapes.buildResponsiveViews(context, options) { tileSize ->
            RemoteViews(context.packageName, getLayoutId()).apply {
                WidgetShapes.applyTileBounds(this, tileSize)
                // The shape lives on the view carrying android.R.id.background so the launcher
                // clips the widget to the selected outline.
                setInt(android.R.id.background, "setBackgroundResource", backgroundRes)
                setViewPadding(
                    R.id.widget_image, heartInset, heartInset, heartInset, heartInset
                )
                if (bitmap != null) {
                    setImageViewBitmap(R.id.widget_image, bitmap)
                    setViewVisibility(R.id.widget_image, View.VISIBLE)
                    setViewVisibility(R.id.widget_add_photo_text, View.GONE)
                    setViewVisibility(R.id.widget_add_photo_icon, View.GONE)
                } else if (tileSize.isSingleCell) {
                    setViewVisibility(R.id.widget_image, View.GONE)
                    setViewVisibility(R.id.widget_add_photo_text, View.GONE)
                    setViewVisibility(R.id.widget_add_photo_icon, View.VISIBLE)
                } else {
                    setViewVisibility(R.id.widget_image, View.GONE)
                    setViewVisibility(R.id.widget_add_photo_text, View.VISIBLE)
                    setViewVisibility(R.id.widget_add_photo_icon, View.GONE)
                }
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
        }
        appWidgetManager.updateAppWidget(appWidgetId, remoteViews)
    }
}
