/*
 * Copyright (C) 2026 The Android Open Source Project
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

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.Utilities;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.uioverrides.QuickstepLauncher;

/** Geometry and timing for closing an app onto a live folder cover. */
public record FolderCoverCloseAnimation(RectF bounds, float cornerRadius) {

    @Nullable
    public static FolderCoverCloseAnimation from(QuickstepLauncher launcher, @Nullable View view) {
        FolderIcon folder = FolderIcon.getAppCloseCover(view);
        if (folder == null || !folder.isAttachedToWindow()) {
            return null;
        }

        RectF localBounds = new RectF();
        folder.getCoverBounds(localBounds);
        if (localBounds.isEmpty()) {
            return null;
        }

        Rect coverBounds = new Rect();
        localBounds.round(coverBounds);
        RectF targetBounds = new RectF();
        Utilities.getBoundsForViewInDragLayer(launcher.getDragLayer(), folder, coverBounds,
                true /* ignoreTransform */, null, targetBounds);
        launcher.offsetBoundsXToHotseatIfApplicable(targetBounds, folder);
        return new FolderCoverCloseAnimation(targetBounds, folder.getPreviewBackgroundCornerRadius());
    }

    public float getWindowAlpha(float progress) {
        // Reveal the cover as the app approaches it, with no visible overlap at the endpoint.
        float t = Utilities.boundToRange((progress - 0.72f) / 0.24f, 0f, 1f);
        return 1f - t * t * (3f - 2f * t);
    }

    public float getWindowCornerRadius(float startRadius, float progress) {
        return Utilities.mapRange(progress, startRadius, cornerRadius);
    }
}
