/*
 * Copyright (C) 2020 Shift GmbH
 * Copyright (C) 2026 crDroid Android Project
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

package com.android.launcher3.icons.pack;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.preference.PreferenceFragmentCompat;
import com.android.launcher3.customization.IconSurface;
import com.android.launcher3.settings.ComposeSettingsActivity;
import com.android.launcher3.settings.compose.SettingsAppScreens;

public final class IconPackSettingsActivity extends ComposeSettingsActivity {
    public static final String EXTRA_FRAGMENT_ARGS = ":settings:fragment_args";
    public static final String EXTRA_FRAGMENT_HIGHLIGHT_KEY = ":settings:fragment_args_key";
    public static final String EXTRA_FRAGMENT_ROOT_KEY = PreferenceFragmentCompat.ARG_PREFERENCE_ROOT;
    private static final String EXTRA_SURFACE = "icon_surface";

    public static Intent createIntent(Context context, IconSurface surface) {
        return new Intent(context, IconPackSettingsActivity.class)
                .putExtra(EXTRA_SURFACE, surface.name());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        IconSurface surface =
                IconSurface.DRAWER.name().equals(getIntent().getStringExtra(EXTRA_SURFACE))
                        ? IconSurface.DRAWER : IconSurface.HOME;
        SettingsAppScreens.showIconPacks(this, surface);
    }
}
