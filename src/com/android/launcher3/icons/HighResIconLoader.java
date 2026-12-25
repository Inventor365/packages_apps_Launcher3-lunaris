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
package com.android.launcher3.icons;

import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_APPLICATION;

import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.drawable.Drawable;
import android.os.UserHandle;
import android.util.DisplayMetrics;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.android.launcher3.Flags;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.customization.IconSurface;
import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.icons.BaseIconFactory.IconOptions;
import com.android.launcher3.icons.cache.LauncherActivityCachingLogic;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.pm.UserCache;
import com.android.launcher3.util.ComponentKey;
import com.android.launcher3.util.UserIconInfo;

public final class HighResIconLoader {

    private static final String TAG = "HighResIconLoader";

    private HighResIconLoader() { }

    public static final class Result {
        @NonNull public final BitmapInfo bitmapInfo;
        @Nullable public final IconShape iconShape;
        @NonNull public final ShapeDelegate shapeDelegate;

        Result(@NonNull BitmapInfo bitmapInfo, @Nullable IconShape iconShape,
                @NonNull ShapeDelegate shapeDelegate) {
            this.bitmapInfo = bitmapInfo;
            this.iconShape = iconShape;
            this.shapeDelegate = shapeDelegate;
        }
    }

    public static boolean canRender(@NonNull ItemInfoWithIcon info) {
        BitmapInfo bitmap = info.bitmap;
        return info.itemType == ITEM_TYPE_APPLICATION
                && info.getTargetComponent() != null
                && bitmap != null
                && bitmap.canPersist()
                && !info.isArchived()
                && !info.shouldShowPendingIcon()
                && !(info instanceof WorkspaceItemInfo wii && wii.hasPromiseIconUi());
    }

    @WorkerThread
    @Nullable
    public static Result render(@NonNull Context context, @NonNull ItemInfoWithIcon info,
            @NonNull BitmapInfo source, int size) {
        try {
            return renderInternal(context.getApplicationContext(), info, source, size);
        } catch (Exception e) {
            Log.w(TAG, "Unable to render high resolution icon for " + info.getTargetComponent(),
                    e);
            return null;
        }
    }

    @Nullable
    private static Result renderInternal(Context context, ItemInfoWithIcon info,
            BitmapInfo source, int size) {
        Intent intent = info.getIntent();
        if (intent == null || size <= 0) {
            return null;
        }
        LauncherActivityInfo activityInfo =
                context.getSystemService(LauncherApps.class).resolveActivity(intent, info.user);
        if (activityInfo == null) {
            return null;
        }

        int iconDpi = DisplayMetrics.DENSITY_XXXHIGH;
        IconProvider iconProvider = LauncherAppState.getInstance(context)
                .getIconCache().getIconProvider();
        Drawable icon = iconProvider.getIcon(activityInfo.getActivityInfo(), iconDpi);
        if (icon == null
                || icon instanceof BitmapInfo.Extender
                || context.getPackageManager().isDefaultApplicationIcon(icon)) {
            return null;
        }

        ThemeManager themeManager = ThemeManager.INSTANCE.get(context);
        UserCache userCache = UserCache.INSTANCE.get(context);
        BaseIconFactory factory = new BaseIconFactory(context, iconDpi, size,
                Flags.enableLauncherIconShapes(),
                new PerAppIconThemeController(context, themeManager, IconSurface.HOME)) {
            @Override
            protected UserIconInfo getUserInfo(UserHandle user) {
                return userCache.getUserInfo(user);
            }
        };
        IconOptions options = new IconOptions()
                .setUser(activityInfo.getUser())
                .setSourceHint(new SourceHint(
                        new ComponentKey(activityInfo.getComponentName(), activityInfo.getUser()),
                        LauncherActivityCachingLogic.INSTANCE, null, false))
                .setExtractedColor(source.color);
        BitmapInfo rendered = factory.createBadgedIconBitmap(icon, options);

        if (rendered.icon == null
                || rendered.icon.getWidth() != size
                || rendered.icon.getHeight() != size
                || !rendered.canPersist()
                || rendered.isFullBleed() != source.isFullBleed()
                || supportsTheme(rendered) != supportsTheme(source)) {
            return null;
        }

        BitmapInfo highRes = new BitmapInfo(
                rendered.icon,
                rendered.color,
                source.getFlags(),
                rendered.getDefaultIconShape(),
                rendered.getThemedBitmap(),
                source.getBadgeInfo(),
                rendered.getDelegateFactory());

        ShapeDelegate shapeDelegate = themeManager.getIconShape();
        IconShape iconShape = null;
        if (Flags.enableLauncherIconShapes() && highRes.isFullBleed()) {
            iconShape = GraphicsUtils.generateIconShape(size, shapeDelegate.getPath((float) size));
        }
        return new Result(highRes, iconShape, shapeDelegate);
    }

    private static boolean supportsTheme(BitmapInfo info) {
        ThemedBitmap themed = info.getThemedBitmap();
        return themed != null && themed != ThemedBitmap.NOT_SUPPORTED;
    }
}
