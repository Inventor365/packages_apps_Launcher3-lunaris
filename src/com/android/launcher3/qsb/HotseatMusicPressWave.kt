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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.hypot
import kotlin.math.max

class HotseatMusicPressWave(private val host: View) {

    private var animator: ValueAnimator? = null
    private var seconds: Float = 0f
    private var alpha: Float = 1f
    private var originX: Float = 0f
    private var originY: Float = 0f

    private var hasTail: Boolean = false
    private var tailOriginX: Float = 0f
    private var tailOriginY: Float = 0f
    private var tailStartSeconds: Float = 0f

    private var previousBitmap: Bitmap? = null
    private var contentNodesActive: Boolean = false

    private var contentNode: RenderNode? = null
    private var liveNode: RenderNode? = null
    private var prevNode: RenderNode? = null

    private var liveContentShader: RuntimeShader? = null
    private var prevContentShader: RuntimeShader? = null
    private var glowShader: RuntimeShader? = null
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shaderFailed: Boolean = false

    var isRunning: Boolean = false
        private set

    fun start(originX: Float, originY: Float, capturePrevious: () -> Bitmap?) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        if (isRunning && seconds < MIN_RETRIGGER_SECONDS) return

        val nextHasTail = isRunning
        val nextTailX = this.originX
        val nextTailY = this.originY
        val nextTailSec = this.seconds

        animator?.cancel()
        releaseContentResources()

        this.originX = originX
        this.originY = originY
        this.hasTail = nextHasTail
        this.tailOriginX = nextTailX
        this.tailOriginY = nextTailY
        this.tailStartSeconds = nextTailSec
        this.seconds = 0f
        this.alpha = 1f
        this.previousBitmap = capturePrevious()
        this.isRunning = true

