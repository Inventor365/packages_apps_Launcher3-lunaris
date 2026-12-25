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
package com.android.launcher3.widgets.cards

import android.Manifest
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import com.android.launcher3.R

class PedometerConfigActivity : CardConfigActivity(PedometerWidgetProvider()) {

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            applyConfig()
            finish()
        }

    override fun onCreateConfig(savedInstanceState: Bundle?) {
        setContentView(R.layout.activity_card_pedometer)
        val goalField = findViewById<EditText>(R.id.config_goal)
        if (savedInstanceState == null) {
            goalField.setText(PedometerWidgetProvider.getGoal(this, appWidgetId).toString())
        }
        findViewById<Button>(R.id.btn_cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_apply).setOnClickListener {
            val goal =
                goalField.text.toString().toIntOrNull()?.takeIf { it > 0 }
                    ?: PedometerWidgetProvider.DEFAULT_GOAL
            PedometerWidgetProvider.setGoal(this, appWidgetId, goal)
            if (StepTracker.hasSensor(this) && !StepTracker.hasPermission(this)) {
                requestPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            } else {
                applyConfig()
                finish()
            }
        }
    }
}
