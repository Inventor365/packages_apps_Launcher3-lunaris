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

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log

object MediaCardSource {

    data class State(
        val title: String?,
        val artist: String?,
        val art: Bitmap?,
        val isPlaying: Boolean,
        val packageName: String,
    )

    private const val TAG = "MediaCardSource"
    private const val KEY_LAST_PACKAGE = "media_last_package"
    private const val MAX_ART_SIZE = 512
    private const val PUBLISH_DELAY_MS = 120L

    @Volatile
    var state: State? = null
        private set

    @Volatile private var controller: MediaController? = null

    private val handler = Handler(Looper.getMainLooper())
    private val provider = MediaWidgetProvider()
    private var context: Context? = null
    private var isPlaying = false

    private val publish = Runnable {
        val appContext = context ?: return@Runnable
        CARD_EXECUTOR.execute {
            state = controller?.let { readState(appContext, it) }
            provider.updateAll(appContext)
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { updateSessions(it.orEmpty()) }

    private val controllerCallback =
        object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = schedulePublish()

            override fun onPlaybackStateChanged(playbackState: PlaybackState?) {
                val playing = playbackState?.isActive == true
                if (playing == isPlaying) return
                isPlaying = playing
                schedulePublish()
            }

            override fun onSessionDestroyed() {
                setController(null)
                val manager = context?.getSystemService(MediaSessionManager::class.java) ?: return
                updateSessions(getActiveSessions(manager))
            }
        }

    fun start(context: Context) {
        if (this.context != null) return
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, null, handler)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot observe media sessions", e)
            return
        }
        this.context = context
        updateSessions(getActiveSessions(manager))
    }

    fun stop() {
        val context = context ?: return
        context
            .getSystemService(MediaSessionManager::class.java)
            ?.removeOnActiveSessionsChangedListener(sessionsListener)
        handler.removeCallbacks(publish)
        controller?.unregisterCallback(controllerCallback)
        controller = null
        isPlaying = false
        state = null
        this.context = null
    }

    fun playPause() {
        val controls = controller?.transportControls ?: return
        if (controller?.playbackState?.isActive == true) controls.pause() else controls.play()
    }

    fun next() {
        controller?.transportControls?.skipToNext()
    }

    fun previous() {
        controller?.transportControls?.skipToPrevious()
    }

    fun getLastPackage(context: Context): String? =
        CardWidgetPrefs.get(context).getString(KEY_LAST_PACKAGE, null)

    private fun getActiveSessions(manager: MediaSessionManager): List<MediaController> =
        try {
            manager.getActiveSessions(null)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot read media sessions", e)
            emptyList()
        }

    private fun updateSessions(sessions: List<MediaController>) {
        if (context == null) return
        setController(
            sessions.firstOrNull { it.playbackState?.isActive == true } ?: sessions.firstOrNull()
        )
    }

    private fun setController(next: MediaController?) {
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(controllerCallback)
            controller = next
            next?.registerCallback(controllerCallback, handler)
        }
        isPlaying = next?.playbackState?.isActive == true
        schedulePublish()
    }

    private fun schedulePublish() {
        handler.removeCallbacks(publish)
        handler.postDelayed(publish, PUBLISH_DELAY_MS)
    }

    private fun readState(context: Context, controller: MediaController): State? {
        val metadata = controller.metadata ?: return null
        val title =
            metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist =
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        if (title.isNullOrBlank() && artist.isNullOrBlank()) return null
        val prefs = CardWidgetPrefs.get(context)
        if (prefs.getString(KEY_LAST_PACKAGE, null) != controller.packageName) {
            prefs.edit().putString(KEY_LAST_PACKAGE, controller.packageName).apply()
        }
        val art =
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return State(
            title,
            artist,
            art?.let(::scaleArt),
            controller.playbackState?.isActive == true,
            controller.packageName,
        )
    }

    private fun scaleArt(art: Bitmap): Bitmap {
        val longest = maxOf(art.width, art.height)
        if (longest <= MAX_ART_SIZE) return art
        val scale = MAX_ART_SIZE.toFloat() / longest
        return Bitmap.createScaledBitmap(
            art,
            (art.width * scale).toInt().coerceAtLeast(1),
            (art.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
}
