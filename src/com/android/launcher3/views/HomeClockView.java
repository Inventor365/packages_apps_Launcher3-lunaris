/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.views;

import static com.android.launcher3.states.StateAnimationConfig.ANIM_WORKSPACE_FADE;
import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.FloatProperty;
import android.util.Log;
import android.view.AttachedSurfaceControl;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.Interpolator;

import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.Workspace;
import com.android.launcher3.anim.PendingAnimation;
import com.android.launcher3.statemanager.StateManager.StateHandler;
import com.android.launcher3.statemanager.StateManager.StateListener;
import com.android.launcher3.states.StateAnimationConfig;
import com.android.launcher3.touch.AllAppsSwipeController;

public final class HomeClockView extends SurfaceView
        implements SurfaceHolder.Callback, StateListener<LauncherState>,
        StateHandler<LauncherState> {
    private static final String TAG = "HomeClockView";
    private static final String ENABLED_SETTING = "lock_screen_home_clock_enabled";
    private static final String STYLE_SETTING = "lock_screen_custom_clock_style";
    private static final String DYNAMIC_SETTING = "lock_screen_dynamic_clock_enabled";
    private static final String SMALL_SETTING = "lock_screen_home_clock_use_small";
    private static final String MAIN_PAGE_ONLY_SETTING = "lock_screen_home_clock_main_page_only";
    private static final Uri PROVIDER = Uri.parse("content://com.android.systemui.homeclock");
    private static final int REFRESH_CONFIG = ActivityInfo.CONFIG_UI_MODE
            | ActivityInfo.CONFIG_DENSITY | ActivityInfo.CONFIG_FONT_SCALE
            | ActivityInfo.CONFIG_LOCALE | ActivityInfo.CONFIG_LAYOUT_DIRECTION;

    private static final FloatProperty<HomeClockView> STATE_ALPHA =
            new FloatProperty<HomeClockView>("stateAlpha") {
                @Override
                public Float get(HomeClockView view) {
                    return view.mStateAlpha;
                }

                @Override
                public void setValue(HomeClockView view, float alpha) {
                    view.mStateAlpha = Math.max(0f, Math.min(1f, alpha));
                    view.updateClockAlpha();
                }
            };

    private final Launcher mLauncher;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final int[] mScreenPosition = new int[2];
    private final Matrix mTransform = new Matrix();
    private final Matrix mPageTransform = new Matrix();
    private final float[] mTransformValues = new float[9];
    private final Configuration mRenderedConfig = new Configuration();
    private final Runnable mRetry = this::requestRender;
    private final ContentObserver mSettingsObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            mSettingsDirty = true;
            mRetryCount = 0;
            update();
        }
    };
    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                mUnlockDuration = 0;
            } else if (!Intent.ACTION_SCREEN_ON.equals(action)) {
                mSettingsDirty = true;
            }
            mRetryCount = 0;
            update();
        }
    };

    private boolean mAttached;
    private boolean mSurfaceReady;
    private boolean mHostReady;
    private int mHostToken;
    private boolean mEnabled;
    private boolean mMainPageOnly;
    private boolean mSettingsDirty = true;
    private boolean mRequested;
    private int mGeneration;
    private int mRequestWidth;
    private int mRequestHeight;
    private int mRequestX;
    private int mRequestY;
    private int mRetryCount;
    private Connection mConnection;
    private float mDrawerProgress = 1f;
    private boolean mDrawerOnSheet;
    private boolean mStateTransitionRunning;
    private boolean mStateAlphaAnimating;
    private float mStateAlpha = 1f;
    private ViewTreeObserver mObservedTree;
    private SurfaceControl.Transaction mSurfaceAlphaTransaction;
    private float mAppliedSurfaceAlpha = Float.NaN;
    private boolean mInPreDraw;
    private final ViewTreeObserver.OnPreDrawListener mPreDraw = this::onPreDraw;
    private boolean mContentVisible = true;
    private boolean mUnlockEligible = true;
    private boolean mUnlocking;
    private long mUnlockStartTime;
    private long mUnlockDuration;

    public HomeClockView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mLauncher = Launcher.getLauncher(context);
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        getHolder().addCallback(this);
        setZOrderOnTop(false);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mAttached = true;
        for (String key : new String[] {ENABLED_SETTING, STYLE_SETTING, DYNAMIC_SETTING,
                SMALL_SETTING, MAIN_PAGE_ONLY_SETTING}) {
            getContext().getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(key), false, mSettingsObserver);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_PREFERRED_ACTIVITY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        getContext().registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        mLauncher.getStateManager().addStateListener(this);
        mObservedTree = getViewTreeObserver();
        mObservedTree.addOnPreDrawListener(mPreDraw);
        mRenderedConfig.setTo(getResources().getConfiguration());
        mSettingsDirty = true;
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        mAttached = false;
        mStateTransitionRunning = false;
        mStateAlphaAnimating = false;
        if (mObservedTree != null && mObservedTree.isAlive()) {
            mObservedTree.removeOnPreDrawListener(mPreDraw);
        }
        mObservedTree = null;
        mUnlockDuration = 0;
        mAppliedSurfaceAlpha = Float.NaN;
        if (mSurfaceAlphaTransaction != null) {
            mSurfaceAlphaTransaction.close();
            mSurfaceAlphaTransaction = null;
        }
        dropHost();
        resetPageTransform();
        releaseClock();
        mLauncher.getStateManager().removeStateListener(this);
        getContext().getContentResolver().unregisterContentObserver(mSettingsObserver);
        getContext().unregisterReceiver(mReceiver);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) prepareHost();
        else dropHost();
        if (mAttached) update();
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        int diff = newConfig.diff(mRenderedConfig);
        mRenderedConfig.setTo(newConfig);
        if (mAttached && (diff & REFRESH_CONFIG) != 0) {
            releaseClock();
            mRetryCount = 0;
            update();
        }
    }

    private void prepareHost() {
        mHostToken++;
        mHostReady = false;
        if (!mAttached || !mSurfaceReady || getWindowVisibility() != VISIBLE) return;
        int token = mHostToken;
        Runnable ready = () -> {
            if (token != mHostToken || !mAttached || !mSurfaceReady
                    || getWindowVisibility() != VISIBLE) return;
            mHostReady = true;
            updateClockAlpha();
            verifyConnection();
        };
        if (isHardwareAccelerated()) {
            getViewTreeObserver().registerFrameCommitCallback(ready);
            invalidate();
        } else {
            post(ready);
        }
    }

    private void dropHost() {
        mHostToken++;
        mHostReady = false;
    }

    private void verifyConnection() {
        Connection connection = mConnection;
        if (connection == null) return;
        UI_HELPER_EXECUTOR.execute(() -> {
            boolean alive = connection.confirmAttached();
            MAIN_EXECUTOR.execute(() -> {
                if (alive || mConnection != connection) return;
                releaseClock();
                mRetryCount = 0;
                requestRender();
            });
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (mAttached && hasWindowFocus) {
            mRetryCount = 0;
            update();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (mAttached) requestRender();
    }

    private void update() {
        if (!mAttached) return;
        if (mSettingsDirty) refreshSettings();
        if (!mEnabled) {
            mUnlockDuration = 0;
            resetPageTransform();
        }
        updateVisibility(mLauncher.getStateManager().getState());
    }

    private void refreshSettings() {
        mSettingsDirty = false;
        ResolveInfo home = getContext().getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
        mEnabled = home != null && home.activityInfo != null
                && getContext().getPackageName().equals(home.activityInfo.packageName)
                && Settings.Secure.getInt(getContext().getContentResolver(), ENABLED_SETTING, 0) != 0
                && (Settings.Secure.getInt(getContext().getContentResolver(), STYLE_SETTING, 0) > 0
                        || Settings.Secure.getInt(getContext().getContentResolver(), DYNAMIC_SETTING, 0) != 0);
        mMainPageOnly = Settings.Secure.getInt(
                getContext().getContentResolver(), MAIN_PAGE_ONLY_SETTING, 0) != 0;
    }

    public void onUnlockAnimation(boolean unlocked, long duration, long startDelay) {
        if (!mUnlockEligible) {
            mUnlockDuration = 0;
            return;
        }
        float scale = ValueAnimator.getDurationScale();
        if (duration <= 0 || scale <= 0) {
            mUnlockDuration = 0;
            return;
        }
        mUnlocking = unlocked;
        mUnlockStartTime = SystemClock.uptimeMillis() + Math.round(startDelay * scale);
        mUnlockDuration = Math.max(1L, Math.round(duration * scale));
        sendUnlockTiming();
    }

    private boolean addUnlockTiming(Bundle request) {
        if (mUnlockDuration <= 0 || SystemClock.uptimeMillis()
                > mUnlockStartTime + mUnlockDuration + 2000) return false;
        request.putBoolean("unlocked", mUnlocking);
        request.putLong("start_time", mUnlockStartTime);
        request.putLong("duration", mUnlockDuration);
        return true;
    }

    private void sendUnlockTiming() {
        Connection connection = mConnection;
        if (connection == null) return;
        Bundle request = new Bundle();
        request.putBinder("lifecycle", connection.lifetime);
        request.putBinder("renderer", connection.renderer);
        if (addUnlockTiming(request)) {
            UI_HELPER_EXECUTOR.execute(() -> connection.setUnlockTiming(request));
        }
    }

    private void updateVisibility(LauncherState state) {
        updateDrawerOnSheet();
        if (!mStateTransitionRunning) mStateAlpha = stateAlpha(state);
        setDrawerProgress(mLauncher.getAllAppsController().getProgress());
        if (!mEnabled) releaseClock(true);
        setVisibility(mEnabled ? VISIBLE : INVISIBLE);
        if (canRender()) requestRender();
        else if (!canKeep()) releaseClock();
    }

    public void setDrawerProgress(float progress) {
        if (!Float.isFinite(progress)) return;
        mDrawerProgress = Math.max(0f, Math.min(1f, progress));
        updateClockAlpha();
    }

    public void onWorkspacePageChanged() {
        if (mAttached && mEnabled) {
            updateClockAlpha();
        }
    }

    private void resetPageTransform() {
        if (Float.compare(getTranslationX(), 0f) != 0) setTranslationX(0f);
        if (Float.compare(getTranslationY(), 0f) != 0) setTranslationY(0f);
        if (Float.compare(getScaleX(), 1f) != 0) setScaleX(1f);
        if (Float.compare(getScaleY(), 1f) != 0) setScaleY(1f);
        if (isPivotSet()) resetPivot();
    }

    private void applyTransform() {
        mTransform.getValues(mTransformValues);
        float scaleX = mTransformValues[Matrix.MSCALE_X];
        float scaleY = mTransformValues[Matrix.MSCALE_Y];
        float tx = mTransformValues[Matrix.MTRANS_X];
        float ty = mTransformValues[Matrix.MTRANS_Y];
        if (!(scaleX > 0f) || !(scaleY > 0f) || !Float.isFinite(scaleX)
                || !Float.isFinite(scaleY) || !Float.isFinite(tx) || !Float.isFinite(ty)
                || (scaleX == 1f && scaleY == 1f && tx == 0f && ty == 0f)) {
            resetPageTransform();
            return;
        }
        if (Float.compare(getPivotX(), 0f) != 0) setPivotX(0f);
        if (Float.compare(getPivotY(), 0f) != 0) setPivotY(0f);
        if (Float.compare(getScaleX(), scaleX) != 0) setScaleX(scaleX);
        if (Float.compare(getScaleY(), scaleY) != 0) setScaleY(scaleY);
        if (Float.compare(getTranslationX(), tx) != 0) setTranslationX(tx);
        if (Float.compare(getTranslationY(), ty) != 0) setTranslationY(ty);
    }

    private boolean onPreDraw() {
        if (mEnabled) {
            mInPreDraw = true;
            try {
                Workspace<?> workspace = mLauncher.getWorkspace();
                if (mMainPageOnly && workspace != null) {
                    workspace.syncPageTransitionForHomeClock();
                }
                updateClockAlpha();
            } finally {
                mInPreDraw = false;
            }
        }
        return true;
    }

    private void applySurfaceAlpha(float alpha) {
        SurfaceControl sc = getSurfaceControl();
        if (sc == null || !sc.isValid()) {
            mAppliedSurfaceAlpha = Float.NaN;
            return;
        }
        if (Float.compare(mAppliedSurfaceAlpha, alpha) == 0) return;
        mAppliedSurfaceAlpha = alpha;
        if (mSurfaceAlphaTransaction == null) {
            mSurfaceAlphaTransaction = new SurfaceControl.Transaction();
        }
        mSurfaceAlphaTransaction.setAlpha(sc, alpha);
        AttachedSurfaceControl root = getRootSurfaceControl();
        if (root != null) {
            root.applyTransactionOnDraw(mSurfaceAlphaTransaction);
            if (!mInPreDraw && mAttached && getWindowVisibility() == VISIBLE) invalidate();
        } else {
            mSurfaceAlphaTransaction.apply();
        }
    }

    private void updateClockAlpha() {
        Workspace<?> workspace = mLauncher.getWorkspace();
        View dragLayer = mLauncher.getDragLayer();
        float pageAlpha = 1f;
        boolean unlockEligible = true;
        boolean pageTransitioning = false;
        boolean hasValidTransform = true;
        boolean follows = workspace != null && dragLayer != null
                && workspace.getParent() == dragLayer && dragLayer.getParent() == getParent();
        mTransform.reset();
        if (follows) {
            mTransform.setTranslate(dragLayer.getLeft() - getLeft(), dragLayer.getTop() - getTop());
            mTransform.preConcat(dragLayer.getMatrix());
            mTransform.preTranslate(workspace.getLeft(), workspace.getTop());
            mTransform.preConcat(workspace.getMatrix());
            mTransform.preTranslate(getLeft() - dragLayer.getLeft() - workspace.getLeft(),
                    getTop() - dragLayer.getTop() - workspace.getTop());
        }
        if (mMainPageOnly && workspace != null) {
            int pageCount = workspace.getChildCount();
            if (pageCount <= Workspace.DEFAULT_PAGE || !workspace.isMainPageScrollInitialized()) {
                unlockEligible = workspace.getCurrentPage() == Workspace.DEFAULT_PAGE;
                pageAlpha = unlockEligible ? 1f : 0f;
            } else {
                View mainPage = workspace.getPageAt(Workspace.DEFAULT_PAGE);
                float absProgress = Math.abs(workspace.getMainPageScrollProgress());
                unlockEligible = absProgress < 0.5f;
                pageTransitioning = workspace.isPageInTransition() && absProgress < 1f;
                if (mainPage == null) {
                    pageAlpha = 0f;
                } else {
                    float cosY = Math.abs((float) Math.cos(Math.toRadians(mainPage.getRotationY())));
                    float scaleX = mainPage.getScaleX() * cosY;
                    float scaleY = mainPage.getScaleY();
                    if (absProgress >= 1f) {
                        pageAlpha = 0f;
                    } else {
                        pageAlpha = mainPage.getAlpha();
                        if (mainPage instanceof CellLayout) {
                            View shortcuts = ((CellLayout) mainPage).getShortcutsAndWidgets();
                            if (shortcuts != null) {
                                pageAlpha *= shortcuts.getAlpha();
                            }
                        }
                        if (workspace.isRollPageTransitionActive()) {
                            pageAlpha *= Math.max(0f, 1f - absProgress);
                        }
                    }
                    if (scaleX < 0.01f || scaleY < 0.01f) {
                        pageAlpha = 0f;
                        hasValidTransform = false;
                    } else if (follows) {
                        int mainScroll = workspace.getScrollForPage(Workspace.DEFAULT_PAGE);
                        float pageX = dragLayer.getLeft() + workspace.getLeft()
                                + mainPage.getLeft() - mainScroll - getLeft();
                        float pageY = dragLayer.getTop() + workspace.getTop()
                                + mainPage.getTop() - getTop();
                        mPageTransform.setScale(scaleX, scaleY,
                                mainPage.getPivotX(), mainPage.getPivotY());
                        mPageTransform.postTranslate(pageX + mainPage.getTranslationX()
                                        + mainScroll - workspace.getScrollX(),
                                pageY + mainPage.getTranslationY());
                        mPageTransform.preTranslate(-pageX, -pageY);
                        mTransform.preConcat(mPageTransform);
                    }
                }
            }
        }
        if (hasValidTransform) {
            applyTransform();
        }
        float contentAlpha = (workspace == null ? 1f : workspace.getAlpha())
                * (dragLayer == null ? 1f : dragLayer.getAlpha());
        float drawerAlpha = mDrawerOnSheet
                ? mDrawerProgress * mDrawerProgress * (3f - 2f * mDrawerProgress) : 1f;
        float baseAlpha = drawerAlpha * mStateAlpha * Math.max(0f, Math.min(1f, contentAlpha));
        float alpha = baseAlpha * Math.max(0f, Math.min(1f, pageAlpha));
        applySurfaceAlpha(mHostReady ? alpha : 0f);
        boolean visible = mHostReady && (Math.round(alpha * 255f) > 0
                || (mStateTransitionRunning && pageAlpha > 0f)
                || (pageTransitioning && Math.round(baseAlpha * 255f) > 0));
        if (mContentVisible != visible || mUnlockEligible != unlockEligible) {
            mContentVisible = visible;
            mUnlockEligible = unlockEligible;
            sendContentVisibility();
        }
    }

    private void sendContentVisibility() {
        Connection connection = mConnection;
        if (connection == null) return;
        boolean visible = mContentVisible;
        boolean unlockEligible = mUnlockEligible;
        UI_HELPER_EXECUTOR.execute(() -> connection.setContentVisible(visible, unlockEligible));
    }

    private void updateDrawerOnSheet() {
        mDrawerOnSheet = mLauncher.getDeviceProfile().shouldShowAllAppsOnSheet(mLauncher);
    }

    private float stateAlpha(LauncherState state) {
        return state == LauncherState.NORMAL
                || (state == LauncherState.ALL_APPS && mDrawerOnSheet) ? 1f : 0f;
    }

    private boolean isFullscreenDrawerTransition(LauncherState toState) {
        return !mDrawerOnSheet && (toState == LauncherState.ALL_APPS
                || (toState == LauncherState.NORMAL
                        && mLauncher.getAllAppsController().getProgress() < 1f));
    }

    private static Interpolator drawerFadeInterpolator(LauncherState toState,
            StateAnimationConfig config) {
        if (toState == LauncherState.ALL_APPS) {
            return config.isUserControlled()
                    ? AllAppsSwipeController.HOME_CLOCK_FADE_OUT_MANUAL
                    : AllAppsSwipeController.HOME_CLOCK_FADE_OUT_ATOMIC;
        }
        return config.isUserControlled()
                ? AllAppsSwipeController.HOME_CLOCK_FADE_IN_MANUAL
                : AllAppsSwipeController.HOME_CLOCK_FADE_IN_ATOMIC;
    }

    @Override
    public void setState(LauncherState state) {
        mStateAlphaAnimating = false;
        updateDrawerOnSheet();
        mStateAlpha = stateAlpha(state);
        updateClockAlpha();
    }

    @Override
    public void setStateWithAnimation(LauncherState state,
            StateAnimationConfig config, PendingAnimation animation) {
        mStateAlphaAnimating = true;
        updateDrawerOnSheet();
        boolean fullscreenDrawer = isFullscreenDrawerTransition(state);
        Interpolator interpolator = fullscreenDrawer
                ? drawerFadeInterpolator(state, config)
                : config.getInterpolator(ANIM_WORKSPACE_FADE,
                        state.getWorkspacePageAlphaProvider(mLauncher).interpolator);
        animation.setFloat(this, STATE_ALPHA, stateAlpha(state), interpolator);
        animation.addEndListener(success -> {
            mStateAlphaAnimating = false;
            if (!success) {
                mStateTransitionRunning = false;
                if (!fullscreenDrawer) {
                    setState(mLauncher.getStateManager().getCurrentStableState());
                }
            }
        });
    }

    @Override
    public void onStateTransitionStart(LauncherState toState) {
        mStateTransitionRunning = true;
        if (!mStateAlphaAnimating) setState(toState);
        updateVisibility(toState);
    }

    @Override
    public void onStateTransitionComplete(LauncherState finalState) {
        mStateTransitionRunning = false;
        updateVisibility(finalState);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        mSurfaceReady = true;
        mAppliedSurfaceAlpha = Float.NaN;
        prepareHost();
        updateClockAlpha();
        requestRender();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        requestRender();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        mSurfaceReady = false;
        mAppliedSurfaceAlpha = Float.NaN;
        dropHost();
        if (!canKeep()) releaseClock();
        else updateClockAlpha();
    }

    private boolean canKeep() {
        return mAttached && mEnabled && getVisibility() == VISIBLE && getDisplay() != null;
    }

    private boolean canRender() {
        return mAttached && mSurfaceReady && mEnabled && getVisibility() == VISIBLE
                && getWindowVisibility() == VISIBLE && getDisplay() != null
                && getWidth() > 0 && getHeight() > 0 && getHostToken() != null;
    }

    private void requestRender() {
        if (!canRender()) return;
        if (getParent() instanceof View) {
            ((View) getParent()).getLocationOnScreen(mScreenPosition);
            mScreenPosition[0] += getLeft();
            mScreenPosition[1] += getTop();
        } else {
            getLocationOnScreen(mScreenPosition);
        }
        if (mRequested && mRequestWidth == getWidth() && mRequestHeight == getHeight()
                && mRequestX == mScreenPosition[0] && mRequestY == mScreenPosition[1]) return;
        releaseClock();
        mRequested = true;
        mRequestWidth = getWidth();
        mRequestHeight = getHeight();
        mRequestX = mScreenPosition[0];
        mRequestY = mScreenPosition[1];
        int generation = mGeneration;
        IBinder lifetime = new Binder();
        Bundle request = new Bundle();
        request.putBinder("lifecycle", lifetime);
        request.putBinder("host_token", getHostToken());
        request.putInt("display_id", getDisplay().getDisplayId());
        request.putInt("width", mRequestWidth);
        request.putInt("height", mRequestHeight);
        request.putInt("screen_x", mRequestX);
        request.putInt("screen_y", mRequestY);
        request.putBoolean("visible", mContentVisible);
        request.putBoolean("unlock_eligible", mUnlockEligible);
        addUnlockTiming(request);
        UI_HELPER_EXECUTOR.execute(() -> {
            ContentProviderClient client = null;
            SurfacePackage surface = null;
            Connection connection = null;
            try {
                client = getContext().getContentResolver().acquireUnstableContentProviderClient(PROVIDER);
                Bundle result = client == null ? null : client.call("render", null, request);
                surface = result == null ? null
                        : result.getParcelable("surface_package", SurfacePackage.class);
                IBinder renderer = result == null ? null : result.getBinder("renderer");
                if (surface != null && renderer != null) {
                    Connection ready = new Connection(client, lifetime, renderer);
                    connection = ready;
                    ready.death = () -> MAIN_EXECUTOR.execute(() -> {
                        if (mConnection == ready || mGeneration == generation) {
                            releaseClock();
                            mRetryCount = 0;
                            scheduleRetry();
                        }
                    });
                    renderer.linkToDeath(ready.death, 0);
                    SurfacePackage readySurface = surface;
                    MAIN_EXECUTOR.execute(() -> attach(generation, ready, readySurface));
                    return;
                }
            } catch (Exception e) {
                Log.w(TAG, "Cannot connect the home clock", e);
            }
            if (surface != null) surface.release();
            if (connection != null) connection.close();
            else if (client != null) new Connection(client, lifetime, null).close();
            MAIN_EXECUTOR.execute(() -> {
                if (mGeneration == generation) {
                    mRequested = false;
                    scheduleRetry();
                }
            });
        });
    }

    private void attach(int generation, Connection connection, SurfacePackage surface) {
        if (mGeneration != generation || !canRender()) {
            surface.release();
            if (mGeneration == generation) mRequested = false;
            boolean cancelUnlock = !mEnabled
                    || mLauncher.getStateManager().getState() != LauncherState.NORMAL;
            UI_HELPER_EXECUTOR.execute(() -> connection.close(cancelUnlock));
            return;
        }
        mConnection = connection;
        try {
            setChildSurfacePackage(surface);
            updateClockAlpha();
            Runnable attached = () -> {
                if (mConnection == connection && canRender()) {
                    UI_HELPER_EXECUTOR.execute(() -> {
                        boolean confirmed = connection.confirmAttached();
                        MAIN_EXECUTOR.execute(() -> {
                            if (mConnection != connection) return;
                            if (confirmed) {
                                mRetryCount = 0;
                                sendContentVisibility();
                                sendUnlockTiming();
                            } else {
                                releaseClock();
                                scheduleRetry();
                            }
                        });
                    });
                }
            };
            if (isHardwareAccelerated()) {
                getViewTreeObserver().registerFrameCommitCallback(attached);
                invalidate();
            } else {
                post(attached);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot attach the home clock", e);
            surface.release();
            releaseClock();
            scheduleRetry();
        }
    }

    private void scheduleRetry() {
        if (!canRender() || mRetryCount >= 3) return;
        mHandler.removeCallbacks(mRetry);
        mHandler.postDelayed(mRetry, 250L << mRetryCount++);
    }

    private void releaseClock() {
        releaseClock(false);
    }

    private void releaseClock(boolean cancelUnlock) {
        mGeneration++;
        mRequested = false;
        mHandler.removeCallbacks(mRetry);
        clearChildSurfacePackage();
        Connection connection = mConnection;
        mConnection = null;
        if (connection != null) {
            UI_HELPER_EXECUTOR.execute(() -> connection.close(cancelUnlock));
        }
    }

    private static final class Connection {
        final ContentProviderClient client;
        final IBinder lifetime;
        final IBinder renderer;
        IBinder.DeathRecipient death;
        boolean closed;

        Connection(ContentProviderClient client, IBinder lifetime, IBinder renderer) {
            this.client = client;
            this.lifetime = lifetime;
            this.renderer = renderer;
        }

        void setUnlockTiming(Bundle request) {
            if (closed) return;
            try {
                client.call("unlock", null, request);
            } catch (Exception e) {
                Log.w(TAG, "Cannot synchronize the home clock unlock", e);
            }
        }

        void setContentVisible(boolean visible, boolean unlockEligible) {
            if (closed) return;
            try {
                Bundle request = new Bundle();
                request.putBinder("lifecycle", lifetime);
                request.putBinder("renderer", renderer);
                request.putBoolean("visible", visible);
                request.putBoolean("unlock_eligible", unlockEligible);
                client.call("visibility", null, request);
            } catch (Exception e) {
                Log.w(TAG, "Cannot update the home clock visibility", e);
            }
        }

        boolean confirmAttached() {
            if (closed) return false;
            try {
                Bundle request = new Bundle();
                request.putBinder("lifecycle", lifetime);
                request.putBinder("renderer", renderer);
                Bundle result = client.call("attached", null, request);
                return result != null && result.getBoolean("attached");
            } catch (Exception e) {
                Log.w(TAG, "Cannot confirm the home clock attachment", e);
                return false;
            }
        }

        void close() {
            close(false);
        }

        void close(boolean cancelUnlock) {
            if (closed) return;
            closed = true;
            try {
                Bundle request = new Bundle();
                request.putBinder("lifecycle", lifetime);
                request.putBoolean("cancel_unlock", cancelUnlock);
                client.call("release", null, request);
            } catch (Exception e) {
                Log.w(TAG, "Cannot release the home clock", e);
            } finally {
                try {
                    if (renderer != null && death != null) renderer.unlinkToDeath(death, 0);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Cannot unlink the home clock renderer", e);
                } finally {
                    client.close();
                }
            }
        }
    }
}
