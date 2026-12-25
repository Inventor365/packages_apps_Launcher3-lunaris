/*
 * Copyright (C) 2015 The Android Open Source Project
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

package com.android.launcher3.settings;

import static androidx.preference.PreferenceFragmentCompat.ARG_PREFERENCE_ROOT;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;

import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.Set;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;

import com.android.launcher3.BuildConfig;
import com.android.launcher3.Flags;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.LauncherFiles;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.customization.IconDatabase;
import com.android.launcher3.customization.IconSurface;
import com.android.launcher3.icons.ThemedIconSettings;
import com.android.launcher3.settings.preferences.ColorPreference;
import com.android.launcher3.settings.preferences.CustomSeekBarPreference;
import com.android.launcher3.icons.pack.IconPackSettingsActivity;
import com.android.launcher3.shapes.IconShapeSettingsActivity;
import com.android.launcher3.shapes.ShapeTarget;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.settings.preference.ReloadingListPreference;
import com.android.launcher3.util.SettingsCache;

/**
 * Settings activity for Launcher.
 */
public class SettingsIcons extends ComposeSettingsActivity {

    private static final String NOTIFICATIONS_CATEGORY_KEY = "pref_icon_notifications_category";
    private static final String NOTIFICATION_DOTS_PREFERENCE_KEY = "pref_icon_badging";
    private static final String NOTIFICATION_BADGE_COUNT_KEY = "pref_notification_badge_count";
    private static final String NOTIFICATION_DOT_AVATAR_KEY = "pref_notification_dot_avatar";
    private static final String NOTIFICATION_DOT_BLOCK_LIST_ENABLED_KEY =
            "pref_notification_dot_block_list_enabled";
    private static final String NOTIFICATION_DOT_BLOCK_LIST_KEY = "pref_notification_dot_block_list";
    private static final String ICON_SHAPE_PREFERENCE_KEY = "pref_icon_shape";
    private static final String FOLDER_SHAPE_PREFERENCE_KEY = "pref_folder_shape";
    private static final String HOME_THEMED_ICONS_PREFERENCE_KEY = "pref_home_themed_icons";

    public static final String EXTRA_FRAGMENT_ARGS = ":settings:fragment_args";

    // Intent extra to indicate the pref-key to highlighted when opening the settings activity
    public static final String EXTRA_FRAGMENT_HIGHLIGHT_KEY = ":settings:fragment_args_key";
    // Intent extra to indicate the pref-key of the root screen when opening the settings activity
    public static final String EXTRA_FRAGMENT_ROOT_KEY = ARG_PREFERENCE_ROOT;

    private static final int DELAY_HIGHLIGHT_DURATION_MILLIS = 600;
    public static final String SAVE_HIGHLIGHTED_KEY = "android:preference_highlighted";

    private static final String KEY_THEMED_ICONS = ThemedIconSettings.KEY_THEMED_ICONS;
    private static final String KEY_THEMED_ICON_SCALE = ThemedIconSettings.KEY_ICON_SCALE;
    private static final String KEY_THEMED_ICON_COLOR_PRESET = ThemedIconSettings.KEY_COLOR_PRESET;
    private static final String KEY_THEMED_ICON_BACKGROUND = ThemedIconSettings.KEY_BACKGROUND_COLOR;
    private static final String KEY_THEMED_ICON_FOREGROUND = ThemedIconSettings.KEY_FOREGROUND_COLOR;

    private ContentObserver mThemedIconSettingsObserver;

