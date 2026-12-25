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
import android.net.Uri
import android.os.Bundle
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

class PhotoPickerActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var switchGrayscale: Switch

    /**
     * Uses the system photo picker instead of an implicit [android.content.Intent.ACTION_PICK].
     * The launcher itself declares an ACTION_PICK handler, so the implicit intent showed the
     * launcher twice in the chooser.
     */
    private val pickPhoto =
        registerForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(WidgetPhotoStore.MAX_PHOTOS)
        ) { uris ->
            if (uris.isNotEmpty()) {
                savePhotos(uris)
            } else {
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContentView(R.layout.activity_photo_picker)
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

        switchGrayscale = findViewById(R.id.switchGrayscale) ?: return
        val pickPhotoButton: Button? = findViewById(R.id.btnPickPhoto)

        switchGrayscale.isChecked = WidgetPhotoStore.isGrayscale(this, appWidgetId)

        switchGrayscale.setOnCheckedChangeListener { _, isChecked ->
            val appContext = applicationContext
            WidgetPhotoStore.setGrayscale(appContext, appWidgetId, isChecked)
            UI_HELPER_EXECUTOR.execute { PhotoWidgetProvider.refresh(appContext) }
        }

        pickPhotoButton?.setOnClickListener {
            pickPhoto.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    private fun savePhotos(uris: List<Uri>) {
        val appContext = applicationContext
        val id = appWidgetId
        UI_HELPER_EXECUTOR.execute {
            val saved = WidgetPhotoStore.savePhotos(appContext, id, uris)
            if (saved) PhotoWidgetProvider.refresh(appContext)
            MAIN_EXECUTOR.execute {
                Toast.makeText(
                    appContext,
                    if (saved) R.string.photo_widget_selected
                    else R.string.photo_widget_save_failed,
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }
}
