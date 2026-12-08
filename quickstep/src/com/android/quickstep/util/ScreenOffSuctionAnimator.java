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

package com.android.quickstep.util;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
import static android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
import static android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
import static android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
import static android.view.WindowManager.LayoutParams.TYPE_STATUS_BAR_ADDITIONAL;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.window.ScreenCaptureInternal;
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.systemui.shared.system.QuickStepContract;

public final class ScreenOffSuctionAnimator {

    private static final String TAG = "ScreenOffSuction";

    private static final long DURATION_MS = 500L;
    private static final long START_TIMEOUT_MS = 300L;
    private static final long SLEEP_TIMEOUT_MS = 1800L;
    private static final long RESTORE_DURATION_MS = 240L;

    private static final float PINCH = 0.32f;
    private static final float TWIST = 0.15f;
    private static final float STREAK = 0.03f;
    private static final float DEPTH = 0.55f;
    private static final float FEATHER_DP = 1.5f;
    private static final float CORE_BLUR_DP = 5f;
    private static final float HALO_BLUR_DP = 40f;
    private static final float CORE_INSET = 0.22f;
    private static final float END_RADIUS = 0.4f;
    private static final float EDGE_BLEND = 0.25f;
    private static final float EDGE_SOFTNESS = 0.35f;
    private static final float GRAIN_DP = 0.75f;
    private static final float GRAIN_DENSITY = 0.85f;
    private static final float GRAIN_DRIFT = 0.18f;

    private static final int LAYER_HALO = 0;
    private static final int LAYER_CORE = 1;
    private static final int LAYER_GRAIN = 2;

    private static final Interpolator COLLAPSE = new PathInterpolator(0.35f, 0.05f, 0.3f, 1f);