    private static final String[] THEMED_ICON_SECURE_KEYS = {
            ThemedIconSettings.KEY_THEMED_ICONS,
            ThemedIconSettings.KEY_ICON_SCALE,
            ThemedIconSettings.KEY_COLOR_PRESET,
            ThemedIconSettings.KEY_BACKGROUND_COLOR,
            ThemedIconSettings.KEY_FOREGROUND_COLOR,
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mThemedIconSettingsObserver = new ContentObserver(new Handler(getMainLooper())) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                LauncherAppState.INSTANCE.executeIfCreated(app -> app.setNeedsRestart());
                Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
                if (fragment instanceof IconsSettingsFragment) {
                    ((IconsSettingsFragment) fragment).updatePreferences();
                }
            }
        };
        for (String key : THEMED_ICON_SECURE_KEYS) {
            getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(key), false, mThemedIconSettingsObserver);
        }

        Intent intent = getIntent();

        if (savedInstanceState == null) {
            Bundle args = intent.getBundleExtra(EXTRA_FRAGMENT_ARGS);
            if (args == null) {
                args = new Bundle();
            }

            String highlight = intent.getStringExtra(EXTRA_FRAGMENT_HIGHLIGHT_KEY);
            if (!TextUtils.isEmpty(highlight)) {
                args.putString(EXTRA_FRAGMENT_HIGHLIGHT_KEY, highlight);
            }
            String root = intent.getStringExtra(EXTRA_FRAGMENT_ROOT_KEY);
            if (!TextUtils.isEmpty(root)) {
                args.putString(EXTRA_FRAGMENT_ROOT_KEY, root);
            }

            final FragmentManager fm = getSupportFragmentManager();
            final Fragment f = fm.getFragmentFactory().instantiate(getClassLoader(),
                    getString(R.string.icons_settings_fragment_name));
            f.setArguments(args);
            // Display the fragment as the main content.
            fm.beginTransaction().replace(R.id.content_frame, f).commit();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        getContentResolver().unregisterContentObserver(mThemedIconSettingsObserver);
    }

    /**
     * This fragment shows the launcher preferences.
     */
    public static class IconsSettingsFragment extends ComposePreferenceFragment implements
            SettingsCache.OnChangeListener, SharedPreferences.OnSharedPreferenceChangeListener {

        private boolean mRestartOnResume = false;

        private ReloadingListPreference mIconPackPref;

        private ColorPreference mBackgroundColorPref;
        private ColorPreference mForegroundColorPref;

        @Override
        public void onCreate(@Nullable Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {

            getPreferenceManager().setSharedPreferencesName(LauncherFiles.SHARED_PREFERENCES_KEY);
            setPreferencesFromResource(R.xml.launcher_icons_preferences, rootKey);

            updatePreferences();

            LauncherPrefs.getPrefs(getContext())
                    .registerOnSharedPreferenceChangeListener(this);
        }

        @Override
        public void onDestroy() {
            super.onDestroy();
            LauncherPrefs.getPrefs(getContext()).unregisterOnSharedPreferenceChangeListener(this);
        }

        private void updatePreferences() {
            PreferenceScreen screen = getPreferenceScreen();
            initPreferencesRecursively(screen);

            if (getActivity() != null && !TextUtils.isEmpty(getPreferenceScreen().getTitle())) {
                getActivity().setTitle(getPreferenceScreen().getTitle());
            }
        }

        private void initPreferencesRecursively(PreferenceGroup group) {
            for (int i = group.getPreferenceCount() - 1; i >= 0; i--) {
                Preference preference = group.getPreference(i);
                if (preference instanceof PreferenceGroup) {
                    initPreferencesRecursively((PreferenceGroup) preference);
                }
                if (!initPreference(preference)) {
                    group.removePreference(preference);
                }
            }
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            if (ThemeManager.PREF_RESHAPE_PACK_ICONS.getSharedPrefKey().equals(key)) {
                updatePreferences();
                return;
            }
            switch (key) {
                case IconDatabase.KEY_ICON_PACK:
                case IconDatabase.KEY_DRAWER_ICON_PACK:
                    updatePreferences();
                    break;
            }
        }

        /**
         * Initializes a preference. This is called for every preference. Returning false here
         * will remove that preference from the list.
         */
        protected boolean initPreference(Preference preference) {
            switch (preference.getKey()) {
                case NOTIFICATIONS_CATEGORY_KEY:
                case NOTIFICATION_DOTS_PREFERENCE_KEY:
                case NOTIFICATION_BADGE_COUNT_KEY:
                case NOTIFICATION_DOT_AVATAR_KEY:
                case NOTIFICATION_DOT_BLOCK_LIST_ENABLED_KEY:
                    return BuildConfig.NOTIFICATION_DOTS_ENABLED;
                case NOTIFICATION_DOT_BLOCK_LIST_KEY:
                    if (!BuildConfig.NOTIFICATION_DOTS_ENABLED) {
                        return false;
                    }
                    setupNotificationDotBlocklistPreference(preference);
                    return true;
                case IconDatabase.KEY_ICON_PACK:
                    setupIconPackPreference(preference, IconSurface.HOME);
                    return true;
                case IconDatabase.KEY_DRAWER_ICON_PACK:
                    setupIconPackPreference(preference, IconSurface.DRAWER);
                    return true;
                case HOME_THEMED_ICONS_PREFERENCE_KEY:
                    setupHomeThemedIconsPreference((TwoStatePreference) preference);
                    return true;
                case ICON_SHAPE_PREFERENCE_KEY:
                    setupShapePreference(preference, ShapeTarget.ICON);
                    return Flags.enableLauncherIconShapes();
                case FOLDER_SHAPE_PREFERENCE_KEY:
                    setupShapePreference(preference, ShapeTarget.FOLDER);
                    return Flags.enableLauncherIconShapes();
                case KEY_THEMED_ICONS:
                    setupThemedIconsSwitch(preference);
                    return true;
                case KEY_THEMED_ICON_SCALE:
                    setupThemedIconScale(preference);
                    return true;
                case KEY_THEMED_ICON_COLOR_PRESET:
                    setupThemedIconColorPreset(preference);
                    return true;
                case KEY_THEMED_ICON_BACKGROUND:
                    mBackgroundColorPref = (ColorPreference) preference;
                    setupThemedIconColor(preference, true /* background */);
                    return true;
                case KEY_THEMED_ICON_FOREGROUND:
                    mForegroundColorPref = (ColorPreference) preference;
                    setupThemedIconColor(preference, false /* background */);
                    return true;
            }

            return true;
        }

        @Override
        public void onResume() {
            super.onResume();
            updatePreferences();

            if (mRestartOnResume) {
                recreateActivityNow();
            }
        }

        @Override
        public void onSettingsChanged(boolean isEnabled) {
            // Developer options changed, try recreate
            tryRecreateActivity();
        }

        /**
         * Tries to recreate the preference
         */
        protected void tryRecreateActivity() {
            if (isResumed()) {
                recreateActivityNow();
            } else {
                mRestartOnResume = true;
            }
        }

        private void recreateActivityNow() {
            Activity activity = getActivity();
            if (activity != null) {
                activity.recreate();
            }
        }

        private void setupIconPackPreference(Preference preference, IconSurface surface) {
            preference.setSummary(surface == IconSurface.DRAWER
                    ? IconDatabase.getDrawerLabel(getContext())
                    : IconDatabase.getGlobalLabel(getContext()));
            preference.setOnPreferenceClickListener(p -> {
                startActivity(IconPackSettingsActivity.createIntent(getContext(), surface));
                return true;
            });
        }

        private void setupHomeThemedIconsPreference(TwoStatePreference preference) {
            ThemeManager themeManager = ThemeManager.INSTANCE.get(getContext());
            preference.setChecked(themeManager.isIconThemeEnabled());
            preference.setOnPreferenceChangeListener((p, newValue) -> {
                themeManager.setMonoThemeEnabled((Boolean) newValue);
                return true;
            });
        }

        private void setupNotificationDotBlocklistPreference(Preference preference) {
            Context context = getContext();
            if (context == null) {
                return;
            }
            Set<String> blocked = LauncherPrefs.getPrefs(context)
                    .getStringSet(LauncherPrefs.NOTIFICATION_DOT_BLOCK_LIST_KEY, null);
            int count = blocked == null ? 0 : blocked.size();
            preference.setSummary(count == 0
                    ? context.getString(R.string.notification_dot_block_list_apps_summary)
                    : context.getString(R.string.notification_dot_block_list_apps_count, count));
            preference.setOnPreferenceClickListener(p -> {
                startActivity(new Intent(context, NotificationDotBlocklistActivity.class));
                return true;
            });
        }

        private void setupShapePreference(Preference preference, ShapeTarget target) {
            Context context = getContext();
            boolean blockedByIconPack = target == ShapeTarget.ICON
                    && !IconDatabase.VALUE_DEFAULT.equals(
                            IconDatabase.getPack(context, IconSurface.HOME))
                    && !IconDatabase.VALUE_DEFAULT.equals(
                            IconDatabase.getPack(context, IconSurface.DRAWER))
                    && !LauncherPrefs.get(context).get(ThemeManager.PREF_RESHAPE_PACK_ICONS);
            preference.setEnabled(!blockedByIconPack);
            preference.setSummary(blockedByIconPack
                    ? context.getString(R.string.icon_shape_unavailable_pack_summary)
                    : IconShapeSettingsActivity.getCurrentShapeLabel(context, target));
            preference.setOnPreferenceClickListener(p -> {
                startActivity(IconShapeSettingsActivity.createIntent(getContext(), target));
                return true;
            });
        }

        private void setupThemedIconsSwitch(Preference preference) {
            ((TwoStatePreference) preference)
                    .setChecked(ThemedIconSettings.isThemedIconsEnabled(getContext()));
            preference.setOnPreferenceChangeListener((p, newValue) -> {
                Settings.Secure.putInt(getContext().getContentResolver(),
                        ThemedIconSettings.KEY_THEMED_ICONS, ((Boolean) newValue) ? 1 : 0);
                return true;
            });
        }

        private void setupThemedIconScale(Preference preference) {
            CustomSeekBarPreference scalePref = (CustomSeekBarPreference) preference;
            scalePref.setValue(ThemedIconSettings.getIconScale(getContext()));
            scalePref.setOnPreferenceChangeListener((p, newValue) -> {
                Settings.Secure.putInt(getContext().getContentResolver(),
                        ThemedIconSettings.KEY_ICON_SCALE, (Integer) newValue);
                return true;
            });
        }

        private void setupThemedIconColorPreset(Preference preference) {
            ListPreference presetPref = (ListPreference) preference;
            String current = ThemedIconSettings.getColorPreset(getContext());
            presetPref.setValue(current);
            updateColorPrefsVisibility(current);
            presetPref.setOnPreferenceChangeListener((p, newValue) -> {
                String preset = (String) newValue;
                Settings.Secure.putString(getContext().getContentResolver(),
                        ThemedIconSettings.KEY_COLOR_PRESET, preset);
                updateColorPrefsVisibility(preset);
                return true;
            });
        }

        private void updateColorPrefsVisibility(String preset) {
            boolean showCustomColors = ThemedIconSettings.COLOR_PRESET_CUSTOM.equals(preset);
            if (mBackgroundColorPref != null) {
                mBackgroundColorPref.setVisible(showCustomColors);
            }
            if (mForegroundColorPref != null) {
                mForegroundColorPref.setVisible(showCustomColors);
            }
        }

        private void setupThemedIconColor(Preference preference, boolean background) {
            ColorPreference colorPref = (ColorPreference) preference;
            int current = background
                    ? ThemedIconSettings.getBackgroundColor(getContext())
                    : ThemedIconSettings.getForegroundColor(getContext());
            colorPref.setValue(current);
            colorPref.setOnPreferenceChangeListener((p, newValue) -> {
                Settings.Secure.putString(getContext().getContentResolver(),
                        background ? ThemedIconSettings.KEY_BACKGROUND_COLOR
                                : ThemedIconSettings.KEY_FOREGROUND_COLOR,
                        String.valueOf((int) (Integer) newValue));
                Settings.Secure.putString(getContext().getContentResolver(),
                        ThemedIconSettings.KEY_COLOR_PRESET,
                        ThemedIconSettings.COLOR_PRESET_CUSTOM);
                return true;
            });
        }
    }

    public interface OnResumePreferenceCallback {
        void onResume();
    }
}
