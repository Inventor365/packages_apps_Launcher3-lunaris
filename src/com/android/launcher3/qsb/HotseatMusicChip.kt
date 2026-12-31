/*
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

package com.android.launcher3.qsb

import android.app.ActivityOptions
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.PaintDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionLegacyHelper
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.CrossWindowBlurListeners
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import com.android.axion.blur.ui.view.AxViewBackdropBlur
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.Reorderable
import com.android.launcher3.Utilities
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.util.Executors
import com.android.launcher3.util.MultiTranslateDelegate
import com.android.launcher3.util.Themes
import com.android.launcher3.util.VibratorWrapper
import java.util.function.Consumer

class HotseatMusicChip @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr),
    Reorderable,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private val translateDelegate = MultiTranslateDelegate(this)
    private var scaleForReorderBounce = 1f

    private var inner: HotseatMusicPillLayout? = null
    private var albumArt: ImageView? = null
    private var controlsContainer: View? = null
    private var prevBtn: View? = null
    private var playPauseBtn: View? = null
    private var nextBtn: View? = null
    private var prevIcon: ImageView? = null
    private var playPauseIcon: ImageView? = null
    private var nextIcon: ImageView? = null

    private val backdropBlur = AxViewBackdropBlur(this, false)
    private var blurDrawn = false
    private var crossWindowBlurEnabled = false
    private var blurEnabled = true
    private var blurDepth = 45f

    private var featureEnabled = false
    private var chipActive = false
    private var isPlaying = false
    private var lastPackageName: String? = null
    private var currentArtKey: String? = null
    private var artLoadGeneration = 0

    private var onActiveStateChangedListener: Runnable? = null
    private var mediaChangedListener: Runnable? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mediaSessionManager: MediaSessionManager? =
        context.getSystemService(MediaSessionManager::class.java)
    private val sessionControllers = mutableListOf<MediaController>()
    private var activeController: MediaController? = null
    private var activeMetadata: MediaMetadata? = null
    private var observingSessions = false
    private var observationGeneration = 0

    private val themeChangeListener = ThemeManager.ThemeChangeListener {
        updateIconColors()
        setUpBackground()
    }

    private val crossWindowBlurListener = Consumer<Boolean> { enabled ->
        crossWindowBlurEnabled = enabled
        updateBlurState()
        setUpBackground()
        postInvalidate()
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            if (observingSessions) {
                updateSessions(controllers.orEmpty())
            }
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateActiveController()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updateActiveController()
        }

        override fun onSessionDestroyed() {
            if (observingSessions) {
                refreshActiveSessionsAsync()
            }
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()

        inner = findViewById(R.id.hotseat_music_chip_inner)
        albumArt = findViewById(R.id.music_chip_album_art)
        controlsContainer = findViewById(R.id.music_chip_controls)
        prevBtn = findViewById(R.id.music_chip_prev)
        playPauseBtn = findViewById(R.id.music_chip_play_pause)
        nextBtn = findViewById(R.id.music_chip_next)
        prevIcon = findViewById(R.id.music_chip_prev_icon)
        playPauseIcon = findViewById(R.id.music_chip_play_pause_icon)
        nextIcon = findViewById(R.id.music_chip_next_icon)

        albumArt?.apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }

        setUpInteractions()
        updatePreferences(notifyLayout = false)
        updateIconColors()
        setUpBackground()
    }

    fun isFeatureEnabled(): Boolean = featureEnabled

    fun isChipActive(): Boolean = featureEnabled && chipActive

    fun getPillView(): View? = inner

    internal fun getAlbumArtView(): View? = albumArt

    internal fun getMediaController(): MediaController? = activeController

    internal fun getMediaMetadata(): MediaMetadata? = activeMetadata

    internal fun isPlaying(): Boolean = isPlaying

    internal fun isBlurEnabled(): Boolean = blurEnabled

    internal fun getBlurDepth(): Float = blurDepth

    internal fun setMediaChangedListener(listener: Runnable?) {
        mediaChangedListener = listener
    }

    internal fun setMorphAlpha(alpha: Float) {
        val pill = inner ?: return
        if (pill.alpha == alpha) return
        pill.alpha = alpha
        updateBlurState()
        invalidate()
    }

    private fun openPanel() {
        performClickHaptic()
        inner?.cancelPressEffects()
        HotseatMusicPanel.show(this)
    }

    fun setOnActiveStateChangedListener(listener: Runnable?) {
        onActiveStateChangedListener = listener
    }

    fun setTargetPillWidth(widthPx: Int) {
        val pill = inner ?: return
        val lp = pill.layoutParams ?: return
        if (lp.width != widthPx) {
            lp.width = widthPx
            pill.layoutParams = lp
        }
    }

    private fun setUpInteractions() {
        val longClickListener = OnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openMediaApp()
            true
        }

        inner?.setOnClickListener { openPanel() }
        albumArt?.setOnClickListener { openPanel() }

        inner?.setOnLongClickListener(longClickListener)
        albumArt?.setOnLongClickListener(longClickListener)
        prevBtn?.setOnLongClickListener(longClickListener)
        playPauseBtn?.setOnLongClickListener(longClickListener)
        nextBtn?.setOnLongClickListener(longClickListener)

        attachPressFeedback(prevBtn, prevIcon)
        attachPressFeedback(playPauseBtn, playPauseIcon)
        attachPressFeedback(nextBtn, nextIcon)

        prevBtn?.setOnClickListener { view ->
            performClickHaptic()
            inner?.triggerPressWaveFromChild(view)
            skipToPrevious()
        }

        playPauseBtn?.setOnClickListener {
            performClickHaptic()
            inner?.playClickJelly()
            togglePlayPause()
        }

        nextBtn?.setOnClickListener { view ->
            performClickHaptic()
            inner?.triggerPressWaveFromChild(view)
            skipToNext()
        }
    }

    internal fun attachPressFeedback(button: View?, icon: View?) {
        if (button == null || icon == null) return
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    icon.animate().cancel()
                    icon.animate().scaleX(0.84f).scaleY(0.84f).setDuration(80L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    icon.animate().cancel()
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
                }
            }
            false
        }
    }

    internal fun performClickHaptic() {
        VibratorWrapper.INSTANCE.get(context).vibrate(VibratorWrapper.EFFECT_CLICK)
    }

    internal fun skipToPrevious() {
        val controls = activeController?.transportControls
        if (controls != null) {
            controls.skipToPrevious()
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    internal fun skipToNext() {
        val controls = activeController?.transportControls
        if (controls != null) {
            controls.skipToNext()
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    internal fun togglePlayPause() {
        val controls = activeController?.transportControls
        if (controls != null) {
            if (isPlaying) {
                controls.pause()
            } else {
                controls.play()
            }
        } else {
            dispatchMediaKey(
                if (isPlaying) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
            )
        }
    }

    private fun dispatchMediaKey(keycode: Int) {
        val helper = MediaSessionLegacyHelper.getHelper(context) ?: return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keycode, 0)
        helper.sendMediaButtonEvent(down, true)
        val up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP)
        helper.sendMediaButtonEvent(up, true)
    }

    internal fun openMediaApp(target: View = inner ?: this) {
        val controller = activeController
        val sessionActivity = controller?.sessionActivity
        if (sessionActivity != null) {
            try {
                val options = ActivityOptions.makeScaleUpAnimation(
                    target, 0, 0, target.width, target.height
                ).setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                sessionActivity.send(context, 0, null, null, null, null, options.toBundle())
                return
            } catch (e: Exception) {
                Log.w(TAG, "Failed to open media sessionActivity", e)
            }
        }

        val pkg = controller?.packageName ?: lastPackageName ?: return
        try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                QsbActivityLauncher.startActivity(context, target, launchIntent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to launch media app $pkg", e)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ThemeManager.INSTANCE.get(context).addChangeListener(themeChangeListener)
        LauncherPrefs.getPrefs(context).registerOnSharedPreferenceChangeListener(this)
        backdropBlur.setOnCustomizationChangedListener(Runnable {
            updateBlurState()
            setUpBackground()
        })
        backdropBlur.onAttachedToWindow()
        crossWindowBlurEnabled = CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled
        CrossWindowBlurListeners.getInstance().addListener(
            context.mainExecutor,
            crossWindowBlurListener,
        )
        updatePreferences(notifyLayout = true)
        updateIconColors()
        setUpBackground()
        postInvalidate()
    }

    override fun onDetachedFromWindow() {
        inner?.cancelPressEffects()
        prevIcon?.animate()?.cancel()
        playPauseIcon?.animate()?.cancel()
        nextIcon?.animate()?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        stopObservingSessions(notifyLayout = false)
        backdropBlur.setOnCustomizationChangedListener(null)
        backdropBlur.onDetachedFromWindow()
        blurDrawn = false
        CrossWindowBlurListeners.getInstance().removeListener(crossWindowBlurListener)
        ThemeManager.INSTANCE.get(context).removeChangeListener(themeChangeListener)
        LauncherPrefs.getPrefs(context).unregisterOnSharedPreferenceChangeListener(this)
        super.onDetachedFromWindow()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == null) return
        if (LauncherPrefs.HOTSEAT_MUSIC_CHIP.sharedPrefKey == key ||
            LauncherPrefs.HOTSEAT_MUSIC_CHIP_BLUR.sharedPrefKey == key ||
            LauncherPrefs.DOCK_THEME.sharedPrefKey == key ||
            LauncherPrefs.HOTSEAT_QSB_OPACITY.sharedPrefKey == key ||
            LauncherPrefs.HOTSEAT_QSB_STROKE_WIDTH.sharedPrefKey == key ||
            LauncherPrefs.SEARCH_RADIUS_SIZE.sharedPrefKey == key ||
            LauncherPrefs.BLUR_DEPTH.sharedPrefKey == key
        ) {
            updatePreferences(notifyLayout = true)
            updateIconColors()
            setUpBackground()
            postInvalidate()
        }
    }

    private fun updatePreferences(notifyLayout: Boolean) {
        val wasActive = isChipActive()
        featureEnabled = LauncherPrefs.HOTSEAT_MUSIC_CHIP.get(context)
        blurEnabled = LauncherPrefs.HOTSEAT_MUSIC_CHIP_BLUR.get(context)
        blurDepth = maxOf(0, LauncherPrefs.BLUR_DEPTH.get(context)).toFloat()
        backdropBlur.setBlurRadiusPx(blurDepth)

        if (featureEnabled && isAttachedToWindow) {
            startObservingSessions()
        } else if (!featureEnabled) {
            stopObservingSessions(notifyLayout = false)
        }

        updateBlurState()
        if (notifyLayout && wasActive != isChipActive()) {
            onActiveStateChangedListener?.run()
        }
    }

    private fun startObservingSessions() {
        if (observingSessions) return
        val manager = mediaSessionManager ?: return
        observingSessions = true
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, null, mainHandler)
            refreshActiveSessionsAsync()
        } catch (e: SecurityException) {
            observingSessions = false
            Log.w(TAG, "Cannot observe media sessions", e)
        }
    }

    private fun refreshActiveSessionsAsync() {
        val manager = mediaSessionManager ?: return
        val generation = ++observationGeneration
        Executors.UI_HELPER_EXECUTOR.execute {
            val controllers = try {
                manager.getActiveSessions(null)
            } catch (e: SecurityException) {
                Log.w(TAG, "Cannot read media sessions", e)
                emptyList()
            }
            mainHandler.post {
                if (observingSessions && observationGeneration == generation) {
                    updateSessions(controllers)
                }
            }
        }
    }

    private fun stopObservingSessions(notifyLayout: Boolean) {
        if (observingSessions) {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        }
        observingSessions = false
        observationGeneration++
        sessionControllers.forEach { it.unregisterCallback(controllerCallback) }
        sessionControllers.clear()
        activeController = null
        activeMetadata = null
        currentArtKey = null
        artLoadGeneration++
        val wasActive = chipActive
        chipActive = false
        isPlaying = false
        hideBlur()
        if (notifyLayout && wasActive) {
            onActiveStateChangedListener?.run()
        }
        mediaChangedListener?.run()
    }

    private fun updateSessions(controllers: List<MediaController>) {
        observationGeneration++
        sessionControllers.forEach { it.unregisterCallback(controllerCallback) }
        sessionControllers.clear()
        sessionControllers.addAll(controllers)
        sessionControllers.forEach { it.registerCallback(controllerCallback, mainHandler) }
        updateActiveController()
    }

    private fun updateActiveController() {
        val selected = selectBestController(sessionControllers)
        activeController = selected
        selected?.packageName?.takeIf { it.isNotEmpty() }?.let { lastPackageName = it }

        val playing = selected?.playbackState?.let { isPlayingState(it.state) } == true
        val nowActive = selected != null

        updatePlayPauseIcon(playing)
        updateAlbumArt(selected)

        val wasActive = chipActive
        chipActive = nowActive
        if (!nowActive) {
            inner?.cancelPressEffects()
            hideBlur()
        }
        if (wasActive != nowActive) {
            onActiveStateChangedListener?.run()
        }
        mediaChangedListener?.run()
    }

    private fun selectBestController(controllers: List<MediaController>): MediaController? {
        var localPlaying: MediaController? = null
        var anyPlaying: MediaController? = null
        val remotePlayingPackages = mutableSetOf<String>()

        for (controller in controllers) {
            val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
            if (isPlayingState(state)) {
                if (anyPlaying == null) anyPlaying = controller
                when (controller.playbackInfo?.playbackType) {
                    MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE -> {
                        remotePlayingPackages.add(controller.packageName)
                        if (localPlaying?.packageName == controller.packageName) {
                            localPlaying = null
                        }
                    }
                    MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL -> {
                        if (!remotePlayingPackages.contains(controller.packageName) &&
                            localPlaying == null
                        ) {
                            localPlaying = controller
                        }
                    }
                }
            }
        }
        if (localPlaying != null) return localPlaying
        if (anyPlaying != null) return anyPlaying

        return controllers.firstOrNull { controller ->
            val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
            val activeState = state != PlaybackState.STATE_NONE &&
                state != PlaybackState.STATE_STOPPED &&
                state != PlaybackState.STATE_ERROR
            activeState || hasDisplayableMetadata(controller.metadata)
        }
    }

    private fun isPlayingState(state: Int): Boolean =
        state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING

    private fun hasDisplayableMetadata(metadata: MediaMetadata?): Boolean {
        if (metadata == null) return false
        return !metadata.displayTitle().isNullOrBlank() ||
            !metadata.displayArtist().isNullOrBlank() ||
            extractRawArt(metadata) != null
    }

    private fun updatePlayPauseIcon(playing: Boolean) {
        val changed = isPlaying != playing
        isPlaying = playing
        val icon = playPauseIcon ?: return
        icon.setImageResource(
            if (playing) R.drawable.ic_music_chip_pause else R.drawable.ic_music_chip_play
        )
        playPauseBtn?.contentDescription = context.getString(
            if (playing) R.string.music_chip_pause else R.string.music_chip_play
        )
        if (changed && isAttachedToWindow && isShown) {
            icon.animate().cancel()
            icon.scaleX = 0.78f
            icon.scaleY = 0.78f
            icon.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
        }
    }

    private fun updateAlbumArt(controller: MediaController?) {
        val artView = albumArt ?: return
        if (controller == null) {
            activeMetadata = null
            currentArtKey = null
            artView.setImageResource(R.drawable.ic_music_note_24dp)
            artView.imageTintList = ColorStateList.valueOf(getControlIconColor())
            return
        }

        val metadata = controller.metadata
        activeMetadata = metadata
        val rawArt = extractRawArt(metadata)
        val title = metadata?.displayTitle().orEmpty()
        val artist = metadata?.displayArtist().orEmpty()
        val artKey = "${controller.packageName}:$title:$artist:${rawArt?.generationId ?: 0}"
        if (artKey == currentArtKey) return
        currentArtKey = artKey

        val gen = ++artLoadGeneration
        if (rawArt != null && !rawArt.isRecycled) {
            Executors.UI_HELPER_EXECUTOR.execute {
                val scaled = scaleArtBitmap(rawArt)
                mainHandler.post {
                    if (gen != artLoadGeneration || !isAttachedToWindow) return@post
                    if (scaled != null && !scaled.isRecycled) {
                        artView.imageTintList = null
                        artView.setImageBitmap(scaled)
                    }
                }
            }
            return
        }

        val pkg = controller.packageName
        val appIcon = try {
            context.packageManager.getApplicationIcon(pkg)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        if (appIcon != null) {
            artView.imageTintList = null
            artView.setImageDrawable(appIcon)
        } else {
            artView.setImageResource(R.drawable.ic_music_note_24dp)
            artView.imageTintList = ColorStateList.valueOf(getControlIconColor())
        }
    }

    private fun getControlIconColor(): Int =
        Themes.getAttrColor(context, android.R.attr.textColorPrimary)

    private fun updateIconColors() {
        val tint = ColorStateList.valueOf(getControlIconColor())
        prevIcon?.imageTintList = tint
        playPauseIcon?.imageTintList = tint
        nextIcon?.imageTintList = tint
        if (albumArt?.imageTintList != null) {
            albumArt?.imageTintList = tint
        }
    }

    private fun setUpBackground() {
        val pill = inner ?: return

        val cornerRadius = getCornerRadius()
        pill.cornerRadiusPx = cornerRadius
        val canBlur = blurDrawn && isBlurAvailable()
        val opacity = Utilities.boundToRange(LauncherPrefs.HOTSEAT_QSB_OPACITY.get(context), 0, 100)
        val alphaValue = Math.round(255f * opacity / 100f * (if (canBlur) 0.4f else 1f))
        val baseColor = getSurfaceColor()
        val color = Color.argb(
            alphaValue,
            Color.red(baseColor),
            Color.green(baseColor),
            Color.blue(baseColor),
        )

        val backgroundDrawable = PaintDrawable(
            if (canBlur && backdropBlur.isTintOverrideEnabled()) Color.TRANSPARENT else color
        )
        backgroundDrawable.setCornerRadius(cornerRadius)

        val strokeWidth = LauncherPrefs.HOTSEAT_QSB_STROKE_WIDTH.get(context).toFloat()
        if (strokeWidth != 0f) {
            val strokeDrawable = PaintDrawable(Themes.getColorAccent(context))
            strokeDrawable.paint.style = Paint.Style.STROKE
            strokeDrawable.paint.strokeWidth = strokeWidth
            strokeDrawable.setCornerRadius(cornerRadius)
            pill.background = backdropBlur.wrapBackgroundWithRim(
                LayerDrawable(arrayOf<Drawable>(backgroundDrawable, strokeDrawable)),
                cornerRadius,
            )
        } else if (canBlur && !backdropBlur.getResolvedRim().enabled) {
            val strokeDrawable = PaintDrawable(Color.argb(35, 255, 255, 255))
            strokeDrawable.paint.style = Paint.Style.STROKE
            strokeDrawable.paint.strokeWidth = maxOf(1, Utilities.dpToPx(1f)).toFloat()
            strokeDrawable.setCornerRadius(cornerRadius)
            pill.background = backdropBlur.wrapBackgroundWithRim(
                LayerDrawable(arrayOf<Drawable>(backgroundDrawable, strokeDrawable)),
                cornerRadius,
            )
        } else {
            pill.background = backdropBlur.wrapBackgroundWithRim(backgroundDrawable, cornerRadius)
        }
        pill.clipToOutline = cornerRadius > 0f
    }

    internal fun getSurfaceColor(): Int = Themes.getAttrColor(
        context,
        if (LauncherPrefs.DOCK_THEME.get(context)) R.attr.qsbFillColorThemed else R.attr.qsbFillColor,
    )

    internal fun getCornerRadius(): Float =
        (resources.getDimension(R.dimen.compact_search_bar_height) / 2f) *
            (LauncherPrefs.SEARCH_RADIUS_SIZE.get(context) / 100f)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed && blurEnabled) {
            postInvalidate()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            updatePreferences(notifyLayout = false)
            updateIconColors()
            setUpBackground()
            postInvalidate()
        } else {
            inner?.cancelPressEffects()
            hideBlur()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        backdropBlur.onVisibilityAggregated(isVisible)
        if (isVisible) {
            postInvalidate()
        } else {
            inner?.cancelPressEffects()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            postInvalidate()
        }
    }

    override fun setAlpha(alpha: Float) {
        super.setAlpha(alpha)
        updateBlurState()
        if (blurEnabled) {
            invalidate()
        }
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        super.verifyDrawable(who) || backdropBlur.verifyDrawable(who)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isChipActive() || alpha < 0.05f) {
            return false
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchDraw(canvas: Canvas) {
        drawBlur(canvas)
        super.dispatchDraw(canvas)
    }

    private fun drawBlur(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated) return
        if (!canDrawBlur()) {
            hideBlur()
            return
        }
        val pill = inner ?: return
        updateBlurState()

        var left = pill.left
        var top = pill.top
        var right = pill.right
        var bottom = pill.bottom
        var cornerRadius = getCornerRadius()

        val sx = pill.scaleX
        val sy = pill.scaleY
        if (sx != 1f || sy != 1f) {
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val halfW = ((right - left) / 2f) * sx
            val halfH = ((bottom - top) / 2f) * sy
            left = Math.round(cx - halfW)
            top = Math.round(cy - halfH)
            right = Math.round(cx + halfW)
            bottom = Math.round(cy + halfH)
            cornerRadius *= minOf(sx, sy)
        }

        val drew = backdropBlur.draw(canvas, left, top, right, bottom, cornerRadius)
        if (blurDrawn != drew) {
            blurDrawn = drew
            setUpBackground()
        }
    }

    private fun isBlurAvailable(): Boolean =
        blurEnabled &&
            crossWindowBlurEnabled &&
            (backdropBlur.resolveBlurRadiusPx(blurDepth) > 0 ||
                backdropBlur.isTintOverrideEnabled() ||
                backdropBlur.isLiquidGlassActive()) &&
            isHardwareAccelerated

    private fun canDrawBlur(): Boolean {
        val pill = inner ?: return false
        return isBlurAvailable() &&
            isAttachedToWindow &&
            isChipActive() &&
            visibility == VISIBLE &&
            pill.isShown &&
            pill.width > 0 &&
            pill.height > 0 &&
            windowVisibility == VISIBLE &&
            Math.round(255f * Utilities.boundToRange(alpha * pill.alpha, 0f, 1f)) > 0
    }

    private fun updateBlurState() {
        backdropBlur.setEnabled(canDrawBlur())
        val pillAlpha = inner?.alpha ?: 1f
        backdropBlur.setSurfaceAlpha(
            Math.round(255f * Utilities.boundToRange(alpha * pillAlpha, 0f, 1f))
        )
    }

    private fun hideBlur() {
        backdropBlur.setEnabled(false)
        if (blurDrawn) {
            blurDrawn = false
            setUpBackground()
        }
    }

    fun setDotsReveal(dotsReveal: Float) {
        val shown = 1f - Utilities.boundToRange(dotsReveal, 0f, 1f)
        val contentScale = 0.85f + 0.15f * shown

        albumArt?.apply {
            alpha = shown
            scaleX = contentScale
            scaleY = contentScale
        }
        controlsContainer?.apply {
            alpha = shown
            scaleX = contentScale
            scaleY = contentScale
        }
        val interactive = shown > 0.5f
        inner?.isClickable = interactive
        inner?.isLongClickable = interactive
        albumArt?.isClickable = interactive
        albumArt?.isLongClickable = interactive
        prevBtn?.isClickable = interactive
        prevBtn?.isLongClickable = interactive
        playPauseBtn?.isClickable = interactive
        playPauseBtn?.isLongClickable = interactive
        nextBtn?.isClickable = interactive
        nextBtn?.isLongClickable = interactive
    }

    override fun getTranslateDelegate(): MultiTranslateDelegate = translateDelegate

    override fun setReorderBounceScale(scale: Float) {
        scaleForReorderBounce = scale
        super.setScaleX(scale)
        super.setScaleY(scale)
    }

    override fun getReorderBounceScale(): Float = scaleForReorderBounce

    companion object {
        private const val TAG = "HotseatMusicChip"
    }
}

private const val MAX_ART_PX = 128

internal fun MediaMetadata.displayTitle(): String? =
    getString(MediaMetadata.METADATA_KEY_TITLE)
        ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

internal fun MediaMetadata.displayArtist(): String? =
    getString(MediaMetadata.METADATA_KEY_ARTIST)
        ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)

internal fun extractRawArt(metadata: MediaMetadata?): Bitmap? = metadata?.let {
    it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
}

internal fun scaleArtBitmap(source: Bitmap): Bitmap? {
    if (source.isRecycled) return null
    val sw = if (source.config == Bitmap.Config.HARDWARE) {
        source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        source
    }
    val longest = maxOf(sw.width, sw.height)
    if (longest <= MAX_ART_PX) return sw
    val scale = MAX_ART_PX.toFloat() / longest
    val scaled = Bitmap.createScaledBitmap(
        sw,
        (sw.width * scale).toInt().coerceAtLeast(1),
        (sw.height * scale).toInt().coerceAtLeast(1),
        true,
    )
    if (sw !== source && sw !== scaled) {
        sw.recycle()
    }
    return scaled
}