        val anim = ValueAnimator.ofFloat(0f, DURATION_SECONDS).apply {
            duration = (DURATION_SECONDS * 1000f).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                seconds = it.animatedValue as Float
                if (seconds >= CONTENT_SETTLED_SECONDS) {
                    releaseContentResources()
                }
                host.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled && animator === animation) {
                        reset()
                        host.invalidate()
                    }
                }
            })
        }
        animator = anim
        anim.start()
        host.invalidate()
    }

    fun cancel() {
        animator?.cancel()
        reset()
    }

    private fun reset() {
        animator = null
        isRunning = false
        seconds = 0f
        hasTail = false
        releaseContentResources()
    }

    private fun releaseContentResources() {
        previousBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        previousBitmap = null
        if (contentNodesActive) {
            contentNode?.discardDisplayList()
            liveNode?.discardDisplayList()
            prevNode?.discardDisplayList()
            contentNodesActive = false
        }
    }

    fun dispatchDraw(
        canvas: Canvas,
        width: Int,
        height: Int,
        density: Float,
        cornerRadiusPx: Float,
        drawChildren: (Canvas) -> Unit,
    ) {
        if (!isRunning || width <= 0 || height <= 0 || !canvas.isHardwareAccelerated || !prepare()) {
            drawChildren(canvas)
            return
        }

        if (seconds < CONTENT_SETTLED_SECONDS) {
            drawWaveContent(canvas, width, height, density, drawChildren)
        } else {
            drawChildren(canvas)
        }
        drawWaveGlow(canvas, width, height, density, cornerRadiusPx)
    }

    private fun drawWaveContent(
        canvas: Canvas,
        width: Int,
        height: Int,
        density: Float,
        drawChildren: (Canvas) -> Unit,
    ) {
        val liveShader = liveContentShader ?: return drawChildren(canvas)
        val prevShader = prevContentShader ?: return drawChildren(canvas)

        val content = contentNode ?: RenderNode("MusicChipContent").also { contentNode = it }
        val live = liveNode ?: RenderNode("MusicChipLive").also { liveNode = it }
        val prev = prevNode ?: RenderNode("MusicChipPrev").also { prevNode = it }
        contentNodesActive = true

        val prevBmp = previousBitmap?.takeIf {
            !it.isRecycled && it.width == width && it.height == height
        }

        content.setPosition(0, 0, width, height)
        val contentRec = content.beginRecording(width, height)
        drawChildren(contentRec)
        content.endRecording()

        liveShader.updateWave(width, height, density, originX, originY, seconds, alpha)
        liveShader.setFloatUniform("uSide", if (prevBmp == null) 0f else -1f)
        live.setPosition(0, 0, width, height)
        live.setRenderEffect(RenderEffect.createRuntimeShaderEffect(liveShader, "uContent"))
        val liveRec = live.beginRecording(width, height)
        liveRec.drawRenderNode(content)
        live.endRecording()
        canvas.drawRenderNode(live)

        if (prevBmp != null) {
            prevShader.updateWave(width, height, density, originX, originY, seconds, alpha)
            prevShader.setFloatUniform("uSide", 1f)
            prev.setPosition(0, 0, width, height)
            prev.setRenderEffect(RenderEffect.createRuntimeShaderEffect(prevShader, "uContent"))
            val prevRec = prev.beginRecording(width, height)
            prevRec.drawBitmap(prevBmp, 0f, 0f, null)
            prev.endRecording()
            canvas.drawRenderNode(prev)
        }
    }

    private fun drawWaveGlow(
        canvas: Canvas,
        width: Int,
        height: Int,
        density: Float,
        cornerRadiusPx: Float,
    ) {
        val shader = glowShader ?: return
        val clampedRadius = minOf(cornerRadiusPx, minOf(width, height) / 2f)
        shader.setFloatUniform("uRadius", clampedRadius)

        if (hasTail) {
            val tailSec = tailStartSeconds + seconds
            if (tailSec < DURATION_SECONDS) {
                shader.updateWave(width, height, density, tailOriginX, tailOriginY, tailSec, alpha)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
            }
        }

        shader.updateWave(width, height, density, originX, originY, seconds, alpha)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
    }

    private fun RuntimeShader.updateWave(
        width: Int,
        height: Int,
        density: Float,
        ox: Float,
        oy: Float,
        timeSec: Float,
        alphaVal: Float,
    ) {
        val w = width.toFloat()
        val h = height.toFloat()
        setFloatUniform("uSize", w, h)
        setFloatUniform("uOrigin", ox, oy)
        setFloatUniform("uReach", hypot(max(ox, w - ox), max(oy, h - oy)))
        setFloatUniform("uDensity", density)
        setFloatUniform("uTime", timeSec)
        setFloatUniform("uAlpha", alphaVal)
    }

    private fun prepare(): Boolean {
        if (shaderFailed) return false
        if (liveContentShader != null && prevContentShader != null && glowShader != null) {
            return true
        }
        return try {
            liveContentShader = RuntimeShader(CONTENT_SHADER)
            prevContentShader = RuntimeShader(CONTENT_SHADER)
            glowShader = RuntimeShader(GLOW_SHADER).also { glowPaint.shader = it }
            true
        } catch (e: RuntimeException) {
            shaderFailed = true
            Log.w(TAG, "Could not compile music chip press wave shaders", e)
            false
        }
    }

    companion object {
        private const val TAG = "HotseatMusicPressWave"
        private const val DURATION_SECONDS = 2.2f
        private const val CONTENT_SETTLED_SECONDS = 1.38f
        private const val MIN_RETRIGGER_SECONDS = 0.35f

        private const val WAVE_COMMON =
            """
            uniform float2 uSize;
            uniform float2 uOrigin;
            uniform float uReach;
            uniform float uDensity;
            uniform float uTime;
            uniform float uAlpha;

            float waveFront() {
                float t = clamp((uTime - 0.5) / 0.62, 0.0, 1.0);
                float eased = t * t * (3.0 - 2.0 * t);
                return mix(18.0 * uDensity, uReach + 60.0 * uDensity, mix(t, eased, 0.5));
            }

            float waveStrength() {
                return smoothstep(0.46, 0.66, uTime) * (1.0 - smoothstep(1.04, 1.26, uTime));
            }
            """

        private const val CONTENT_SHADER =
            """
            uniform shader uContent;
            uniform float uSide;
            $WAVE_COMMON

            half4 main(float2 xy) {
                float2 ray = xy - uOrigin;
                float dist = max(length(ray), 0.001);
                float2 dir = ray / dist;
                float s = (dist - waveFront()) / uDensity;
                float strength = waveStrength() * uAlpha;

                float ahead = uAlpha * smoothstep(0.12, 0.45, uTime) * smoothstep(-10.0, 20.0, s)
                    * (1.0 - smoothstep(1.0, 1.15, uTime));
                float crest = exp(-s * s / 1100.0) * strength;
                float behind = 1.0 - smoothstep(-14.0, 20.0, s);
                float settle = uAlpha * behind * smoothstep(-210.0, -50.0, s) * smoothstep(0.46, 0.66, uTime)
                    * (1.0 - smoothstep(1.0, 1.38, uTime));

                float blur = max(crest, settle) * 10.0 * uDensity;
                float split = (ahead * mix(2.6, 1.3, smoothstep(0.0, 170.0, s)) + crest * 5.0
                    + settle * 3.5) * uDensity;
                float2 p = xy - dir * crest * 12.0 * uDensity;
                p.x += (xy.y - uOrigin.y) * 0.04 * ahead;
                float hidden = clamp(settle * 1.35, 0.0, 1.0) * strength;

                half4 color = half4(0.0);
                half3 total = half3(0.0);
                float alpha = 0.0;
                for (int i = 0; i < 13; i++) {
                    float k = float(i) / 12.0;
                    float angle = float(i) * 2.39996;
                    float2 disc = float2(cos(angle), sin(angle)) * sqrt(k) * blur;
                    float2 at = clamp(p + disc + float2((k - 0.5) * 2.0 * split, 0.0), float2(0.5),
                        uSize - 0.5);
                    half4 c = uContent.eval(at);
                    half3 w = half3(
                        half(smoothstep(0.35, 0.85, k) + 0.02),
                        half(1.0 - smoothstep(0.1, 0.5, abs(k - 0.5)) + 0.02),
                        half(1.0 - smoothstep(0.15, 0.65, k) + 0.02));
                    color.rgb += c.rgb * w;
                    total += w;
                    alpha += float(c.a) / 13.0;
                }
                color.rgb /= total;
                color.a = half(clamp(max(alpha, float(max(color.r, max(color.g, color.b)))), 0.0, 1.0));

                float old = smoothstep(-14.0, 14.0, s) * uAlpha;
                float keep = uSide > 0.5 ? old : (uSide < -0.5 ? 1.0 - old : 1.0);
                return color * half(keep * (1.0 - hidden * 0.92));
            }
            """

        private const val GLOW_SHADER =
            """
            uniform float uRadius;
            $WAVE_COMMON

            float bell(float x) {
                return exp(-x * x);
            }

            float hash(float2 p) {
                return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
            }

            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
                    mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
            }

            half4 main(float2 xy) {
                float2 ray = xy - uOrigin;
                float dist = length(ray);
                float wobble = noise(xy / (95.0 * uDensity) + uTime * 1.1) - 0.5;
                float front = waveFront();
                float s = (dist - front) / uDensity + wobble * 34.0;
                float strength = waveStrength();
                float side = smoothstep(-0.45, 0.45, ray.x / max(front, 60.0 * uDensity) + wobble * 0.4);

                float3 outer = mix(float3(0.86, 0.30, 0.54), float3(0.86, 0.50, 0.26), side);
                outer = mix(outer, float3(0.62, 0.44, 0.80), bell((side - 0.5) / 0.2) * 0.7);
                float3 inner = mix(float3(0.44, 0.38, 0.72), float3(0.18, 0.42, 0.58), side);
                float outerBand = bell((s - 21.0) / 21.0);
                float crestBand = bell(s / 14.0);
                float innerBand = bell((s + 29.0) / 27.0);
                float haze = smoothstep(-150.0, -20.0, s) * (1.0 - smoothstep(-20.0, 6.0, s));

                float3 light = outer * outerBand * 0.70 + float3(0.76, 0.71, 0.76) * crestBand * 0.58
                    + inner * innerBand * 0.56 + inner * haze * 0.20;
                float cover = clamp(outerBand * 0.65 + crestBand * 0.85 + innerBand * 0.65 + haze * 0.45,
                    0.0, 0.94);
                light *= strength;
                cover *= strength;

                float charge = smoothstep(0.15, 0.50, uTime) * (1.0 - smoothstep(0.55, 0.75, uTime));
                float pool = exp(-dist / (60.0 * uDensity)) * charge;
                light += mix(float3(0.42, 0.20, 0.34), float3(0.26, 0.24, 0.36), side) * pool * 0.65;

                float2 extent = uSize * 0.5;
                float2 q = abs(xy - extent) - extent + uRadius;
                float edge = -(min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - uRadius) / uDensity;
                float passed = 1.0 - smoothstep(-34.0, 4.0, s);
                float linger = passed * smoothstep(0.55, 0.85, uTime);
                float fade = 1.0 - smoothstep(1.35, 2.18, uTime);
                float2 around = normalize(xy - extent + 0.001);
                float blob = smoothstep(0.25, 0.8,
                    noise(around * 1.7 + float2(4.3 + uTime * 0.35, 8.1 - uTime * 0.25)));
                float deep = mix(2.5, mix(20.0, 13.0, smoothstep(0.0, 0.6, around.x)), blob) * mix(1.25, 0.8, smoothstep(0.9, 1.8, uTime));
                float glow = exp(-max(edge, 0.0) * max(edge, 0.0) / (deep * deep));
                float hairline = exp(-max(edge, 0.0) / 0.9);
                float rim = (glow * mix(0.45, 0.85, blob) + hairline * 0.35) * fade;

                float turn = uTime * 1.5;
                float left = 0.5 - 0.5 * around.x;
                float gold = smoothstep(0.25, 0.85,
                    0.5 + 0.5 * dot(around, float2(cos(turn + 2.0), -sin(turn + 2.0))));
                float3 rimColor = mix(float3(0.66, 0.18, 0.78), float3(0.36, 0.62, 0.84),
                    smoothstep(0.25, 0.75, left + 0.2 * sin(turn + around.y * 2.0)));
                float right = smoothstep(0.1, 0.7, around.x);
                rimColor = mix(rimColor, float3(0.68, 0.30, 0.48), right * smoothstep(0.0, 0.5, around.y));
                rimColor = mix(rimColor, float3(0.50, 0.50, 0.88),
                    (1.0 - right) * smoothstep(0.3, 1.0, around.y) * 0.8);
                rim *= 1.0 - 0.5 * right * smoothstep(0.1, 0.5, abs(around.y + 0.1));
                rim *= 1.0 - 0.45 * smoothstep(0.5, 1.0, -around.y);
                rimColor = mix(rimColor, float3(0.84, 0.60, 0.12), gold * left
                    * smoothstep(0.85, 1.2, uTime));
                light += rimColor * rim * linger;
                cover = max(cover, clamp(rim * linger * 0.75, 0.0, 1.0));

                float2 cell = xy / (7.0 * uDensity);
                float2 id = floor(cell);
                float seed = hash(id);
                float2 spot = float2(hash(id + 17.0), hash(id + 41.0)) * 0.7 + 0.15;
                float dotSize = mix(0.05, 0.10, hash(id + 5.0));
                float spark = (1.0 - smoothstep(dotSize * 0.4, dotSize, length(fract(cell) - spot)))
                    * step(0.86, seed) * (0.5 + 0.5 * sin(uTime * 14.0 + seed * 90.0));
                float near = bell((dist - waveFront()) / (85.0 * uDensity));
                spark *= near * smoothstep(0.12, 0.35, uTime) * (1.0 - smoothstep(1.0, 1.7, uTime));
                light += float3(spark * 0.8);

                float shape = smoothstep(-0.5, 0.5, edge * uDensity);
                light = clamp(light, 0.0, 1.0);
                float a = clamp(max(cover, max(light.r, max(light.g, light.b))), 0.0, 1.0);
                return half4(half3(light), half(a)) * half(shape * uAlpha);
            }
            """
    }
}
