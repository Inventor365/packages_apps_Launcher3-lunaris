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
import android.view.View
import android.widget.RemoteViews
import com.android.launcher3.R

class MediaWidgetProvider : CardWidgetProvider() {

    override fun buildViews(context: Context, appWidgetId: Int) =
        RemoteViews(context.packageName, R.layout.widget_card_media).apply {
            val state = MediaCardSource.state
            val hasArt = state?.art != null
            setViewVisibility(R.id.media_idle, if (hasArt) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.media_art, if (hasArt) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.media_content, if (state != null) View.VISIBLE else View.GONE)
            setImageViewBitmap(R.id.media_art, state?.art)

            val packageName = state?.packageName ?: MediaCardSource.getLastPackage(context)
            packageName
                ?.let { context.packageManager.getLaunchIntentForPackage(it) }
                ?.let {
                    setOnClickPendingIntent(
                        android.R.id.background,
                        CardActionReceiver.activityIntent(context, it),
                    )
                }
            if (state == null) return@apply

            setTextViewText(R.id.media_title, state.title)
            setTextViewText(R.id.media_artist, state.artist)
            setImageViewResource(
                R.id.media_play_pause,
                if (state.isPlaying) R.drawable.ic_card_media_pause
                else R.drawable.ic_card_media_play,
            )
            setContentDescription(
                R.id.media_play_pause,
                context.getString(
                    if (state.isPlaying) R.string.card_media_pause else R.string.card_media_play
                ),
            )
            setAction(context, R.id.media_prev, CardActionReceiver.ACTION_MEDIA_PREVIOUS)
            setAction(context, R.id.media_play_pause, CardActionReceiver.ACTION_MEDIA_PLAY_PAUSE)
            setAction(context, R.id.media_next, CardActionReceiver.ACTION_MEDIA_NEXT)
        }

    private fun RemoteViews.setAction(context: Context, viewId: Int, action: String) {
        setOnClickPendingIntent(viewId, CardActionReceiver.pendingIntent(context, action))
    }
}
