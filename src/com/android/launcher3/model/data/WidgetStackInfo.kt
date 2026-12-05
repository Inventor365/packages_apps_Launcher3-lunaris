/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.launcher3.model.data

import android.appwidget.AppWidgetProviderInfo
import com.android.launcher3.LauncherSettings
import com.android.launcher3.util.ContentWriter
import com.android.launcher3.widget.LauncherAppWidgetProviderInfo
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min

/**
 * A type of collection that stacks up to [MAX_STACK_SIZE] widgets together,
 * allowing horizontal swiping between them.
 */
class WidgetStackInfo() : CollectionInfo() {

    private val widgets = mutableListOf<LauncherAppWidgetInfo>()
    private val listeners = CopyOnWriteArrayList<OnStackChangeListener>()

    var isVerticalSwipe: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                listeners.forEach { it.onSwipeOrientationChanged(value) }
            }
        }

    var currentIndex: Int = 0
        set(value) {
            val clamped =
                value.coerceIn(0, if (widgets.isEmpty()) MAX_STACK_SIZE - 1 else widgets.lastIndex)
            if (field != clamped) {
                field = clamped
                listeners.forEach { it.onCurrentIndexChanged(clamped) }
            }
        }

    init {
        itemType = LauncherSettings.Favorites.ITEM_TYPE_WIDGET_STACK
    }

    constructor(initialWidgets: List<LauncherAppWidgetInfo>) : this() {
        initialWidgets.firstOrNull()?.let {
            spanX = it.spanX
            spanY = it.spanY
            minSpanX = spanX
            minSpanY = spanY
        }
        initialWidgets.forEach(this::add)
    }

    constructor(widgetStackInfo: WidgetStackInfo) : this() {
        copyFrom(widgetStackInfo)
        widgetStackInfo.widgets.forEach { widgets.add(it) }
        isVerticalSwipe = widgetStackInfo.isVerticalSwipe
        currentIndex = widgetStackInfo.currentIndex
    }

    @JvmOverloads
    fun canAdd(item: ItemInfo, providerInfo: LauncherAppWidgetProviderInfo? = null): Boolean =
        widgets.size < MAX_STACK_SIZE &&
            widgets.none { it === item } &&
            canFitInSize(item, spanX, spanY, providerInfo)

    override fun add(item: ItemInfo) {
        add(item, null)
    }

    fun add(item: ItemInfo, providerInfo: LauncherAppWidgetProviderInfo?): Boolean {
        if (item !is LauncherAppWidgetInfo || !canAdd(item, providerInfo)) {
            return false
        }
        if (!widgets.contains(item)) {
            item.container = id
            item.rank = widgets.size
            if (spanX > 0 && spanY > 0) {
                item.spanX = spanX
                item.spanY = spanY
            }
            widgets.add(item)
            listeners.forEach { it.onWidgetAdded(item) }
            return true
        }
        return false
    }

    fun moveWidget(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in widgets.indices || toIndex !in widgets.indices || fromIndex == toIndex) {
            return false
        }
        val activeWidget = getActiveWidget()
        val moved = widgets.removeAt(fromIndex)
        widgets.add(toIndex, moved)
        widgets.forEachIndexed { rank, widget -> widget.rank = rank }
        currentIndex =
            activeWidget?.let(widgets::indexOf)?.takeIf { it >= 0 }
                ?: currentIndex.coerceIn(0, max(0, widgets.lastIndex))
        listeners.forEach { it.onStackReordered(fromIndex, toIndex) }
        return true
    }

    fun resize(newSpanX: Int, newSpanY: Int) {
        if (newSpanX <= 0 || newSpanY <= 0) return
        spanX = newSpanX
        spanY = newSpanY
        minSpanX = newSpanX
        minSpanY = newSpanY
        widgets.forEach { widget ->
            widget.spanX = newSpanX
            widget.spanY = newSpanY
        }
    }

    fun removeWidget(item: LauncherAppWidgetInfo) {
        val activeWidget = getActiveWidget()
        if (widgets.remove(item)) {
            widgets.forEachIndexed { rank, widget -> widget.rank = rank }
            currentIndex =
                activeWidget?.let(widgets::indexOf)?.takeIf { it >= 0 }
                    ?: currentIndex.coerceAtMost(max(0, widgets.lastIndex))
            listeners.forEach { it.onWidgetRemoved(item) }
        }
    }

    fun getWidgets(): List<LauncherAppWidgetInfo> = Collections.unmodifiableList(widgets)

    override fun getContents(): List<ItemInfo> = getWidgets()

    override fun getAppContents(): List<WorkspaceItemInfo> = emptyList()

    fun getActiveWidget(): LauncherAppWidgetInfo? {
        if (widgets.isEmpty()) return null
        val idx = max(0, min(currentIndex, widgets.size - 1))
        return widgets[idx]
    }

    fun addListener(listener: OnStackChangeListener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    fun removeListener(listener: OnStackChangeListener) {
        listeners.remove(listener)
    }

    override fun onAddToDatabase(writer: ContentWriter) {
        super.onAddToDatabase(writer)
        val encodedOptions =
            (currentIndex and INDEX_MASK) or (if (isVerticalSwipe) FLAG_VERTICAL_SWIPE else 0)
        writer.put(LauncherSettings.Favorites.OPTIONS, encodedOptions)
    }

    interface OnStackChangeListener {
        fun onWidgetAdded(info: LauncherAppWidgetInfo)
        fun onWidgetRemoved(info: LauncherAppWidgetInfo)
        fun onCurrentIndexChanged(index: Int)
        fun onStackReordered(fromIndex: Int, toIndex: Int) {}
        fun onSwipeOrientationChanged(isVertical: Boolean) {}
    }

    companion object {
        const val MAX_STACK_SIZE = 7
        const val INDEX_MASK = 0xFF
        const val FLAG_VERTICAL_SWIPE = 1 shl 8

        @JvmStatic
        fun hasMatchingSize(item: ItemInfo, spanX: Int, spanY: Int): Boolean =
            (item.itemType == LauncherSettings.Favorites.ITEM_TYPE_APPWIDGET ||
                item.itemType == LauncherSettings.Favorites.ITEM_TYPE_CUSTOM_APPWIDGET) &&
                spanX > 0 && spanY > 0 && item.spanX == spanX && item.spanY == spanY

        @JvmStatic
        fun canFitInSize(
            item: ItemInfo,
            targetSpanX: Int,
            targetSpanY: Int,
            providerInfo: LauncherAppWidgetProviderInfo?,
        ): Boolean {
            if ((item.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPWIDGET &&
                    item.itemType != LauncherSettings.Favorites.ITEM_TYPE_CUSTOM_APPWIDGET) ||
                targetSpanX <= 0 || targetSpanY <= 0
            ) {
                return false
            }
            return canSpanFit(item.spanX, item.spanY, targetSpanX, targetSpanY, providerInfo)
        }

        @JvmStatic
        fun canSpanFit(
            spanX: Int,
            spanY: Int,
            targetSpanX: Int,
            targetSpanY: Int,
            providerInfo: LauncherAppWidgetProviderInfo?,
        ): Boolean {
            if (spanX == targetSpanX && spanY == targetSpanY) {
                return true
            }
            if (providerInfo == null) {
                return false
            }
            val canFitX =
                spanX == targetSpanX ||
                    ((providerInfo.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0 &&
                        targetSpanX >= providerInfo.minSpanX &&
                        (providerInfo.maxSpanX <= 0 || targetSpanX <= providerInfo.maxSpanX))
            val canFitY =
                spanY == targetSpanY ||
                    ((providerInfo.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL) != 0 &&
                        targetSpanY >= providerInfo.minSpanY &&
                        (providerInfo.maxSpanY <= 0 || targetSpanY <= providerInfo.maxSpanY))
            return canFitX && canFitY
        }
    }
}
