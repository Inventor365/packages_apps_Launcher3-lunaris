/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3;

import static com.android.app.animation.Interpolators.LINEAR;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Matrix;

import java.util.ArrayList;
import java.util.function.BiConsumer;

public final class IconLandingImpact<T> extends AnimatorListenerAdapter {
    private static final int PULSE_MS = 365;
    private static final int LAST_DELAY_MS = 35;
    private static final int TOTAL_MS = PULSE_MS + LAST_DELAY_MS;
    private static final int MAX_NEIGHBORS = 8;

    private final ValueAnimator mClock = ValueAnimator.ofFloat(0f, 1f);
    private final Matrix mMatrix = new Matrix();
    private final BiConsumer<T, Matrix> mTransform;
    private final ArrayList<T> mNeighbors = new ArrayList<>(MAX_NEIGHBORS);
    private final float[] mOffsetX = new float[MAX_NEIGHBORS];
    private final float[] mOffsetY = new float[MAX_NEIGHBORS];
    private final int[] mDelay = new int[MAX_NEIGHBORS];
    private T mTarget;
    private float mPivotX;
    private float mPivotY;
    private float mAngle;
    private float mStrength;
    private float mCompression;
    private float mPushUnit;

    public IconLandingImpact(BiConsumer<T, Matrix> transform) {
        mTransform = transform;
        mClock.setInterpolator(LINEAR);
        mClock.addUpdateListener(a -> apply(a.getAnimatedFraction() * TOTAL_MS));
        mClock.addListener(this);
    }

    public void prepare(T target, float pivotX, float pivotY, float dx, float dy,
            float speedPxPerMs, float density, float pushScale) {
        cancel();
        mTarget = target;
        mPivotX = pivotX;
        mPivotY = pivotY;
        mAngle = dx == 0f && dy == 0f ? 90f : (float) Math.toDegrees(Math.atan2(dy, dx));
        mStrength = Math.min(1f, speedPxPerMs / (2f * density));
        mCompression = 0.08f + 0.04f * mStrength;
        mPushUnit = density * pushScale;
    }

    public void addNeighbor(T neighbor, float x, float y, boolean diagonal) {
        int index = mNeighbors.size();
        if (index == MAX_NEIGHBORS) return;
        float push = diagonal ? 1f + 2f * mStrength : 3f + 3f * mStrength;
        float scale = push * mPushUnit / (float) Math.hypot(x, y);
        mNeighbors.add(neighbor);
        mOffsetX[index] = x * scale;
        mOffsetY[index] = y * scale;
        mDelay[index] = diagonal ? LAST_DELAY_MS : 15;
    }

    public void start(float durationScale) {
        mClock.setDuration(Math.round(TOTAL_MS * durationScale));
        mClock.start();
    }

    private static float pulse(float ms) {
        if (ms <= 0f || ms >= PULSE_MS) return 0f;
        float t = ms / PULSE_MS;
        float rest = 1f - t;
        return 16.91f * t * rest * rest * rest * (1f - 2.4f * t);
    }

    private void apply(float ms) {
        float squash = mCompression * pulse(ms);
        mMatrix.setScale(1f - squash, 1f + 0.4f * squash, mPivotX, mPivotY);
        mMatrix.preRotate(-mAngle, mPivotX, mPivotY);
        mMatrix.postRotate(mAngle, mPivotX, mPivotY);
        mTransform.accept(mTarget, mMatrix);
        for (int i = 0; i < mNeighbors.size(); i++) {
            if (ms < mDelay[i]) continue;
            float wave = pulse(ms - mDelay[i]);
            mMatrix.setTranslate(mOffsetX[i] * wave, mOffsetY[i] * wave);
            mTransform.accept(mNeighbors.get(i), mMatrix);
        }
    }

    public void cancel() {
        mClock.cancel();
    }

    @Override
    public void onAnimationEnd(Animator animation) {
        mTransform.accept(mTarget, null);
        mTarget = null;
        for (int i = 0; i < mNeighbors.size(); i++) {
            mTransform.accept(mNeighbors.get(i), null);
        }
        mNeighbors.clear();
    }
}
