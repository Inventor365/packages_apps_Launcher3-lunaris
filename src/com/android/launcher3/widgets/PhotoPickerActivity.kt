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

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.Switch
import android.widget.Toast

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

import com.android.launcher3.R
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR

import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PhotoPickerActivity : AppCompatActivity() {

    private lateinit var switchGrayscale: Switch

    /**
     * Uses the system photo picker instead of an implicit [android.content.Intent.ACTION_PICK].
     * The launcher itself declares an ACTION_PICK handler, so the implicit intent showed the
     * launcher twice in the chooser.
     */
    private val pickPhoto =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                savePhoto(uri)
            } else {
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_picker)
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

        switchGrayscale = findViewById(R.id.switchGrayscale) ?: return
        val pickPhotoButton: Button? = findViewById(R.id.btnPickPhoto)

        val isGrayscale = Settings.System.getIntForUser(
            contentResolver,
            "home_photo_widget_grayscale",
            0,
            UserHandle.USER_CURRENT
        ) == 1
        switchGrayscale.isChecked = isGrayscale

        switchGrayscale.setOnCheckedChangeListener { _, isChecked ->
            val resolver: ContentResolver = applicationContext.contentResolver
            Settings.System.putIntForUser(
                resolver,
                "home_photo_widget_grayscale",
                if (isChecked) 1 else 0,
                UserHandle.USER_CURRENT
            )
            val appContext = applicationContext
            UI_HELPER_EXECUTOR.execute { PhotoWidgetProvider.refresh(appContext) }
        }

        pickPhotoButton?.setOnClickListener {
            pickPhoto.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    private fun savePhoto(photoUri: Uri) {
        val appContext = applicationContext
        val grayscale = switchGrayscale.isChecked
        UI_HELPER_EXECUTOR.execute {
            val savedImagePath = saveImageToInternalStorage(appContext, photoUri)
            if (savedImagePath != null) {
                val resolver: ContentResolver = appContext.contentResolver
                Settings.System.putStringForUser(
                    resolver, "home_photo_widget_uri", savedImagePath, UserHandle.USER_CURRENT
                )
                Settings.System.putIntForUser(
                    resolver,
                    "home_photo_widget_grayscale",
                    if (grayscale) 1 else 0,
                    UserHandle.USER_CURRENT
                )
                PhotoWidgetProvider.refresh(appContext)
            }
            MAIN_EXECUTOR.execute {
                Toast.makeText(
                    appContext,
                    if (savedImagePath != null) R.string.photo_widget_selected
                    else R.string.photo_widget_save_failed,
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }

    private fun saveImageToInternalStorage(context: Context, imgUri: Uri): String? {
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, imgUri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val longest = maxOf(width, height)
                if (longest > MAX_SAVED_SIZE) {
                    val scale = MAX_SAVED_SIZE.toFloat() / longest
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
            val directory = File(context.getExternalFilesDir(null), "risingOS/$FEATURE_PATH")
            if (!directory.exists() && !directory.mkdirs()) {
                return null
            }
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(directory, "${FILE_PREFIX}_$timeStamp.webp")
            FileOutputStream(file).use { outputStream ->
                if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 95, outputStream)) {
                    return null
                }
            }
            directory.listFiles { _, name -> name.startsWith(FILE_PREFIX) }
                ?.filter { it != file }
                ?.forEach { it.delete() }
            file.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save widget photo", e)
            null
        }
    }

    companion object {
        private const val TAG = "PhotoPickerActivity"
        private const val FEATURE_PATH = "home_widget"
        private const val FILE_PREFIX = "HOME_WIDGET_PHOTO"
        private const val MAX_SAVED_SIZE = 1080
    }
}
