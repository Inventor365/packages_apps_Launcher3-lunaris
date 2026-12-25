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

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object NotificationDotAvatarCache {

    private const val AVATAR_SIZE = 128
    private const val MAX_ENTRIES = 64
    private const val KEY_SENDER_PERSON = "sender_person"

    class Avatar(
        val time: Long,
        val bitmap: Bitmap,
        val shader: BitmapShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP),
    )

    private val avatars = ConcurrentHashMap<String, Avatar>()

    @JvmStatic
    @JvmOverloads
    fun update(context: Context, sbn: StatusBarNotification, skipIfUnchanged: Boolean = false): Boolean {
        val notification = sbn.notification ?: return avatars.remove(sbn.key) != null
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return avatars.remove(sbn.key) != null
        }
        if (skipIfUnchanged) {
            val existing = avatars[sbn.key]
            if (existing != null && existing.time == sbn.postTime) {
                return false
            }
        }
        val drawable = extractSenderDrawable(context, sbn, notification)
        val bitmap = drawable?.let { runCatching { renderSquareAvatar(it) }.getOrNull() }
        if (bitmap == null) {
            return avatars.remove(sbn.key) != null
        }
        if (avatars.size >= MAX_ENTRIES && !avatars.containsKey(sbn.key)) {
            evictOldest()
        }
        avatars[sbn.key] = Avatar(sbn.postTime, bitmap)
        return true
    }

    @JvmStatic
    fun remove(notificationKey: String): Boolean = avatars.remove(notificationKey) != null

    @JvmStatic
    fun retainAll(activeKeys: Set<String>): Boolean {
        if (avatars.isEmpty()) return false
        var removed = false
        val iterator = avatars.keys.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() !in activeKeys) {
                iterator.remove()
                removed = true
            }
        }
        return removed
    }

    @JvmStatic
    fun clear() {
        avatars.clear()
    }

    @JvmStatic
    fun getLatestAvatar(dotInfo: DotInfo?, shortcutId: String?): Avatar? {
        if (dotInfo == null || avatars.isEmpty()) return null
        val keys = dotInfo.notificationKeys
        var bestShortcut: Avatar? = null
        var bestAny: Avatar? = null
        for (i in 0 until keys.size) {
            val keyData = keys[i]
            val avatar = avatars[keyData.notificationKey] ?: continue
            if (shortcutId != null && shortcutId == keyData.shortcutId) {
                if (bestShortcut == null || avatar.time > bestShortcut.time) {
                    bestShortcut = avatar
                }
            }
            if (bestAny == null || avatar.time > bestAny.time) {
                bestAny = avatar
            }
        }
        return bestShortcut ?: bestAny
    }

    private fun evictOldest() {
        var oldestKey: String? = null
        var oldestTime = Long.MAX_VALUE
        for ((key, value) in avatars) {
            if (value.time < oldestTime) {
                oldestTime = value.time
                oldestKey = key
            }
        }
        if (oldestKey != null) {
            avatars.remove(oldestKey)
        }
    }

    private fun extractSenderDrawable(
        context: Context,
        sbn: StatusBarNotification,
        notification: Notification,
    ): Drawable? {
        val extras = notification.extras
        if (extras != null) {
            val messages = runCatching {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            }.getOrNull()
            if (messages != null) {
                for (i in messages.size - 1 downTo 0) {
                    val bundle = messages[i] as? Bundle ?: continue
                    val sender = runCatching {
                        bundle.getParcelable(KEY_SENDER_PERSON, Person::class.java)
                    }.getOrNull()
                    val icon = runCatching { sender?.icon?.loadDrawable(context) }.getOrNull()
                    if (icon != null) return icon
                }
            }
        }

        runCatching { shortcutDrawable(context, sbn, notification) }.getOrNull()?.let { return it }

        if (extras != null) {
            val people = runCatching {
                extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java)
            }.getOrNull()
            if (people != null) {
                for (i in 0 until people.size) {
                    val icon = runCatching { people[i]?.icon?.loadDrawable(context) }.getOrNull()
                    if (icon != null) return icon
                }
            }
        }

        return runCatching { notification.getLargeIcon()?.loadDrawable(context) }.getOrNull()
    }

    private fun shortcutDrawable(
        context: Context,
        sbn: StatusBarNotification,
        notification: Notification,
    ): Drawable? {
        val shortcutId = notification.shortcutId ?: return null
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
        val query = LauncherApps.ShortcutQuery()
            .setPackage(sbn.packageName)
            .setShortcutIds(listOf(shortcutId))
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
            )
        val shortcut = launcherApps.getShortcuts(query, sbn.user)?.firstOrNull() ?: return null
        return launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
    }

    private fun renderSquareAvatar(drawable: Drawable): Bitmap? {
        val out = Bitmap.createBitmap(AVATAR_SIZE, AVATAR_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (drawable is BitmapDrawable) {
            val raw = drawable.bitmap
            if (raw == null || raw.isRecycled || raw.width <= 0 || raw.height <= 0) {
                out.recycle()
                return null
            }
            val srcBitmap = if (raw.config == Bitmap.Config.HARDWARE) {
                raw.copy(Bitmap.Config.ARGB_8888, false) ?: run {
                    out.recycle()
                    return null
                }
            } else {
                raw
            }
            try {
                val side = min(srcBitmap.width, srcBitmap.height)
                val left = (srcBitmap.width - side) / 2
                val top = (srcBitmap.height - side) / 2
                val srcRect = Rect(left, top, left + side, top + side)
                val dstRect = Rect(0, 0, AVATAR_SIZE, AVATAR_SIZE)
                canvas.drawBitmap(
                    srcBitmap,
                    srcRect,
                    dstRect,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                )
            } finally {
                if (srcBitmap !== raw) {
                    srcBitmap.recycle()
                }
            }
            return out
        }

        val iw = drawable.intrinsicWidth
        val ih = drawable.intrinsicHeight
        if (iw > 0 && ih > 0) {
            val scale = max(AVATAR_SIZE.toFloat() / iw, AVATAR_SIZE.toFloat() / ih)
            val drawW = (iw * scale).roundToInt()
            val drawH = (ih * scale).roundToInt()
            val left = (AVATAR_SIZE - drawW) / 2
            val top = (AVATAR_SIZE - drawH) / 2
            drawable.setBounds(left, top, left + drawW, top + drawH)
        } else {
            drawable.setBounds(0, 0, AVATAR_SIZE, AVATAR_SIZE)
        }
        drawable.draw(canvas)
        return out
    }
}
