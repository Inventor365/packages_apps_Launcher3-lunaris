/*
 * Copyright (C) 2025-2026 AxionOS Project
 * Copyright (C) 2026 Lunaris AOSP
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
package com.android.launcher3.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

object WidgetPhotoStore {

    const val MAX_PHOTOS = 10

    private const val TAG = "WidgetPhotoStore"
    private const val PREFS = "widget_photos"
    private const val KEY_GRAYSCALE = "grayscale_"
    private const val DIRECTORY = "widget_photos"
    private const val TEMP_SUFFIX = ".tmp"
    private const val MAX_SAVED_SIZE = 1080
    private const val LEGACY_PATH = "home_photo_widget_uri"
    private const val LEGACY_GRAYSCALE = "home_photo_widget_grayscale"
    private val ROTATION_MS = TimeUnit.MINUTES.toMillis(30)

    fun getCurrentPhoto(context: Context, appWidgetId: Int): String? {
        val photos = getPhotos(context, appWidgetId)
        if (photos.isEmpty()) {
            return Settings.System.getStringForUser(
                context.contentResolver,
                LEGACY_PATH,
                UserHandle.USER_CURRENT,
            )
        }
        val index = (System.currentTimeMillis() / ROTATION_MS % photos.size).toInt()
        return photos[index].absolutePath
    }

    fun isGrayscale(context: Context, appWidgetId: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = KEY_GRAYSCALE + appWidgetId
        if (prefs.contains(key)) return prefs.getBoolean(key, false)
        return Settings.System.getIntForUser(
            context.contentResolver,
            LEGACY_GRAYSCALE,
            0,
            UserHandle.USER_CURRENT,
        ) == 1
    }

    fun setGrayscale(context: Context, appWidgetId: Int, grayscale: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_GRAYSCALE + appWidgetId, grayscale)
            .apply()
    }

    fun savePhotos(context: Context, appWidgetId: Int, uris: List<Uri>): Boolean {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return false
        val directory = getDirectory(context, appWidgetId)
        if (!directory.isDirectory && !directory.mkdirs()) return false
        val previous = getPhotos(context, appWidgetId)
        val stamp = System.currentTimeMillis()
        val saved =
            uris.take(MAX_PHOTOS).mapIndexedNotNull { index, uri ->
                savePhoto(context, uri, File(directory, "${stamp}_$index.webp"))
            }
        if (saved.isEmpty()) return false
        previous.forEach { it.delete() }
        return true
    }

    fun clear(context: Context, appWidgetId: Int) {
        getDirectory(context, appWidgetId).deleteRecursively()
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_GRAYSCALE + appWidgetId)
            .apply()
    }

    private fun getDirectory(context: Context, appWidgetId: Int) =
        File(File(context.filesDir, DIRECTORY), appWidgetId.toString())

    private fun getPhotos(context: Context, appWidgetId: Int): List<File> =
        getDirectory(context, appWidgetId)
            .listFiles { file -> !file.name.endsWith(TEMP_SUFFIX) }
            ?.sortedBy { it.name }
            .orEmpty()

    private fun savePhoto(context: Context, uri: Uri, target: File): File? {
        val temp = File(target.path + TEMP_SUFFIX)
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val bitmap =
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > MAX_SAVED_SIZE) {
                        val scale = MAX_SAVED_SIZE.toFloat() / longest
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            val written =
                FileOutputStream(temp).use {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 95, it)
                }
            if (written && temp.renameTo(target)) return target
        } catch (e: IOException) {
            Log.w(TAG, "Failed to save widget photo", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to save widget photo", e)
        }
        temp.delete()
        return null
    }
}
