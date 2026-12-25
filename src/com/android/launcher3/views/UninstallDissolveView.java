/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.views;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.ShortcutAndWidgetContainer;
import com.android.launcher3.Workspace;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.model.data.ItemInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

public class UninstallDissolveView extends View {
    private static final int MAX_VIEWS = 12;
    private static final int MAX_PARTICLES = 6000;
    private static final int MIN_ALPHA = 24;
    private static final long DURATION = 1000;
    private static final float LIFE = 0.3f;
    private static final float EDGE = 16f;
    private static final float SPREAD_DP = 16f;
    private static final float DRIFT_DP = 10f;
    private static final float MARGIN_DP = 32f;
    private static final float LABEL_FADE = 0.25f;
    private static final int CONTOUR_SIZE = 48;
    private static final int NOISE_SIZE = 5;

    private final Launcher mLauncher;
    private final LauncherState mState;
    private final Bitmap mSnapshot;
    private final Bitmap mContourBitmap;
    private final Rect mIconSource;
    private final RectF mIconBounds;
    private final RectF mSnapshotBounds;
    private final Paint mBitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mMaskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mParticlePaint = new Paint();
    private final float[] mMatrix = new float[20];
    private final float[] mOriginX;
    private final float[] mOriginY;
    private final float[] mVelocityX;
    private final float[] mVelocityY;
    private final float[] mStart;
    private final float[] mSize;
    private final int[] mColor;
    private final int mCount;
    private final float mAccelerationX;
    private final float mAccelerationY;
    private final ValueAnimator mAnimator = ValueAnimator.ofFloat(0f, 1f);
    private float mTime;
    private float mLabelAlpha = 1f;

    public static void playForRemovedItems(Launcher launcher, Predicate<ItemInfo> matcher) {
        if (!ValueAnimator.areAnimatorsEnabled() || !launcher.isStarted()) return;
        LauncherState state = launcher.getStateManager().getState();
        if (state != LauncherState.NORMAL && state != LauncherState.SPRING_LOADED
                && state != LauncherState.EDIT_MODE) {
            return;
        }
        Workspace<?> workspace = launcher.getWorkspace();
        ArrayList<CellLayout> layouts = new ArrayList<>();
        for (int screenId : workspace.getCurrentPageScreenIds()) {
            CellLayout layout = workspace.getScreenWithId(screenId);
            if (layout != null) layouts.add(layout);
        }
        layouts.add(launcher.getHotseat());
        DragLayer dragLayer = launcher.getDragLayer();
        List<BubbleTextView> icons = new ArrayList<>();
        for (CellLayout layout : layouts) {
            ShortcutAndWidgetContainer children = layout.getShortcutsAndWidgets();
            for (int i = 0; i < children.getChildCount() && icons.size() < MAX_VIEWS; i++) {
                if (children.getChildAt(i) instanceof BubbleTextView icon
                        && icon.getTag() instanceof ItemInfo info && matcher.test(info)
                        && icon.getWidth() > 0 && icon.getHeight() > 0
                        && isDrawn(icon, dragLayer)) {
                    icons.add(icon);
                }
            }
        }
        for (BubbleTextView icon : icons) {
            UninstallDissolveView view = create(launcher, state, icon);
            if (view != null) view.start();
        }
    }

    private static boolean isDrawn(View view, View root) {
        View current = view;
        while (current != null && current != root) {
            if (current.getVisibility() != VISIBLE || current.getAlpha() <= 0f) return false;
            current = current.getParent() instanceof View parent ? parent : null;
        }
        return current == root && root.isAttachedToWindow();
    }

    private static UninstallDissolveView create(Launcher launcher, LauncherState state,
            BubbleTextView icon) {
        int width = icon.getWidth();
        int height = icon.getHeight();
        Picture picture = new Picture();
        icon.draw(picture.beginRecording(width, height));
        picture.endRecording();
        Bitmap hardware = Bitmap.createBitmap(picture);
        Bitmap snapshot = hardware.copy(Bitmap.Config.ARGB_8888, false);
        hardware.recycle();
        if (snapshot == null) return null;
        Rect iconSource = new Rect();
        icon.getIconBounds(iconSource);
        if (!iconSource.intersect(0, 0, width, height)) return null;
        DragLayer dragLayer = launcher.getDragLayer();
        Rect bounds = new Rect();
        float scale = dragLayer.getDescendantRectRelativeToSelf(icon, bounds);
        UninstallDissolveView view =
                new UninstallDissolveView(launcher, state, snapshot, iconSource, bounds, scale);
        if (icon.getRotation() != 0f) {
            view.setPivotX(view.mIconBounds.centerX());
            view.setPivotY(view.mIconBounds.centerY());
            view.setRotation(icon.getRotation());
        }
        return view;
    }