    private static final String SHADER = ""
            + "uniform shader uContent;\n"
            + "uniform float2 uSize;\n"
            + "uniform float2 uCenter;\n"
            + "uniform float uReach;\n"
            + "uniform float uCollapse;\n"
            + "uniform float uPinch;\n"
            + "uniform float uTwist;\n"
            + "uniform float uStreak;\n"
            + "uniform float uFade;\n"
            + "uniform float uDepth;\n"
            + "uniform float uFeather;\n"
            + "uniform float uRound;\n"
            + "uniform float uRadius;\n"
            + "uniform float uBlend;\n"
            + "uniform float uSoft;\n"
            + "uniform float uInset;\n"
            + "uniform float uLayer;\n"
            + "uniform float uGrain;\n"
            + "uniform float uGrainSize;\n"
            + "uniform float uGrainDensity;\n"
            + "uniform float uTime;\n"
            + "uniform float uDrift;\n"
            + "float hash(float2 q) {\n"
            + "    float3 p3 = fract(float3(q.xyx) * 0.1031);\n"
            + "    p3 += dot(p3, p3.yzx + 33.33);\n"
            + "    return fract((p3.x + p3.y) * p3.z);\n"
            + "}\n"
            + "float coverage(float2 q, float feather) {\n"
            + "    float2 h = uSize * 0.5;\n"
            + "    float2 k = abs(q - h) - (h - uRound);\n"
            + "    float sdr = length(max(k, 0.0)) + min(max(k.x, k.y), 0.0) - uRound;\n"
            + "    float sdc = length(q - h) - uRadius;\n"
            + "    float m = clamp(0.5 + 0.5 * (sdc - sdr) / uBlend, 0.0, 1.0);\n"
            + "    float sd = mix(sdr, sdc, m) + uBlend * m * (1.0 - m) + uInset;\n"
            + "    return smoothstep(0.0, 1.0, clamp(-sd / feather, 0.0, 1.0));\n"
            + "}\n"
            + "float4 tap(float2 q, float feather) {\n"
            + "    float c = coverage(q, feather);\n"
            + "    return float4(float4(uContent.eval(q)).rgb * c, c);\n"
            + "}\n"
            + "half4 main(float2 p) {\n"
            + "    float s = max(1.0 - uCollapse, 0.0005);\n"
            + "    float2 d = p - uCenter;\n"
            + "    float r = length(d);\n"
            + "    float v = r / (uReach * s);\n"
            + "    float w = clamp(1.0 - v, 0.0, 1.0);\n"
            + "    float rs = v * (1.0 + uPinch * w * w);\n"
            + "    float a = uTwist * w * w;\n"
            + "    float ca = cos(a);\n"
            + "    float sa = sin(a);\n"
            + "    float2 dir = r > 0.0001 ? d / r : float2(0.0);\n"
            + "    dir = float2(dir.x * ca - dir.y * sa, dir.x * sa + dir.y * ca);\n"
            + "    float2 src = uCenter + dir * (rs * uReach);\n"
            + "    float feather = max(uFeather / s, uSoft + 0.001);\n"
            + "    float shade = 1.0 - uDepth * exp(-3.0 * v);\n"
            + "    if (uLayer > 1.5) {\n"
            + "        if (uGrain < 0.001) {\n"
            + "            return half4(0.0);\n"
            + "        }\n"
            + "        float4 c = tap(src, feather);\n"
            + "        float band = smoothstep(0.0, 0.2, c.a)\n"
            + "                * (1.0 - smoothstep(0.6, 1.0, c.a));\n"
            + "        float2 nrm = r > 0.0001 ? d / r : float2(0.0);\n"
            + "        float den = band * uGrainDensity * 0.65;\n"
            + "        float2 cell = floor((p + nrm * uDrift) / uGrainSize);\n"
            + "        float th = 0.1 + 0.9 * hash(cell);\n"
            + "        float2 cell2 = floor((p + nrm * (uDrift * 0.6)) / uGrainSize) + 41.0;\n"
            + "        float th2 = 0.1 + 0.9 * hash(cell2);\n"
            + "        float vis = max(smoothstep(th - 0.06, th + 0.06, den),\n"
            + "                smoothstep(th2 - 0.06, th2 + 0.06, den));\n"
            + "        float k = vis * uGrain * uFade;\n"
            + "        float glint = 0.85 + 0.3 * (0.5 + 0.5 * sin(uTime * 9.0\n"
            + "                + hash(cell + 17.0) * 6.2831));\n"
            + "        float3 base = c.rgb / max(c.a, 0.0001);\n"
            + "        float3 grain = clamp(base * (1.15 * glint) + 0.08, 0.0, 1.0) * shade;\n"
            + "        return half4(half3(grain * k), half(k));\n"
            + "    }\n"
            + "    float4 col;\n"
            + "    if (uStreak < 0.5) {\n"
            + "        col = tap(src, feather);\n"
            + "    } else {\n"
            + "        float4 acc = float4(0.0);\n"
            + "        float total = 0.0;\n"
            + "        for (int i = 0; i < 6; i++) {\n"
            + "            float f = float(i) / 5.0;\n"
            + "            float wt = 1.0 - 0.7 * f;\n"
            + "            acc += tap(src + dir * (f * uStreak), feather) * wt;\n"
            + "            total += wt;\n"
            + "        }\n"
            + "        col = acc / total;\n"
            + "    }\n"
            + "    float3 rgb = col.rgb * (shade * uFade);\n"
            + "    return half4(half3(rgb), half(col.a * uFade));\n"
            + "}\n";

    private final Context mContext;
    private final float mDensity;
    private final float mPeakVelocity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private Context mWindowContext;
    private WindowManager mWindowManager;
    private OverlayRoot mView;
    private boolean mViewAdded;
    private HardwareBuffer mBuffer;
    private Bitmap mBitmap;
    private ValueAnimator mAnimator;
    private View mNavRoot;
    private float mNavAlpha = 1f;
    private boolean mNavHidden;
    private Runnable mSleepAction;
    private boolean mActive;
    private boolean mListening;
    private int mDisplayId = Display.INVALID_DISPLAY;
    private int mGeneration;

