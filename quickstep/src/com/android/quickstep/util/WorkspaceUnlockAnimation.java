/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.quickstep.util;

public interface WorkspaceUnlockAnimation {
    float CLOCK_LANDING_FRACTION = 0.594f;

    boolean prepareForUnlock();

    boolean finishPreparation();

    boolean isPrepared();

    boolean isFinished();

    float getUnlockAmount();

    void setUnlockAmount(float amount);

    long getDuration(long requestedDuration);

    long getClockDuration(long requestedDuration);

    void reset();
}
