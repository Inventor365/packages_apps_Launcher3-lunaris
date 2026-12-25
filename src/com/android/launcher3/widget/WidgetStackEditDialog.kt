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
package com.android.launcher3.widget

import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.android.launcher3.BaseActivity
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WidgetStackInfo

/**
 * One UI-style bottom sheet for managing widgets inside a [WidgetStackView]:
 * reorder items, tap to jump to a widget, remove individual widgets, or add another.
 */
object WidgetStackEditDialog {

    @JvmStatic
    fun show(launcher: Launcher, stackView: WidgetStackView) {
        val stack = stackView.stackInfo ?: return
        if (stack.getWidgets().isEmpty()) return

        val dialog = Dialog(launcher)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.widget_stack_edit_dialog)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val sheetRoot = dialog.findViewById<View>(R.id.widget_stack_sheet_root)
        val baseBottomPadding = sheetRoot.paddingBottom
        sheetRoot.setOnApplyWindowInsetsListener { v, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(
                v.paddingLeft,
                v.paddingTop,
                v.paddingRight,
                baseBottomPadding + navBottom,
            )
            insets
        }

        val countText = dialog.findViewById<TextView>(R.id.widget_stack_edit_count)
        val addBtn = dialog.findViewById<TextView>(R.id.widget_stack_edit_add_btn)
        val horizontalBtn = dialog.findViewById<TextView>(R.id.widget_stack_dir_horizontal)
        val verticalBtn = dialog.findViewById<TextView>(R.id.widget_stack_dir_vertical)
        val listContainer = dialog.findViewById<LinearLayout>(R.id.widget_stack_edit_list)

        fun updateOrientationButtons() {
            val isVertical = stack.isVerticalSwipe
            val selectedBg = R.drawable.widget_stack_add_btn_bg
            val unselectedBg = R.drawable.widget_stack_row_bg
            val selectedText = ContextCompat.getColor(launcher, R.color.widget_stack_sheet_accent_text)
            val unselectedText =
                ContextCompat.getColor(launcher, R.color.widget_stack_sheet_text_primary)

            horizontalBtn.setBackgroundResource(if (!isVertical) selectedBg else unselectedBg)
            horizontalBtn.setTextColor(if (!isVertical) selectedText else unselectedText)
            verticalBtn.setBackgroundResource(if (isVertical) selectedBg else unselectedBg)
            verticalBtn.setTextColor(if (isVertical) selectedText else unselectedText)
        }

        horizontalBtn.setOnClickListener {
            stackView.setVerticalSwipe(false)
            updateOrientationButtons()
        }
        verticalBtn.setOnClickListener {
            stackView.setVerticalSwipe(true)
            updateOrientationButtons()
        }
        updateOrientationButtons()

        fun rebuildList() {
            val widgets = stack.getWidgets()
            if (widgets.isEmpty() || !stackView.isAttachedToWindow) {
                dialog.dismiss()
                return
            }

            countText.text =
                launcher.getString(R.string.widget_stack_count, widgets.size, WidgetStackInfo.MAX_STACK_SIZE)

            if (widgets.size < WidgetStackInfo.MAX_STACK_SIZE) {
                addBtn.visibility = View.VISIBLE
                addBtn.setOnClickListener {
                    dialog.dismiss()
                    launcher.startWidgetStackPicker(null, stack)
                }
            } else {
                addBtn.visibility = View.GONE
            }

            listContainer.removeAllViews()
            val inflater = LayoutInflater.from(launcher)
            val widgetHelper = WidgetManagerHelper(launcher)
            val pm = launcher.packageManager

            widgets.forEachIndexed { index, widgetInfo ->
                val row = inflater.inflate(R.layout.widget_stack_edit_item, listContainer, false)
                val isActive = index == stackView.currentPage
                row.setBackgroundResource(
                    if (isActive) R.drawable.widget_stack_row_active_bg
                    else R.drawable.widget_stack_row_bg
                )

                val (label, icon) = resolveMeta(launcher, pm, widgetHelper, widgetInfo)
                row.findViewById<ImageView>(R.id.widget_stack_item_icon).setImageDrawable(icon)
                row.findViewById<TextView>(R.id.widget_stack_item_title).text = label

                val subtitle = row.findViewById<TextView>(R.id.widget_stack_item_subtitle)
                if (isActive) {
                    subtitle.visibility = View.VISIBLE
                    subtitle.setText(R.string.widget_stack_active)
                } else {
                    subtitle.visibility = View.GONE
                }

                row.setOnClickListener {
                    stackView.snapToPage(index, true)
                    rebuildList()
                }

                val moveUpBtn = row.findViewById<ImageButton>(R.id.widget_stack_item_move_up)
                val canMoveUp = index > 0
                moveUpBtn.isEnabled = canMoveUp
                moveUpBtn.alpha = if (canMoveUp) 1f else 0.3f
                moveUpBtn.setOnClickListener {
                    if (canMoveUp) {
                        stackView.reorderWidget(index, index - 1)
                        rebuildList()
                    }
                }

                val moveDownBtn = row.findViewById<ImageButton>(R.id.widget_stack_item_move_down)
                val canMoveDown = index < widgets.lastIndex
                moveDownBtn.isEnabled = canMoveDown
                moveDownBtn.alpha = if (canMoveDown) 1f else 0.3f
                moveDownBtn.setOnClickListener {
                    if (canMoveDown) {
                        stackView.reorderWidget(index, index + 1)
                        rebuildList()
                    }
                }

                val removeBtn = row.findViewById<ImageButton>(R.id.widget_stack_item_remove)
                removeBtn.setOnClickListener {
                    stackView.removeWidget(widgetInfo, true)
                    if (stack.getWidgets().isEmpty() || stackView.parent == null) {
                        dialog.dismiss()
                    } else {
                        rebuildList()
                    }
                }

                listContainer.addView(row)
            }
        }

        rebuildList()
        val dismissOnDestroy = Runnable { dialog.dismiss() }
        launcher.addEventCallback(BaseActivity.EVENT_DESTROYED, dismissOnDestroy)
        dialog.setOnDismissListener {
            launcher.removeEventCallback(BaseActivity.EVENT_DESTROYED, dismissOnDestroy)
        }
        dialog.show()
    }

    private fun resolveMeta(
        launcher: Launcher,
        pm: PackageManager,
        widgetHelper: WidgetManagerHelper,
        info: LauncherAppWidgetInfo,
    ): Pair<CharSequence, Drawable?> {
        val provider = widgetHelper.getLauncherAppWidgetInfo(info.appWidgetId, info.targetComponent)
        val pkg = info.targetComponent?.packageName
        val appLabel = pkg?.let {
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(it, 0))
            } catch (_: Exception) {
                null
            }
        }
        val widgetLabel = provider?.getLabel()?.takeIf { it.isNotBlank() }
        val label = when {
            widgetLabel != null && appLabel != null && widgetLabel != appLabel ->
                "$appLabel · $widgetLabel"
            widgetLabel != null -> widgetLabel
            appLabel != null -> appLabel
            else -> launcher.getString(R.string.widget_stack_default_item_label)
        }
        val icon = provider?.loadIcon(launcher, DisplayMetrics.DENSITY_DEFAULT)
            ?: pkg?.let {
                try {
                    pm.getApplicationIcon(it)
                } catch (_: Exception) {
                    null
                }
            }
        return label to icon
    }
}