    private UninstallDissolveView(Launcher launcher, LauncherState state, Bitmap snapshot,
            Rect iconSource, Rect bounds, float scale) {
        super(launcher);
        mLauncher = launcher;
        mState = state;
        mSnapshot = snapshot;
        mIconSource = iconSource;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        float density = getResources().getDisplayMetrics().density;
        float margin = MARGIN_DP * density;
        mSnapshotBounds = new RectF(margin, margin,
                margin + snapshot.getWidth() * scale, margin + snapshot.getHeight() * scale);
        mIconBounds = new RectF(margin + iconSource.left * scale, margin + iconSource.top * scale,
                margin + iconSource.right * scale, margin + iconSource.bottom * scale);

        BaseDragLayer.LayoutParams lp = new BaseDragLayer.LayoutParams(
                Math.round(mSnapshotBounds.right + margin),
                Math.round(mSnapshotBounds.bottom + margin));
        lp.customPosition = true;
        lp.x = Math.round(bounds.left - margin);
        lp.y = Math.round(bounds.top - margin);
        setLayoutParams(lp);

        Random random = new Random();
        float[] contour = createContour(random);
        mContourBitmap = createContourBitmap(contour);
        mMaskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));

        int iconWidth = iconSource.width();
        int iconHeight = iconSource.height();
        int step = Math.max(1, Math.round(density * 0.7f));
        while ((long) (iconWidth / step) * (iconHeight / step) > MAX_PARTICLES) step++;
        int[] pixels = new int[iconWidth * iconHeight];
        snapshot.getPixels(pixels, 0, iconWidth, iconSource.left, iconSource.top,
                iconWidth, iconHeight);

        int capacity = (iconWidth / step + 1) * (iconHeight / step + 1);
        mOriginX = new float[capacity];
        mOriginY = new float[capacity];
        mVelocityX = new float[capacity];
        mVelocityY = new float[capacity];
        mStart = new float[capacity];
        mSize = new float[capacity];
        mColor = new int[capacity];
        float speed = SPREAD_DP * density / LIFE;
        float acceleration = 2f * DRIFT_DP * density / (LIFE * LIFE);
        mAccelerationX = acceleration;
        mAccelerationY = -acceleration;
        float size = step * scale;
        int count = 0;
        for (int y = step / 2; y < iconHeight; y += step) {
            for (int x = step / 2; x < iconWidth; x += step) {
                int color = pixels[y * iconWidth + x];
                if (Color.alpha(color) < MIN_ALPHA) continue;
                float u = (x + 0.5f) / iconWidth;
                float v = (y + 0.5f) / iconHeight;
                mOriginX[count] = mIconBounds.left + (x + 0.5f) * scale;
                mOriginY[count] = mIconBounds.top + (y + 0.5f) * scale;
                mVelocityX[count] = (random.nextFloat() * 2f - 1f) * speed;
                mVelocityY[count] = (random.nextFloat() * 2f - 1f) * speed;
                mStart[count] = sample(contour, u, v) - 1f / EDGE;
                mSize[count] = size * (1f + 0.5f * (random.nextFloat() * 2f - 1f));
                mColor[count] = color;
                count++;
            }
        }
        mCount = count;

        float startTime = -1f / EDGE;
        float endTime = 1f + LIFE;
        mTime = startTime;
        mAnimator.setDuration(DURATION);
        mAnimator.setInterpolator(new LinearInterpolator());
        mAnimator.addUpdateListener(animation -> {
            if (!mLauncher.isInState(mState)) {
                animation.cancel();
                return;
            }
            float fraction = animation.getAnimatedFraction();
            mTime = startTime + fraction * (endTime - startTime);
            mLabelAlpha = Math.max(0f, 1f - fraction / LABEL_FADE);
            invalidate();
        });
        mAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (getParent() instanceof ViewGroup parent) {
                    parent.removeView(UninstallDissolveView.this);
                }
            }
        });
    }

    private void start() {
        mLauncher.getDragLayer().addView(this);
        mAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mAnimator.removeAllListeners();
        mAnimator.removeAllUpdateListeners();
        mAnimator.cancel();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mLabelAlpha > 0f) {
            canvas.save();
            canvas.clipOutRect(mIconBounds);
            mBitmapPaint.setAlpha(Math.round(255 * mLabelAlpha));
            canvas.drawBitmap(mSnapshot, null, mSnapshotBounds, mBitmapPaint);
            canvas.restore();
        }

        if (mTime < 1f) {
            int layer = canvas.saveLayer(mIconBounds, null);
            mBitmapPaint.setAlpha(255);
            canvas.drawBitmap(mSnapshot, mIconSource, mIconBounds, mBitmapPaint);
            mMatrix[15] = EDGE;
            mMatrix[19] = -EDGE * 255f * mTime;
            mMaskPaint.setColorFilter(new ColorMatrixColorFilter(mMatrix));
            canvas.drawBitmap(mContourBitmap, null, mIconBounds, mMaskPaint);
            canvas.restoreToCount(layer);
        }

        for (int i = 0; i < mCount; i++) {
            float age = mTime - mStart[i];
            if (age < 0f || age >= LIFE) continue;
            float x = mOriginX[i] + mVelocityX[i] * age + 0.5f * mAccelerationX * age * age;
            float y = mOriginY[i] + mVelocityY[i] * age + 0.5f * mAccelerationY * age * age;
            float half = mSize[i] * (1f - age / LIFE) * 0.5f;
            mParticlePaint.setColor(mColor[i]);
            canvas.drawRect(x - half, y - half, x + half, y + half, mParticlePaint);
        }
    }

    private static float[] createContour(Random random) {
        float[] noise = new float[NOISE_SIZE * NOISE_SIZE];
        for (int i = 0; i < noise.length; i++) noise[i] = random.nextFloat();
        float[] contour = new float[CONTOUR_SIZE * CONTOUR_SIZE];
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int y = 0; y < CONTOUR_SIZE; y++) {
            for (int x = 0; x < CONTOUR_SIZE; x++) {
                float u = x / (CONTOUR_SIZE - 1f);
                float v = y / (CONTOUR_SIZE - 1f);
                float value = (u + 1f - v) * 0.5f
                        + (bilinear(noise, NOISE_SIZE, u * (NOISE_SIZE - 1),
                                v * (NOISE_SIZE - 1)) - 0.5f) * 0.3f
                        + (random.nextFloat() - 0.5f) * 0.08f;
                contour[y * CONTOUR_SIZE + x] = value;
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        float range = Math.max(max - min, 1e-3f);
        for (int i = 0; i < contour.length; i++) {
            contour[i] = Math.round((contour[i] - min) / range * 255f) / 255f;
        }
        return contour;
    }

    private static Bitmap createContourBitmap(float[] contour) {
        int[] colors = new int[contour.length];
        for (int i = 0; i < contour.length; i++) {
            int gray = Math.round(contour[i] * 255f);
            colors[i] = Color.argb(255, gray, gray, gray);
        }
        return Bitmap.createBitmap(colors, CONTOUR_SIZE, CONTOUR_SIZE, Bitmap.Config.ARGB_8888);
    }

    private static float sample(float[] contour, float u, float v) {
        float x = Math.max(0f, Math.min(CONTOUR_SIZE - 1f, u * CONTOUR_SIZE - 0.5f));
        float y = Math.max(0f, Math.min(CONTOUR_SIZE - 1f, v * CONTOUR_SIZE - 0.5f));
        return bilinear(contour, CONTOUR_SIZE, x, y);
    }

    private static float bilinear(float[] grid, int size, float x, float y) {
        int x0 = Math.min((int) x, size - 1);
        int y0 = Math.min((int) y, size - 1);
        int x1 = Math.min(x0 + 1, size - 1);
        int y1 = Math.min(y0 + 1, size - 1);
        float fx = x - x0;
        float fy = y - y0;
        float top = grid[y0 * size + x0] * (1f - fx) + grid[y0 * size + x1] * fx;
        float bottom = grid[y1 * size + x0] * (1f - fx) + grid[y1 * size + x1] * fx;
        return top * (1f - fy) + bottom * fy;
    }
}
