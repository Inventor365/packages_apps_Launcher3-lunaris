/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.icons;

import android.content.Context;

import com.android.launcher3.customization.IconSurface;
import com.android.launcher3.graphics.ThemeManager;

final class DrawerIconProvider extends ThirdPartyIconProvider {

    private final ThirdPartyIconProvider mHomeProvider;

    DrawerIconProvider(Context context, ThirdPartyIconProvider homeProvider) {
        super(context, ThemeManager.INSTANCE.get(context));
        mHomeProvider = homeProvider;
    }

    @Override
    protected IconSurface getSurface() {
        return IconSurface.DRAWER;
    }

    @Override
    protected ThemeData getThemeDataForPackage(String packageName) {
        return mHomeProvider.getThemeDataForPackage(packageName);
    }
}
