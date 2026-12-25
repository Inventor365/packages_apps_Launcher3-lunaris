/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.customization;

import static com.android.launcher3.LauncherSettings.Favorites.CONTAINER_ALL_APPS_PREDICTION;
import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_APPLICATION;
import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT;
import static com.android.launcher3.icons.BitmapInfo.FLAG_THEMED;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.icons.BitmapInfo.DrawableCreationFlags;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;

public enum IconSurface {
    HOME,
    DRAWER;

    @NonNull
    public static IconSurface forItem(@Nullable ItemInfo info) {
        if (info == null) {
            return HOME;
        }
        return info instanceof AppInfo || info.container == CONTAINER_ALL_APPS_PREDICTION
                ? DRAWER : HOME;
    }

    @NonNull
    public static IconSurface forView(@Nullable View view) {
        if (view instanceof BubbleTextView btv) {
            return btv.getIconSurface();
        }
        return view instanceof FolderIcon icon ? icon.getIconSurface() : HOME;
    }

    public static boolean hasSeparateIcons(@NonNull Context context, @NonNull ItemInfo info) {
        return HOME.isThemed(context) != DRAWER.isThemed(context)
                || IconDatabase.isDrawerIconSeparate(
                        context, info.getTargetComponent(), info.user);
    }

    public boolean needsThemedBitmaps(
            @NonNull Context context, @NonNull ThemeManager themeManager) {
        return IconDatabase.isDrawerPackSeparate(context)
                ? themeManager.isIconThemeEnabled(this)
                : themeManager.isAnyIconThemeEnabled();
    }

    public boolean isThemed(@NonNull Context context) {
        return ThemeManager.INSTANCE.get(context).isIconThemeEnabled(this);
    }

    @DrawableCreationFlags
    public int getThemeFlag(@NonNull Context context) {
        return isThemed(context) ? FLAG_THEMED : 0;
    }

    public boolean isIconLoadedFor(@NonNull Context context, @NonNull ItemInfoWithIcon info) {
        if (this == HOME && info.iconSurface == HOME) {
            return true;
        }
        if ((info.itemType != ITEM_TYPE_APPLICATION && info.itemType != ITEM_TYPE_DEEP_SHORTCUT)
                || info.getTargetComponent() == null) {
            return true;
        }
        return info.iconSurface == (IconDatabase.isDrawerIconSeparate(
                context, info.getTargetComponent(), info.user) ? this : HOME);
    }
}
