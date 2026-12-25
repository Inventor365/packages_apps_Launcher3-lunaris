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

package com.android.launcher3.folder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.FloatProperty
import android.util.Property
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
import com.android.launcher3.BubbleTextView
import com.android.launcher3.LauncherAnimUtils.SCALE_PROPERTY
import com.android.launcher3.anim.SpringAnimationBuilder
import com.android.launcher3.apppairs.AppPairIcon
import com.android.launcher3.folder.ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW
import kotlin.math.abs

/** Holder for Animators created from [FolderAnimationSpringBuilderManager] */
class FolderSpringAnimatorSet(val animatorSet: AnimatorSet) {

    fun start() {
        animatorSet.start()
    }

    companion object Factory {
        private const val FOLDER_NAME_ALPHA_DURATION = 32
        private const val LARGE_FOLDER_FOOTER_DURATION = 128
        private const val STIFFNESS_SHAPE_POSITION = 380f
        private const val DAMPING_SHAPE_POSITION = 0.8f
        private const val STIFFNESS_ALPHA = 1600f
        private const val DAMPING_ALPHA = 0.9f
        private const val STIFFNESS_ROTATION_OPEN = 1600f
        private const val DAMPING_ROTATION = 1f
        private const val MIN_VISIBLE_CHANGE_DEGREES = 0.1f

        /**
         * Factory method to take data calculated from [FolderAnimationSpringBuilderManager], and
         * create a [FolderSpringAnimatorSet] with [SpringAnimationBuilder].
         */
        fun build(
            folder: Folder,
            folderAnimData: FolderAnimationData,
            clipRevealData: ClipRevealData,
            iconAnimData: List<IconAnimationData>,
        ): FolderSpringAnimatorSet {
            val animatorSet = AnimatorSet()
            setupFolder(folder, folderAnimData)
            folder.setLastAnimationTravel(folderAnimData.xDistance, folderAnimData.yDistance)
            addFolderScaleAndTranslateAnimators(folder, animatorSet, folderAnimData, clipRevealData)
            addClipRevealAnimators(folder, animatorSet, clipRevealData)
            addAlphaAndColorAnimators(folder, animatorSet, folderAnimData)
            iconAnimData.forEach { addContentIconAnimators(folder.context, animatorSet, it) }
            return FolderSpringAnimatorSet(animatorSet)
        }

        private fun playSpringAnimation(
            context: Context,
            animatorSet: AnimatorSet,
            isOpening: Boolean,
            startDelay: Int,
            stiffness: Float,
            damping: Float,
            startValue: Float,
            endValue: Float,
            minVisibleChange: Float,
            property: Property<View, Float>,
            view: View,
        ): ValueAnimator {
            val animatorBuilder =
                SpringAnimationBuilder(context)
                    .setStiffness(stiffness)
                    .setDampingRatio(damping)
                    .setStartValue(if (isOpening) startValue else endValue)
                    .setEndValue(if (isOpening) endValue else startValue)
                    .setMinimumVisibleChange(minVisibleChange)

            val animator =
                animatorBuilder.build(view, property as FloatProperty<View>).apply {
                    setStartDelay(startDelay.toLong())
                }
            animatorSet.play(animator)
            return animator
        }

        private fun setupFolder(folder: Folder, folderAnimationData: FolderAnimationData) {
            folder.folderIcon.previewItemManager.recomputePreviewDrawingParams()
            folder.apply {
                pivotX = 0f
                pivotY = 0f
            }
            folder.content.apply {
                scaleX = folderAnimationData.startScale
                scaleY = folderAnimationData.startScale
                pivotX = 0f
                pivotY = 0f
            }
            folder.mFooter.apply {
                scaleX = folderAnimationData.startScale
                scaleY = folderAnimationData.startScale
                pivotX = 0f
                pivotY = 0f
            }
        }

        private fun addFolderScaleAndTranslateAnimators(
            folder: Folder,
            animatorSet: AnimatorSet,
            animationData: FolderAnimationData,
            clipRevealData: ClipRevealData,
        ) {
            val isOpening = animationData.isOpening
            playSpringAnimation(
                context = folder.context,
                animatorSet = animatorSet,
                isOpening = isOpening,
                startDelay = 0,
                stiffness = STIFFNESS_SHAPE_POSITION,
                damping = DAMPING_SHAPE_POSITION,
                startValue = animationData.xDistance,
                endValue = 0f,
                minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                property = View.TRANSLATION_X,
                view = folder,
            )
            playSpringAnimation(
                context = folder.context,
                animatorSet = animatorSet,
                isOpening = isOpening,
                startDelay = 0,
                stiffness = STIFFNESS_SHAPE_POSITION,
                damping = DAMPING_SHAPE_POSITION,
                startValue = animationData.yDistance,
                endValue = 0f,
                minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                property = View.TRANSLATION_Y,
                view = folder,
            )
            val iconRotation = folder.folderIcon.rotation
            if (iconRotation != 0f) {
                folder.pivotX = clipRevealData.backgroundStartRect.exactCenterX()
                folder.pivotY = clipRevealData.backgroundStartRect.exactCenterY()
                playSpringAnimation(
                    context = folder.context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = 0,
                    stiffness =
                        if (isOpening) STIFFNESS_ROTATION_OPEN else STIFFNESS_SHAPE_POSITION,
                    damping = DAMPING_ROTATION,
                    startValue = iconRotation,
                    endValue = 0f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_DEGREES,
                    property = View.ROTATION,
                    view = folder,
                )
            }
            val contentScaleAnimator =
                playSpringAnimation(
                    context = folder.context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = 0,
                    stiffness = STIFFNESS_SHAPE_POSITION,
                    damping = DAMPING_SHAPE_POSITION,
                    startValue = animationData.initialFolderScale,
                    endValue = 1f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_SCALE,
                    property = SCALE_PROPERTY,
                    view = folder.content,
                )
            attachJellyTrigger(
                folder = folder,
                animatorSet = animatorSet,
                contentScaleAnimator = contentScaleAnimator,
                animationData = animationData,
                clipRevealData = clipRevealData,
            )
            playSpringAnimation(
                context = folder.context,
                animatorSet = animatorSet,
                isOpening = isOpening,
                startDelay = 0,
                stiffness = STIFFNESS_SHAPE_POSITION,
                damping = DAMPING_SHAPE_POSITION,
                startValue = animationData.initialFolderScale,
                endValue = 1f,
                minVisibleChange = MIN_VISIBLE_CHANGE_SCALE,
                property = SCALE_PROPERTY,
                view = folder.mFooter,
            )
            // Translate the footer so that it tracks the bottom of the content.
            playSpringAnimation(
                context = folder.context,
                animatorSet = animatorSet,
                isOpening = isOpening,
                startDelay = 0,
                stiffness = STIFFNESS_SHAPE_POSITION,
                damping = DAMPING_SHAPE_POSITION,
                startValue = -(animationData.contentHeightDifference),
                endValue = 0f,
                minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                property = View.TRANSLATION_Y,
                view = folder.mFooter,
            )

            // Animate the elevation midway so that the shadow is not noticeable in the background.
            val midDuration = animationData.defaultDuration / 2
            playSpringAnimation(
                context = folder.context,
                animatorSet = animatorSet,
                isOpening = isOpening,
                startDelay = if (animationData.isOpening) midDuration else 0,
                stiffness = STIFFNESS_SHAPE_POSITION,
                damping = DAMPING_SHAPE_POSITION,
                startValue = -folder.elevation,
                endValue = 0f,
                minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                property = View.TRANSLATION_Z,
                view = folder,
            )
            // store clip variables
            animatorSet.addListener(
                FolderOpenCloseAnimationListener(folder, animationData.isOpening)
            )
        }

        private fun attachJellyTrigger(
            folder: Folder,
            animatorSet: AnimatorSet,
            contentScaleAnimator: ValueAnimator,
            animationData: FolderAnimationData,
            clipRevealData: ClipRevealData,
        ) {
            val isOpening = animationData.isOpening
            val scaleSpan = 1f - animationData.initialFolderScale
            val useScaleProgress = abs(scaleSpan) > 0.01f
            val trigger =
                object : AnimatorListenerAdapter(), ValueAnimator.AnimatorUpdateListener {
                    private var triggered = false
                    private var cancelled = false

                    override fun onAnimationUpdate(anim: ValueAnimator) {
                        if (triggered || cancelled) return
                        if (isOpening) {
                            val reached =
                                if (useScaleProgress) {
                                    (folder.content.scaleX - animationData.initialFolderScale) /
                                        scaleSpan >= FolderJellyAnimator.OPEN_TRIGGER_PROGRESS
                                } else {
                                    anim.animatedFraction >=
                                        FolderJellyAnimator.SPRING_OPEN_FALLBACK_FRACTION
                                }
                            if (reached) {
                                triggered = true
                                folder.playOpenJelly(animationData.xDistance, animationData.yDistance)
                            }
                        } else {
                            val reached =
                                if (useScaleProgress) {
                                    (1f - folder.content.scaleX) / scaleSpan >=
                                        FolderJellyAnimator.SPRING_CLOSE_IMPACT_PROGRESS
                                } else {
                                    anim.animatedFraction >=
                                        FolderJellyAnimator.SPRING_CLOSE_FALLBACK_FRACTION
                                }
                            if (reached) {
                                triggered = true
                                folder.playCloseImpactJelly(
                                    animationData.xDistance,
                                    animationData.yDistance,
                                    clipRevealData.backgroundStartRect.exactCenterX(),
                                    clipRevealData.backgroundStartRect.exactCenterY(),
                                )
                            }
                        }
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (isOpening && !triggered && !cancelled) {
                            triggered = true
                            folder.playOpenJelly(animationData.xDistance, animationData.yDistance)
                        }
                    }
                }
            contentScaleAnimator.addUpdateListener(trigger)
            animatorSet.addListener(trigger)
        }

        private fun addAlphaAndColorAnimators(
            folder: Folder,
            animatorSet: AnimatorSet,
            animationData: FolderAnimationData,
        ) {
            with(folder) {
                val folderBackground = folder.background as GradientDrawable
                // Set up the Folder background.
                val isOpening = animationData.isOpening
                val initialColor = folderIcon.previewBackgroundColor
                val finalColor = folder.expandedBackgroundColor
                folderBackground.mutate()
                folderBackground.setColor(if (isOpening) initialColor else finalColor)
                // TODO: convert to spring animation?
                val backgroundAnimator =
                    ObjectAnimator.ofArgb(
                            folderBackground,
                            "color",
                            if (isOpening) initialColor else finalColor,
                            if (isOpening) finalColor else initialColor,
                        )
                        .apply { duration = animationData.defaultDuration.toLong() }
                folder.animateBlurWith(backgroundAnimator, isOpening)
                animatorSet.play(backgroundAnimator)

                val footerAlphaDuration: Int
                var footerStartDelay = 0
                val isLargeFolder = folder.itemCount > MAX_NUM_ITEMS_IN_PREVIEW
                if (isLargeFolder) {
                    if (isOpening) {
                        folder.mFooter.alpha = 0f
                        footerAlphaDuration = LARGE_FOLDER_FOOTER_DURATION
                        footerStartDelay = animationData.defaultDuration - footerAlphaDuration
                    }
                }

                playSpringAnimation(
                    context = folder.context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = if (animationData.isOpening) footerStartDelay else 0,
                    stiffness = STIFFNESS_ALPHA,
                    damping = DAMPING_ALPHA,
                    startValue = 0f,
                    endValue = 1f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_ALPHA,
                    property = View.ALPHA,
                    view = mFooter,
                )
                // Fade in the folder name, as the text can overlap the icons when grid size is
                // small.
                folder.folderName.alpha = if (animationData.isOpening) 0f else 1f
                playSpringAnimation(
                    context = folder.context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = if (animationData.isOpening) FOLDER_NAME_ALPHA_DURATION else 0,
                    stiffness = STIFFNESS_ALPHA,
                    damping = DAMPING_ALPHA,
                    startValue = 0f,
                    endValue = 1f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_ALPHA,
                    property = View.ALPHA,
                    view = folderName,
                )
            }
        }

        private fun addClipRevealAnimators(
            folder: Folder,
            animatorSet: AnimatorSet,
            revealData: ClipRevealData,
        ) {
            with(revealData) {
                // Create reveal animator for the folder background
                animatorSet.play(
                    shapeDelegate.createRevealAnimator(
                        folder,
                        backgroundStartRect,
                        backgroundEndRect,
                        finalRadius,
                        !isOpening,
                    )
                )
                // animated contents of folder with the folder background
                animatorSet.play(
                    shapeDelegate.createRevealAnimator(
                        folder.content,
                        contentStart,
                        contentEnd,
                        finalRadius,
                        !isOpening,
                    )
                )
            }
        }

        /**
         * Gets the [BubbleTextView] from an icon. In some cases the BubbleTextView is the whole
         * icon itself, while in others it is contained within the view and only serves to store the
         * title text.
         */
        private fun getBubbleTextView(v: View): BubbleTextView {
            return if (v is AppPairIcon) v.titleTextView else (v as BubbleTextView)
        }

        private fun addContentIconAnimators(
            context: Context,
            animatorSet: AnimatorSet,
            iconData: IconAnimationData,
        ) {
            with(iconData) {
                val titleText = getBubbleTextView(icon)
                if (isOpening) {
                    titleText.setTextVisibility(false)
                }
                val anim =
                    titleText.createTextAlphaAnimator(isOpening).apply {
                        startDelay = (if (isOpening) iconDelay + 100 else iconDelay).toLong()
                    }
                animatorSet.play(anim)
                if (!itemsInPreview.contains(icon)) {
                    playSpringAnimation(
                        context = context,
                        animatorSet = animatorSet,
                        isOpening = isOpening,
                        startDelay = iconDelay,
                        stiffness = STIFFNESS_ALPHA,
                        damping = DAMPING_ALPHA,
                        startValue = 0f,
                        endValue = 1f,
                        minVisibleChange = MIN_VISIBLE_CHANGE_ALPHA,
                        property = View.ALPHA,
                        view = icon,
                    )
                }
                playSpringAnimation(
                    context = context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = iconDelay,
                    stiffness = STIFFNESS_SHAPE_POSITION,
                    damping = DAMPING_SHAPE_POSITION,
                    startValue = xDistance,
                    endValue = 0f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                    property = View.TRANSLATION_X,
                    view = icon,
                )
                playSpringAnimation(
                    context = context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = iconDelay,
                    stiffness = STIFFNESS_SHAPE_POSITION,
                    damping = DAMPING_SHAPE_POSITION,
                    startValue = yDistance,
                    endValue = 0f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_PIXELS,
                    property = View.TRANSLATION_Y,
                    view = icon,
                )
                playSpringAnimation(
                    context = context,
                    animatorSet = animatorSet,
                    isOpening = isOpening,
                    startDelay = iconDelay,
                    stiffness = STIFFNESS_SHAPE_POSITION,
                    damping = DAMPING_SHAPE_POSITION,
                    startValue = initialIconScale,
                    endValue = 1f,
                    minVisibleChange = MIN_VISIBLE_CHANGE_SCALE,
                    property = SCALE_PROPERTY,
                    view = icon,
                )
                animatorSet.addListener(
                    getIconAnimatorListener(
                        icon = icon,
                        xDistance = xDistance,
                        yDistance = yDistance,
                        initialScale = initialIconScale,
                        itemsInPreview = itemsInPreview,
                        isOpening = isOpening,
                    )
                )
            }
        }

        private fun getIconAnimatorListener(
            icon: View,
            xDistance: Float,
            yDistance: Float,
            initialScale: Float,
            itemsInPreview: List<View>,
            isOpening: Boolean,
        ) =
            object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    super.onAnimationStart(animation)
                    // Necessary to initialize values here because of the start delay.
                    if (isOpening) {
                        icon.translationX = xDistance
                        icon.translationY = yDistance
                        icon.scaleX = initialScale
                        icon.scaleY = initialScale
                        if (!itemsInPreview.contains(icon)) {
                            icon.alpha = 0f
                        }
                    }
                }

                override fun onAnimationEnd(animation: Animator) {
                    super.onAnimationEnd(animation)
                    icon.translationX = 0.0f
                    icon.translationY = 0.0f
                    icon.scaleX = 1f
                    icon.scaleY = 1f
                    if (!itemsInPreview.contains(icon)) {
                        icon.alpha = 1f
                    }
                }
            }
    }
}