    private final Runnable mSleepTimeout = this::restore;
    private final Runnable mStartTimeout = this::sleepNow;

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) { }

                @Override
                public void onDisplayRemoved(int displayId) {
                    if (displayId == mDisplayId) {
                        mSleepAction = null;
                        teardown();
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId == mDisplayId && isDisplayAsleep()) {
                        mSleepAction = null;
                        teardown();
                    }
                }
            };

    public ScreenOffSuctionAnimator(@NonNull Context context) {
        mContext = context;
        mDensity = context.getResources().getDisplayMetrics().density;
        float peak = 0f;
        for (int i = 0; i <= 100; i++) {
            peak = Math.max(peak, velocity(i / 100f));
        }
        mPeakVelocity = Math.max(peak, 0.0001f);
    }

    public boolean isRunning() {
        return mActive;
    }

    public boolean start(float rawX, float rawY, @Nullable View navRoot,
            @NonNull Runnable sleepAction) {
        if (mActive || !ValueAnimator.areAnimatorsEnabled()) {
            return false;
        }
        final Display display = mContext.getDisplay();
        if (display == null || display.getState() != Display.STATE_ON) {
            return false;
        }
        mActive = true;
        mDisplayId = display.getDisplayId();
        mSleepAction = sleepAction;
        mNavRoot = navRoot;
        final int generation = ++mGeneration;
        final int displayId = mDisplayId;
        registerDisplayListener();
        UI_HELPER_EXECUTOR.execute(() -> {
            final ScreenshotHardwareBuffer shot = capture(displayId);
            MAIN_EXECUTOR.execute(() -> onCaptured(generation, shot, rawX, rawY));
        });
        return true;
    }

    public void destroy() {
        mSleepAction = null;
        teardown();
        mWindowManager = null;
        mWindowContext = null;
    }

    @Nullable
    private static ScreenshotHardwareBuffer capture(int displayId) {
        try {
            final ScreenCaptureInternal.SynchronousScreenCaptureListener listener =
                    ScreenCaptureInternal.createSyncCaptureListener();
            WindowManagerGlobal.getWindowManagerService().captureDisplay(displayId, null, listener);
            return listener.getBuffer();
        } catch (Exception e) {
            Log.w(TAG, "Unable to capture display " + displayId, e);
            return null;
        }
    }

    private void onCaptured(int generation, @Nullable ScreenshotHardwareBuffer shot,
            float rawX, float rawY) {
        if (generation != mGeneration || !mActive) {
            if (shot != null) {
                shot.getHardwareBuffer().close();
            }
            return;
        }
        final Bitmap bitmap = shot != null ? shot.asBitmap() : null;
        if (bitmap == null) {
            if (shot != null) {
                shot.getHardwareBuffer().close();
            }
            sleepNow();
            return;
        }
        mBuffer = shot.getHardwareBuffer();
        mBitmap = bitmap;
        try {
            attachOverlay(generation, bitmap, rawX, rawY);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to show screen-off overlay", e);
            sleepNow();
        }
    }

    private void attachOverlay(int generation, Bitmap bitmap, float rawX, float rawY) {
        if (mWindowManager == null) {
            mWindowContext = mContext.createWindowContext(TYPE_STATUS_BAR_ADDITIONAL, null);
            mWindowManager = mWindowContext.getSystemService(WindowManager.class);
        }
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                MATCH_PARENT, MATCH_PARENT, TYPE_STATUS_BAR_ADDITIONAL,
                FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS
                        | FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.setTitle(TAG);
        lp.setFitInsetsTypes(0);
        lp.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.windowAnimations = 0;
        final ColorSpace colorSpace = bitmap.getColorSpace();
        if (colorSpace != null && colorSpace.isWideGamut()) {
            lp.setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);
        }
        mView = new OverlayRoot(mWindowContext, generation, bitmap, rawX, rawY);
        mWindowManager.addView(mView, lp);
        mViewAdded = true;
        mHandler.postDelayed(mStartTimeout, START_TIMEOUT_MS);
    }

    private void onOverlayShown(int generation) {
        if (generation != mGeneration || mView == null || mAnimator != null) {
            return;
        }
        mHandler.removeCallbacks(mStartTimeout);
        if (mNavRoot != null && mNavRoot.isAttachedToWindow()) {
            mNavAlpha = mNavRoot.getAlpha();
            mNavRoot.setAlpha(0f);
            mNavHidden = true;
        }
        mAnimator = ValueAnimator.ofFloat(0f, 1f);
        mAnimator.setDuration(DURATION_MS);
        mAnimator.setInterpolator(new LinearInterpolator());
        mAnimator.addUpdateListener(a -> {
            if (mView != null) {
                mView.setProgress(a.getAnimatedFraction());
            }
        });
        mAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean mCancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                mCancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!mCancelled && generation == mGeneration) {
                    requestSleep();
                }
            }
        });
        mAnimator.start();
    }

    private void requestSleep() {
        mAnimator = null;
        final Runnable action = mSleepAction;
        mSleepAction = null;
        if (action == null) {
            return;
        }
        mHandler.removeCallbacks(mSleepTimeout);
        mHandler.postDelayed(mSleepTimeout, SLEEP_TIMEOUT_MS);
        action.run();
    }

    private void sleepNow() {
        final Runnable action = mSleepAction;
        mSleepAction = null;
        teardown();
        if (action != null) {
            action.run();
        }
    }

    private void restore() {
        if (mView == null) {
            teardown();
            return;
        }
        final int generation = mGeneration;
        mView.animate()
                .alpha(0f)
                .setDuration(RESTORE_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (generation == mGeneration) {
                        teardown();
                    }
                })
                .start();
        if (mNavHidden && mNavRoot != null) {
            mNavRoot.animate().alpha(mNavAlpha).setDuration(RESTORE_DURATION_MS).start();
            mNavHidden = false;
        }
    }

    private void teardown() {
        mGeneration++;
        mHandler.removeCallbacks(mStartTimeout);
        mHandler.removeCallbacks(mSleepTimeout);
        unregisterDisplayListener();
        if (mAnimator != null) {
            final ValueAnimator animator = mAnimator;
            mAnimator = null;
            animator.cancel();
        }
        if (mView != null) {
            mView.animate().cancel();
            if (mViewAdded && mWindowManager != null) {
                try {
                    mWindowManager.removeViewImmediate(mView);
                } catch (IllegalArgumentException e) {
                    Log.w(TAG, "Overlay already removed", e);
                }
            }
            mViewAdded = false;
            mView = null;
        }
        if (mNavRoot != null && mNavHidden) {
            mNavRoot.setAlpha(mNavAlpha);
        }
        mNavHidden = false;
        mNavRoot = null;
        if (mBitmap != null) {
            mBitmap.recycle();
            mBitmap = null;
        }
        if (mBuffer != null) {
            mBuffer.close();
            mBuffer = null;
        }
        mActive = false;
    }

    private void registerDisplayListener() {
        if (mListening) {
            return;
        }
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        if (dm == null) {
            return;
        }
        dm.registerDisplayListener(mDisplayListener, mHandler,
                DisplayManager.EVENT_TYPE_DISPLAY_CHANGED
                        | DisplayManager.EVENT_TYPE_DISPLAY_STATE
                        | DisplayManager.EVENT_TYPE_DISPLAY_REMOVED);
        mListening = true;
    }

    private void unregisterDisplayListener() {
        if (!mListening) {
            return;
        }
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        if (dm != null) {
            dm.unregisterDisplayListener(mDisplayListener);
        }
        mListening = false;
    }

    private boolean isDisplayAsleep() {
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        final Display display = dm != null ? dm.getDisplay(mDisplayId) : null;
        if (display == null) {
            return true;
        }
        final int state = display.getState();
        return state == Display.STATE_OFF
                || state == Display.STATE_DOZE
                || state == Display.STATE_DOZE_SUSPEND;
    }

    private static float velocity(float t) {
        final float h = 0.01f;
        final float a = Math.max(t - h, 0f);
        final float b = Math.min(t + h, 1f);
        return (COLLAPSE.getInterpolation(b) - COLLAPSE.getInterpolation(a)) / (b - a);
    }

    private static float smootherstep(float edge0, float edge1, float x) {
        final float t = Math.max(0f, Math.min(1f, (x - edge0) / (edge1 - edge0)));
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    private final class OverlayRoot extends FrameLayout {

        private final int mToken;
        private final SuctionView mHalo;
        private final SuctionView mCore;
        private final SuctionView mGrain;

        OverlayRoot(Context context, int token, Bitmap content, float rawX, float rawY) {
            super(context);
            mToken = token;
            setBackgroundColor(Color.BLACK);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            mHalo = new SuctionView(context, content, rawX, rawY, LAYER_HALO);
            mCore = new SuctionView(context, content, rawX, rawY, LAYER_CORE);
            mGrain = new SuctionView(context, content, rawX, rawY, LAYER_GRAIN);
            addView(mHalo, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
            addView(mCore, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
            addView(mGrain, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }

        void setProgress(float progress) {
            mHalo.setProgress(progress);
            mCore.setProgress(progress);
            mGrain.setProgress(progress);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getViewTreeObserver().registerFrameCommitCallback(() -> onOverlayShown(mToken));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (oldw > 0 && oldh > 0 && (w != oldw || h != oldh)) {
                post(ScreenOffSuctionAnimator.this::sleepNow);
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            return true;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return true;
        }
    }

    private final class SuctionView extends View {

        private final Bitmap mContent;
        private final float mRawX;
        private final float mRawY;
        private final int mLayer;
        private final RuntimeShader mShader = new RuntimeShader(SHADER);
        private final BitmapShader mBitmapShader;
        private final Paint mPaint = new Paint();
        private final Matrix mMatrix = new Matrix();
        private final int[] mLocation = new int[2];
        private final float mCorner;

        private float mProgress;
        private float mBlur;

        SuctionView(Context context, Bitmap content, float rawX, float rawY, int layer) {
            super(context);
            mContent = content;
            mRawX = rawX;
            mRawY = rawY;
            mLayer = layer;
            mCorner = QuickStepContract.getWindowCornerRadius(context);
            mBitmapShader = new BitmapShader(content, Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP);
            mBitmapShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            mPaint.setShader(mShader);
        }

        void setProgress(float progress) {
            mProgress = progress;
            final float blur;
            if (mLayer == LAYER_HALO) {
                blur = HALO_BLUR_DP * mDensity * smootherstep(0.05f, 0.85f, progress);
            } else if (mLayer == LAYER_CORE) {
                blur = CORE_BLUR_DP * mDensity * smootherstep(0.18f, 0.85f, progress);
            } else {
                blur = 0f;
            }
            if (Math.abs(blur - mBlur) > 0.05f) {
                mBlur = blur;
                setRenderEffect(blur < 0.5f ? null
                        : RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL));
            }
            invalidate();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            mMatrix.setScale((float) w / mContent.getWidth(), (float) h / mContent.getHeight());
            mBitmapShader.setLocalMatrix(mMatrix);
            mShader.setInputShader("uContent", mBitmapShader);

            getLocationOnScreen(mLocation);
            final float cx = Math.max(0f, Math.min(w, mRawX - mLocation[0]));
            final float cy = Math.max(0f, Math.min(h, mRawY - mLocation[1]));
            final float reach = Math.max(1f, Math.max(
                    Math.max((float) Math.hypot(cx, cy), (float) Math.hypot(w - cx, cy)),
                    Math.max((float) Math.hypot(cx, h - cy), (float) Math.hypot(w - cx, h - cy))));

            final float t = mProgress;
            final float collapse = COLLAPSE.getInterpolation(t);
            final float speed = velocity(t) / mPeakVelocity;
            final float minDim = Math.min(w, h);
            final float halfDiagonal = (float) Math.hypot(w, h) * 0.5f + 2f;
            final float corner = Math.min(mCorner, minDim * 0.5f);
            final float edge = smootherstep(0.03f, 0.6f, t);

            mShader.setFloatUniform("uSize", w, h);
            mShader.setFloatUniform("uCenter", cx, cy);
            mShader.setFloatUniform("uReach", reach);
            mShader.setFloatUniform("uCollapse", collapse);
            mShader.setFloatUniform("uPinch", PINCH * smootherstep(0f, 0.6f, t));
            mShader.setFloatUniform("uTwist", TWIST * collapse * collapse);
            final boolean core = mLayer == LAYER_CORE;
            mShader.setFloatUniform("uStreak", core && t > 0f ? STREAK * minDim * speed : 0f);
            mShader.setFloatUniform("uFade",
                    (float) Math.sqrt(smootherstep(0f, 1f, 1f - collapse)));
            mShader.setFloatUniform("uDepth", DEPTH * collapse);
            mShader.setFloatUniform("uFeather", 0.001f
                    + FEATHER_DP * mDensity * smootherstep(0f, 0.1f, collapse)
                    * (1f + 4f * collapse));
            mShader.setFloatUniform("uRound",
                    corner + (minDim * 0.5f - corner) * smootherstep(0.05f, 0.6f, t));
            mShader.setFloatUniform("uRadius", halfDiagonal
                    + (END_RADIUS * minDim - halfDiagonal) * smootherstep(0f, 0.6f, t));
            mShader.setFloatUniform("uBlend", 1f + EDGE_BLEND * minDim * smootherstep(0f, 0.5f, t));
            mShader.setFloatUniform("uSoft", EDGE_SOFTNESS * minDim * edge);
            mShader.setFloatUniform("uInset", core ? CORE_INSET * minDim * edge : 0f);
            mShader.setFloatUniform("uLayer", mLayer);
            mShader.setFloatUniform("uGrain", mLayer == LAYER_GRAIN ? edge : 0f);
            mShader.setFloatUniform("uGrainSize", Math.max(1f, Math.round(GRAIN_DP * mDensity)));
            mShader.setFloatUniform("uGrainDensity", GRAIN_DENSITY);
            mShader.setFloatUniform("uTime", t * DURATION_MS / 1000f);
            mShader.setFloatUniform("uDrift", GRAIN_DRIFT * minDim * collapse);
            canvas.drawPaint(mPaint);
        }
    }
}
