/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.qsb

import android.animation.ValueAnimator
import android.app.WallpaperColors
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.media.MediaMetadata
import android.media.session.MediaController
import android.util.AttributeSet
import android.util.Pair
import android.view.CrossWindowBlurListeners
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.android.axion.blur.ui.view.AxViewBackdropBlur
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.folder.FolderJellyAnimator
import com.android.launcher3.util.Executors
import com.android.launcher3.util.Themes
import java.util.function.Consumer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class HotseatMusicPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AbstractFloatingView(context, attrs) {

    private val launcher = Launcher.getLauncher(context)
    private lateinit var chip: HotseatMusicChip
    private lateinit var card: ViewGroup
    private lateinit var artSlot: View
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var playButton: MusicProgressButton

    private val margin = resources.getDimensionPixelSize(R.dimen.music_panel_margin)
    private val maxCardWidth = resources.getDimensionPixelSize(R.dimen.music_panel_max_width)
    private val cardRadius = resources.getDimension(R.dimen.music_panel_radius)
    private val artRadius = resources.getDimension(R.dimen.music_panel_art_radius)

    private var hasOrigin = false
    private val pillBounds = Rect()
    private val chipArtBounds = Rect()
    private val startCard = RectF()
    private val startArt = RectF()
    private val endCard = RectF()
    private val endArt = RectF()
    private val currentCard = RectF()
    private val currentArt = RectF()

    private var progress = 0f
    private val spring = SpringAnimation(FloatValueHolder(0f)).apply {
        spring = SpringForce()
        minimumVisibleChange = 0.002f
        addUpdateListener { _, value, _ ->
            progress = value
            applyProgress()
        }
        addEndListener { _, canceled, _, _ -> if (!canceled) onMorphSettled() }
    }

    private val pressWave = HotseatMusicPressWave(this)
    private val jelly = FolderJellyAnimator(this)
    private val blur = AxViewBackdropBlur(this, false)
    private var crossWindowBlurEnabled = false
    private val crossWindowBlurListener = Consumer<Boolean> { enabled ->
        crossWindowBlurEnabled = enabled
        updateBlur()
    }

    private var surfaceColor = Color.WHITE
    private var contentColor = Color.BLACK
    private val clipPath = Path()
    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1, Utilities.dpToPx(1f)).toFloat()
        color = Color.WHITE
    }
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val artMatrix = Matrix()
    private var artBitmap: Bitmap? = null
    private var artShader: BitmapShader? = null
    private var fallbackIcon: Drawable? = null
    private var trackKey: String? = null
    private var accentGeneration = 0

    private val bindRunnable = Runnable { bind() }
    private val mediaListener = Runnable {
        removeCallbacks(bindRunnable)
        post(bindRunnable)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        card = findViewById(R.id.music_panel_card)
        artSlot = findViewById(R.id.music_panel_art)
        titleView = findViewById(R.id.music_panel_track)
        artistView = findViewById(R.id.music_panel_artist)
        playButton = findViewById(R.id.music_panel_play_pause)
    }

    private fun setup(chip: HotseatMusicChip) {
        this.chip = chip
        surfaceColor = ColorUtils.setAlphaComponent(chip.getSurfaceColor(), 255)
        contentColor = ColorUtils.setAlphaComponent(
            Themes.getAttrColor(context, android.R.attr.textColorPrimary), 255)
        blur.setBlurRadiusPx(chip.getBlurDepth())
        blur.setOverlayColor(ColorUtils.setAlphaComponent(surfaceColor, BLUR_TINT_ALPHA))

        artSlot.setOnClickListener {
            chip.openMediaApp(artSlot)
            close(true)
        }
        setUpButton(findViewById(R.id.music_panel_prev)) { button ->
            startPressWave(button)
            chip.skipToPrevious()
        }
        setUpButton(playButton) {
            jelly.playOpenJelly(
                0f, 0f, pivotX = endCard.centerX(), pivotY = endCard.centerY())
            chip.togglePlayPause()
        }
        setUpButton(findViewById(R.id.music_panel_next)) { button ->
            startPressWave(button)
            chip.skipToNext()
        }
        playButton.setColors(contentColor, surfaceColor)
        playButton.setAccentColor(Themes.getColorAccent(context))
    }

    private fun startPressWave(button: View) {
        val bounds = Rect(0, 0, button.width, button.height)
        card.offsetDescendantRectToMyCoords(button, bounds)
        pressWave.start(bounds.exactCenterX(), bounds.exactCenterY(), ::captureContent)
    }

    private fun captureContent(): Bitmap? {
        val width = currentCard.width().roundToInt()
        val height = currentCard.height().roundToInt()
        if (width <= 0 || height <= 0) return null
        val picture = Picture()
        drawContent(picture.beginRecording(width, height), surfaceAlpha())
        picture.endRecording()
        return Bitmap.createBitmap(picture, width, height, Bitmap.Config.HARDWARE)
    }

    private fun setUpButton(button: ImageView, action: (View) -> Unit) {
        button.imageTintList = ColorStateList.valueOf(surfaceColor)
        if (button !== playButton) {
            button.background = ShapeDrawable(OvalShape()).apply { paint.color = contentColor }
        }
        button.foreground = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(surfaceColor, 0x40)),
            null,
            ShapeDrawable(OvalShape()),
        ).apply { setForceSoftware(true) }
        chip.attachPressFeedback(button, button)
        button.setOnClickListener {
            chip.performClickHaptic()
            action(it)
        }
    }

    private fun bind() {
        if (!mIsOpen) return
        val controller = chip.getMediaController()
        if (controller == null) {
            close(true)
            return
        }
        val metadata = chip.getMediaMetadata()
        val title = metadata?.displayTitle()?.takeIf { it.isNotBlank() }
            ?: appLabel(controller.packageName)
        val artist = metadata?.displayArtist().orEmpty()
        titleView.text = title
        artistView.text = artist
        artistView.visibility = if (artist.isBlank()) GONE else VISIBLE

        val playing = chip.isPlaying()
        playButton.setImageResource(
            if (playing) R.drawable.ic_music_chip_pause else R.drawable.ic_music_chip_play)
        playButton.contentDescription = context.getString(
            if (playing) R.string.music_chip_pause else R.string.music_chip_play)
        playButton.setPlayback(
            controller.playbackState,
            metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            playing,
        )
        bindArt(controller, extractRawArt(metadata)?.takeIf { !it.isRecycled }, "$title:$artist")
        invalidate()
    }

    private fun bindArt(controller: MediaController, art: Bitmap?, track: String) {
        if (artBitmap !== art) {
            art?.setHasMipMap(true)
            artBitmap = art
            artShader = art?.let {
                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
        }
        val key = "${controller.packageName}:$track:${art?.width}x${art?.height}"
        if (key == trackKey) return
        trackKey = key
        val generation = ++accentGeneration
        if (art == null) {
            fallbackIcon = loadAppIcon(controller.packageName)
            playButton.setAccentColor(Themes.getColorAccent(context))
            return
        }
        fallbackIcon = null
        Executors.UI_HELPER_EXECUTOR.execute {
            val accent = scaleArtBitmap(art)?.let(::pickAccent)
            Executors.MAIN_EXECUTOR.execute {
                if (generation == accentGeneration) {
                    playButton.setAccentColor(accent ?: Themes.getColorAccent(context))
                }
            }
        }
    }

    private fun pickAccent(bitmap: Bitmap): Int? {
        val colors = WallpaperColors.fromBitmap(bitmap)
        val hsl = FloatArray(3)
        val best = listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor)
            .map { it.toArgb() }
            .maxByOrNull {
                ColorUtils.colorToHSL(it, hsl)
                hsl[1]
            } ?: return null
        ColorUtils.colorToHSL(best, hsl)
        if (hsl[1] < MIN_ACCENT_SATURATION) return null
        hsl[2] = hsl[2].coerceIn(0.45f, 0.65f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun appLabel(packageName: String): CharSequence = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0))
    } catch (e: PackageManager.NameNotFoundException) {
        context.getString(R.string.music_panel_title)
    }

    private fun loadAppIcon(packageName: String): Drawable? = try {
        context.packageManager.getApplicationIcon(packageName)
    } catch (e: PackageManager.NameNotFoundException) {
        context.getDrawable(R.drawable.ic_music_note_24dp)?.mutate()?.apply {
            setTint(contentColor)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        updateOrigin()
        val insets = launcher.dragLayer.insets
        val cardWidth = min(maxCardWidth, width - insets.left - insets.right - margin * 2)
            .coerceAtLeast(0)
        val maxHeight = (cardBottom(height) - insets.top - margin).coerceAtLeast(0)
        val artHeight = (cardWidth * ART_ASPECT).roundToInt()
        measureCard(cardWidth, artHeight)
        val overflow = card.measuredHeight - maxHeight
        if (overflow > 0) {
            measureCard(cardWidth, (artHeight - overflow).coerceAtLeast(0))
        }
        setMeasuredDimension(width, height)
    }

    private fun measureCard(width: Int, artHeight: Int) {
        if (artSlot.layoutParams.height != artHeight) {
            artSlot.layoutParams.height = artHeight
            artSlot.forceLayout()
            card.forceLayout()
        }
        card.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
    }

    private fun cardBottom(height: Int): Int =
        if (pillBounds.isEmpty) height - launcher.dragLayer.insets.bottom - margin
        else pillBounds.bottom

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        updateOrigin()
        val insets = launcher.dragLayer.insets
        val left = insets.left + (r - l - insets.left - insets.right - card.measuredWidth) / 2
        val bottom = cardBottom(b - t)
        card.layout(left, bottom - card.measuredHeight, left + card.measuredWidth, bottom)
        endCard.set(card.left.toFloat(), card.top.toFloat(), card.right.toFloat(),
            card.bottom.toFloat())
        endArt.set(artSlot.left.toFloat(), artSlot.top.toFloat(), artSlot.right.toFloat(),
            artSlot.bottom.toFloat())
        endArt.offset(endCard.left, endCard.top)
        if (hasOrigin) {
            startCard.set(pillBounds)
            startArt.set(chipArtBounds)
        } else {
            artMatrix.setScale(
                DETACHED_SCALE, DETACHED_SCALE, endCard.centerX(), endCard.centerY())
            artMatrix.mapRect(startCard, endCard)
            artMatrix.mapRect(startArt, endArt)
        }
        applyProgress()
    }

    private fun updateOrigin() {
        val pill = chip.getPillView()
        val art = chip.getAlbumArtView()
        hasOrigin = pill != null && art != null && pill.isShown && pill.width > 0
        if (!hasOrigin) return
        launcher.dragLayer.getDescendantRectRelativeToSelf(pill, pillBounds)
        launcher.dragLayer.getDescendantRectRelativeToSelf(art, chipArtBounds)
    }

    private fun surfaceAlpha(): Float =
        (if (hasOrigin) progress / HANDOFF else progress).coerceIn(0f, 1f)

    private fun applyProgress() {
        lerp(startCard, endCard, currentCard)
        lerp(startArt, endArt, currentArt)
        card.translationX = currentCard.centerX() - endCard.centerX()
        card.translationY = currentCard.bottom - endCard.bottom
        card.alpha = ((progress - CONTENT_DELAY) / (1f - CONTENT_DELAY)).coerceIn(0f, 1f)
        chip.setMorphAlpha(if (hasOrigin) 1f - surfaceAlpha() else 1f)
        updateBlur()
    }

    private fun lerp(from: RectF, to: RectF, out: RectF) {
        out.set(
            Utilities.mapRange(progress, from.left, to.left),
            Utilities.mapRange(progress, from.top, to.top),
            Utilities.mapRange(progress, from.right, to.right),
            Utilities.mapRange(progress, from.bottom, to.bottom),
        )
    }

    private fun canBlur(): Boolean = chip.isBlurEnabled() && crossWindowBlurEnabled &&
        (blur.resolveBlurRadiusPx(chip.getBlurDepth()) > 0f || blur.isTintOverrideEnabled() ||
            blur.isLiquidGlassActive())

    private fun updateBlur() {
        blur.setAlpha((255 * surfaceAlpha()).roundToInt())
        blur.setEnabled(isAttachedToWindow && surfaceAlpha() > 0f && canBlur())
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val alpha = surfaceAlpha()
        if (alpha == 0f || currentCard.isEmpty) return
        val startRadius = if (hasOrigin) chip.getCornerRadius() else cardRadius
        val radius = Utilities.mapRange(progress, startRadius, cardRadius)
            .coerceIn(0f, min(currentCard.width(), currentCard.height()) / 2f)

        val blurred = canvas.isHardwareAccelerated && blur.isEnabled() && blur.draw(
            canvas,
            currentCard.left.roundToInt(),
            currentCard.top.roundToInt(),
            currentCard.right.roundToInt(),
            currentCard.bottom.roundToInt(),
            radius,
        )
        if (!blurred) {
            surfacePaint.color = surfaceColor
            surfacePaint.alpha = (255 * alpha).roundToInt()
            canvas.drawRoundRect(currentCard, radius, radius, surfacePaint)
        } else if (!blur.getResolvedRim().enabled) {
            strokePaint.alpha = (RIM_ALPHA * alpha).roundToInt()
            canvas.drawRoundRect(currentCard, radius, radius, strokePaint)
        }

        val save = canvas.save()
        clipPath.rewind()
        clipPath.addRoundRect(currentCard, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.translate(currentCard.left, currentCard.top)
        pressWave.dispatchDraw(
            canvas = canvas,
            width = currentCard.width().roundToInt(),
            height = currentCard.height().roundToInt(),
            density = resources.displayMetrics.density,
            cornerRadiusPx = radius,
        ) { target -> drawContent(target, alpha) }
        canvas.restoreToCount(save)
    }

    private fun drawContent(canvas: Canvas, alpha: Float) {
        val save = canvas.save()
        canvas.translate(-currentCard.left, -currentCard.top)
        drawArt(canvas, alpha)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawArt(canvas: Canvas, alpha: Float) {
        if (currentArt.isEmpty) return
        val maxRadius = min(currentArt.width(), currentArt.height()) / 2f
        val startRadius = if (hasOrigin) startArt.height() / 2f else artRadius
        val radius = Utilities.mapRange(progress, startRadius, artRadius).coerceIn(0f, maxRadius)
        val bitmap = artBitmap
        val shader = artShader
        if (bitmap != null && shader != null && !bitmap.isRecycled) {
            val scale = max(currentArt.width() / bitmap.width, currentArt.height() / bitmap.height)
            artMatrix.setScale(scale, scale)
            artMatrix.postTranslate(
                currentArt.centerX() - bitmap.width * scale / 2f,
                currentArt.centerY() - bitmap.height * scale / 2f,
            )
            shader.setLocalMatrix(artMatrix)
            artPaint.shader = shader
            artPaint.alpha = (255 * alpha).roundToInt()
            canvas.drawRoundRect(currentArt, radius, radius, artPaint)
            return
        }
        artPaint.shader = null
        artPaint.color = contentColor
        artPaint.alpha = (PLACEHOLDER_ALPHA * alpha).roundToInt()
        canvas.drawRoundRect(currentArt, radius, radius, artPaint)
        fallbackIcon?.let {
            val half = maxRadius * Utilities.mapRange(progress, 1f, FALLBACK_ICON_FRACTION)
            it.setBounds(
                (currentArt.centerX() - half).roundToInt(),
                (currentArt.centerY() - half).roundToInt(),
                (currentArt.centerX() + half).roundToInt(),
                (currentArt.centerY() + half).roundToInt(),
            )
            it.alpha = (255 * alpha).roundToInt()
            it.draw(canvas)
        }
    }

    private fun open() {
        mIsOpen = true
        chip.setMediaChangedListener(mediaListener)
        bind()
        if (isLaidOut) startOpening() else post { startOpening() }
    }

    private fun startOpening() {
        if (mIsOpen) animateTo(1f)
    }

    private fun animateTo(target: Float) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            spring.cancel()
            progress = target
            applyProgress()
            onMorphSettled()
            return
        }
        spring.spring.apply {
            stiffness = if (target == 1f) OPEN_STIFFNESS else CLOSE_STIFFNESS
            dampingRatio = if (target == 1f) OPEN_DAMPING else CLOSE_DAMPING
        }
        if (!spring.isRunning) spring.setStartValue(progress)
        spring.animateToFinalPosition(target)
    }

    private fun onMorphSettled() {
        if (mIsOpen) announceAccessibilityChanges() else removeFromHost()
    }

    override fun handleClose(animate: Boolean) {
        if (!mIsOpen && animate) return
        mIsOpen = false
        if (!animate) {
            removeFromHost()
            return
        }
        pressWave.cancel()
        requestLayout()
        animateTo(0f)
    }

    private fun removeFromHost() {
        spring.cancel()
        val host = parent as? ViewGroup ?: return
        announceAccessibilityChanges()
        host.removeView(this)
    }

    override fun isOfType(type: Int): Boolean = (type and TYPE_MUSIC_PANEL) != 0

    override fun getAccessibilityTarget(): Pair<View, String> = Pair.create(
        this,
        context.getString(if (mIsOpen) R.string.music_panel_title else R.string.music_panel_closed),
    )

    override fun getAccessibilityInitialFocusView(): View = playButton

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!mIsOpen && ev.actionMasked == MotionEvent.ACTION_DOWN) return false
        return super.dispatchTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) close(true)
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blur.setOnCustomizationChangedListener(Runnable { updateBlur() })
        blur.onAttachedToWindow()
        crossWindowBlurEnabled = CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled
        CrossWindowBlurListeners.getInstance()
            .addListener(context.mainExecutor, crossWindowBlurListener)
    }

    override fun onDetachedFromWindow() {
        mIsOpen = false
        spring.cancel()
        pressWave.cancel()
        jelly.reset()
        accentGeneration++
        removeCallbacks(bindRunnable)
        chip.setMediaChangedListener(null)
        chip.setMorphAlpha(1f)
        CrossWindowBlurListeners.getInstance().removeListener(crossWindowBlurListener)
        blur.setOnCustomizationChangedListener(null)
        blur.onDetachedFromWindow()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        blur.onVisibilityAggregated(isVisible)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) post { close(false) }
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        super.verifyDrawable(who) || blur.verifyDrawable(who)

    companion object {
        private const val ART_ASPECT = 0.7f
        private const val HANDOFF = 0.08f
        private const val CONTENT_DELAY = 0.45f
        private const val DETACHED_SCALE = 0.92f
        private const val BLUR_TINT_ALPHA = 0x99
        private const val RIM_ALPHA = 35
        private const val PLACEHOLDER_ALPHA = 0x1F
        private const val FALLBACK_ICON_FRACTION = 0.5f
        private const val MIN_ACCENT_SATURATION = 0.15f
        private const val OPEN_STIFFNESS = 320f
        private const val OPEN_DAMPING = 0.8f
        private const val CLOSE_STIFFNESS = 420f
        private const val CLOSE_DAMPING = 1f

        fun show(chip: HotseatMusicChip) {
            if (chip.getMediaController() == null) return
            val launcher = Launcher.getLauncher(chip.context)
            val existing = getAnyView<HotseatMusicPanel>(launcher, TYPE_MUSIC_PANEL)
            if (existing != null) {
                if (!existing.isOpen) existing.open()
                return
            }
            closeAllOpenViews(launcher)
            val panel = launcher.layoutInflater.inflate(
                R.layout.hotseat_music_panel, launcher.dragLayer, false) as HotseatMusicPanel
            panel.setup(chip)
            panel.open()
            launcher.dragLayer.addView(panel)
        }
    }
}
