/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.android.launcher3.settings.compose

import android.content.*
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.customization.IconDatabase
import com.android.launcher3.customization.IconSurface
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BitmapInfo.Companion.FLAG_NO_BADGE
import com.android.launcher3.lineage.trust.TrustAppsActivity
import com.android.launcher3.lineage.trust.db.TrustComponent
import com.android.launcher3.settings.ComposeSettingsActivity
import com.android.launcher3.settings.PinnedAppsActivity
import com.android.launcher3.util.PackageManagerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SettingsAppScreens {
    @JvmStatic
    fun showPinnedApps(activity: ComposeSettingsActivity) {
        activity.setContent { HomeSettingsTheme { PinnedAppsScreen(activity::finish) } }
    }

    @JvmStatic
    fun showNotificationDotBlocklist(activity: ComposeSettingsActivity) {
        activity.setContent {
            HomeSettingsTheme { NotificationDotBlocklistScreen(activity::finish) }
        }
    }

    @JvmStatic
    fun showIconPacks(activity: ComposeSettingsActivity, surface: IconSurface) {
        activity.setContent { HomeSettingsTheme { IconPacksScreen(activity::finish, surface) } }
    }
}

private data class AppChoice(val key: String, val label: String, val icon: Drawable?)

@Composable
private fun AppListScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.(String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets =
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        topBar = {
            SettingsTopAppBar(
                title = title,
                onBack = onBack,
                actions = actions,
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .then(settingsEntryMotion()),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                Modifier.widthIn(max = 840.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item("search") {
                    SettingsSearchField(
                        query,
                        { query = it },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    )
                }
                content(query.trim())
            }
        }
    }
}

@Composable
private fun packageRevision(): Int {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycle) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    revision++
                }
            }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
        context.registerReceiver(receiver, filter)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycle.addObserver(observer)
        onDispose {
            context.unregisterReceiver(receiver)
            lifecycle.removeObserver(observer)
        }
    }
    return revision
}

@Composable
private fun PinnedAppsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { LauncherPrefs.getPrefs(context) }
    val revision = packageRevision()
    var pinned by remember {
        mutableStateOf(
            prefs.getStringSet(PinnedAppsActivity.PREF_PINNED_APPS_LIST, emptySet())!!.toSet()
        )
    }
    LaunchedEffect(revision) {
        pinned =
            prefs
                .getStringSet(PinnedAppsActivity.PREF_PINNED_APPS_LIST, emptySet())
                .orEmpty()
                .toSet()
    }
    val apps by
        produceState<List<AppChoice>?>(null, revision) {
            value =
                withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    pm.queryIntentActivities(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                            0,
                        )
                        .map {
                            AppChoice(
                                ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                                    .flattenToString(),
                                it.loadLabel(pm).toString(),
                                it.loadIcon(pm),
                            )
                        }
                        .distinctBy { it.key }
                        .sortedBy { it.label.lowercase() }
                }
        }
    AppListScaffold(stringResource(R.string.pref_pinned_apps_list_title), onBack) { query ->
        val filtered = apps?.filter { it.label.contains(query, true) }
        if (filtered == null) item("loading") { AppLoading() }
        else {
            if (filtered.isEmpty()) item("empty") { EmptyApps(query) }
            items(filtered, key = { it.key }) { app ->
                val checked = app.key in pinned
                AppChoiceRow(
                    app,
                    checked,
                    Modifier.animateItem().toggleable(checked, role = Role.Checkbox) {
                        pinned = if (it) pinned + app.key else pinned - app.key
                        prefs
                            .edit()
                            .putStringSet(PinnedAppsActivity.PREF_PINNED_APPS_LIST, pinned.toSet())
                            .apply()
                    },
                ) {
                    Checkbox(checked, onCheckedChange = null)
                }
            }
        }
    }
}

@Composable
private fun NotificationDotBlocklistScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { LauncherPrefs.getPrefs(context) }
    val revision = packageRevision()
    var blocked by remember {
        mutableStateOf(
            prefs.getStringSet(LauncherPrefs.NOTIFICATION_DOT_BLOCK_LIST_KEY, emptySet())
                .orEmpty()
                .toSet()
        )
    }
    LaunchedEffect(revision) {
        blocked =
            prefs
                .getStringSet(LauncherPrefs.NOTIFICATION_DOT_BLOCK_LIST_KEY, emptySet())
                .orEmpty()
                .toSet()
    }
    val apps by
        produceState<List<AppChoice>?>(null, revision) {
            value =
                withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    pm.queryIntentActivities(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                            0,
                        )
                        .map {
                            AppChoice(
                                it.activityInfo.packageName,
                                it.loadLabel(pm).toString(),
                                it.loadIcon(pm),
                            )
                        }
                        .distinctBy { it.key }
                        .sortedBy { it.label.lowercase() }
                }
        }
    AppListScaffold(stringResource(R.string.notification_dot_block_list_apps_title), onBack) { query ->
        val filtered = if (query.isEmpty()) {
            apps
        } else {
            apps?.filter {
                it.label.contains(query, true) || it.key.contains(query, true)
            }
        }
        if (filtered == null) item("loading") { AppLoading() }
        else {
            if (filtered.isEmpty()) item("empty") { EmptyApps(query) }
            items(filtered, key = { it.key }) { app ->
                val checked = app.key in blocked
                AppChoiceRow(
                    app,
                    checked,
                    Modifier.animateItem().toggleable(checked, role = Role.Checkbox) {
                        blocked = if (it) blocked + app.key else blocked - app.key
                        prefs
                            .edit()
                            .putStringSet(
                                LauncherPrefs.NOTIFICATION_DOT_BLOCK_LIST_KEY,
                                HashSet(blocked),
                            )
                            .apply()
                    },
                ) {
                    Checkbox(checked, onCheckedChange = null)
                }
            }
        }
    }
}

@Composable
private fun IconPacksScreen(onBack: () -> Unit, surface: IconSurface) {
    val context = LocalContext.current
    val revision = packageRevision()
    var selected by remember { mutableStateOf(IconDatabase.getSelection(context, surface)) }
    val prefs = LauncherPrefs.get(context)
    val shapeRevision = shapeRevision()
    var reshape by
        remember(revision, shapeRevision) {
            mutableStateOf(prefs.get(ThemeManager.PREF_RESHAPE_PACK_ICONS))
        }
    val packs by
        produceState<List<AppChoice>?>(null, revision) {
            selected = IconDatabase.getSelection(context, surface)
            value =
                withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val sameAsHome =
                        if (surface == IconSurface.DRAWER)
                            listOf(
                                AppChoice(
                                    IconDatabase.VALUE_SAME_AS_HOME,
                                    context.getString(R.string.icon_surface_same_as_home),
                                    null,
                                )
                            )
                        else emptyList<AppChoice>()
                    sameAsHome +
                        AppChoice(
                            IconDatabase.VALUE_DEFAULT,
                            context.getString(R.string.icon_pack_default_label),
                            null,
                        ) +
                        iconPackActions
                            .flatMap {
                                pm.queryIntentActivities(
                                    Intent(it),
                                    android.content.pm.PackageManager.GET_META_DATA,
                                )
                            }
                            .map {
                                AppChoice(
                                    it.activityInfo.packageName,
                                    it.loadLabel(pm).toString(),
                                    it.loadIcon(pm),
                                )
                            }
                            .distinctBy { it.key }
                            .sortedBy { it.label.lowercase() }
                }
        }
    val hasPack =
        remember(selected, revision, shapeRevision) {
            IconDatabase.getPack(context, surface) != IconDatabase.VALUE_DEFAULT
        }
    val preview by
        produceState<List<Drawable>>(emptyList(), selected, revision, reshape, shapeRevision) {
            val apps = loadPreviewApps(context.applicationContext, 8, surface)
            val theme = ThemeManager.INSTANCE.get(context)
            value =
                apps.map { app ->
                    val flags =
                        app.resolveIconCreationFlags(
                            context,
                            FLAG_NO_BADGE or surface.getThemeFlag(context),
                        )
                    app.bitmap.newIcon(
                        context,
                        flags,
                        if (app.supportsCustomShapes(flags)) theme.iconShapeData.value else null,
                    )
                }
        }
    AppListScaffold(
        stringResource(
            if (surface == IconSurface.DRAWER) R.string.icon_pack_drawer_title
            else R.string.icon_pack_title
        ),
        onBack,
        actions = {
            IconButton(
                shapes = IconButtonDefaults.shapes(),
                onClick = {
                    val intent =
                        PackageManagerHelper.getMarketSearchIntent(
                            context,
                            context.getString(R.string.icon_pack_title),
                        )
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.icon_pack_no_market, Toast.LENGTH_SHORT)
                            .show()
                    }
                },
            ) {
                Icon(Icons.Rounded.Add, stringResource(R.string.icon_pack_add))
            }
        },
    ) { query ->
        if (query.isEmpty())
            item("reshape") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceBright,
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(
                                value = reshape,
                                enabled = hasPack,
                                role = Role.Switch,
                                onValueChange = {
                                    prefs.put(ThemeManager.PREF_RESHAPE_PACK_ICONS, it)
                                    reshape = it
                                },
                            )
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.icon_shape_reshape_pack_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.icon_shape_reshape_pack_summary),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = reshape,
                            onCheckedChange = null,
                            enabled = hasPack,
                            colors = settingsSwitchColors(),
                        )
                    }
                }
            }
        if (query.isEmpty() && preview.isNotEmpty())
            item("preview") {
                SettingsPreviewCard {
                    LazyRow(
                        contentPadding = PaddingValues(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(preview) { AppIcon(it) }
                    }
                }
            }
        val filtered = packs?.filter { it.label.contains(query, true) }
        if (filtered == null) item("loading") { AppLoading() }
        else {
            if (filtered.isEmpty()) item("empty") { EmptyApps(query) }
            items(filtered, key = { it.key }) { app ->
                AppChoiceRow(
                    app,
                    selected == app.key,
                    Modifier.animateItem()
                        .selectable(
                            selected == app.key,
                            role = Role.RadioButton,
                            onClick = {
                                IconDatabase.setSelection(context, surface, app.key)
                                selected = app.key
                            },
                        ),
                ) {
                    val intent =
                        remember(app.key, revision) {
                            context.packageManager.getLaunchIntentForPackage(app.key)
                        }
                    if (intent != null)
                        IconButton(
                            shapes = IconButtonDefaults.shapes(),
                            onClick = {
                                try {
                                    context.startActivity(intent)
                                } catch (_: ActivityNotFoundException) {}
                            },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                stringResource(R.string.search_action_open, app.label),
                            )
                        }
                    RadioButton(selected == app.key, onClick = null)
                }
            }
        }
    }
}

@Composable
private fun AppChoiceRow(
    app: AppChoice,
    selected: Boolean,
    modifier: Modifier,
    trailing: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color =
            if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 88.dp)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (app.icon != null) AppIcon(app.icon)
            else Icon(Icons.Rounded.Palette, null, Modifier.size(48.dp))
            Text(
                app.label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            trailing()
        }
    }
}

@Composable
private fun AppIcon(drawable: Drawable) {
    AndroidView(
        factory = {
            ImageView(it).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        },
        modifier = Modifier.size(48.dp),
        update = { it.setImageDrawable(drawable) },
    )
}

@Composable
private fun AppLoading() {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        LoadingIndicator()
    }
}

@Composable
private fun EmptyApps(query: String) {
    Text(
        stringResource(R.string.all_apps_no_search_results, query),
        Modifier.padding(24.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val iconPackActions =
    listOf(
        "com.fede.launcher.THEME_ICONPACK",
        "com.anddoes.launcher.THEME",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "org.adw.launcher.THEMES",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
        "net.oneplus.launcher.icons.ACTION_PICK_ICON",
    )

class TrustAppsCompose(private val activity: TrustAppsActivity, private val secure: Boolean) {
    private data class Entry(
        val component: TrustComponent,
        val hidden: Boolean,
        val protected: Boolean,
    )

    private var entries by mutableStateOf<List<Entry>?>(null)
    private var help by mutableStateOf(false)

    init {
        activity.setContent { HomeSettingsTheme { Content() } }
    }

    fun setItems(items: List<TrustComponent>) {
        entries = items.distinctBy { it.packageName }.map { Entry(it, it.isHidden, it.isProtected) }
    }

    fun showHelp() {
        help = true
    }

    @Composable
    private fun Content() {
        var helpVisible by rememberSaveable { mutableStateOf(help) }
        LaunchedEffect(help) {
            if (help) {
                helpVisible = true
                help = false
            }
        }
        AppListScaffold(
            stringResource(R.string.trust_apps_manager_name),
            activity::finish,
            actions = {
                IconButton(shapes = IconButtonDefaults.shapes(), onClick = { helpVisible = true }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.HelpOutline,
                        stringResource(R.string.trust_apps_help),
                    )
                }
            },
        ) { query ->
            val filtered = entries?.filter { it.component.label.contains(query, true) }
            if (filtered == null) item("loading") { AppLoading() }
            else {
                if (filtered.isEmpty()) item("empty") { EmptyApps(query) }
                items(filtered, key = { it.component.packageName }) { entry ->
                    val component = entry.component
                    AppChoiceRow(
                        AppChoice(component.packageName, component.label, component.icon),
                        entry.hidden || entry.protected,
                        Modifier.animateItem(),
                    ) {
                        IconToggleButton(
                            shapes = IconButtonDefaults.toggleableShapes(),
                            checked = entry.hidden,
                            onCheckedChange = {
                                component.invertVisibility()
                                activity.onHiddenItemChanged(component)
                                setItems(entries.orEmpty().map { it.component })
                            },
                        ) {
                            Icon(
                                painterResource(
                                    if (entry.hidden) R.drawable.ic_hidden_locked
                                    else R.drawable.ic_hidden_unlocked
                                ),
                                stringResource(R.string.trust_apps_info_hidden),
                            )
                        }
                        if (secure)
                            IconToggleButton(
                                shapes = IconButtonDefaults.toggleableShapes(),
                                checked = entry.protected,
                                onCheckedChange = {
                                    component.invertProtection()
                                    activity.onProtectedItemChanged(component)
                                    setItems(entries.orEmpty().map { it.component })
                                },
                            ) {
                                Icon(
                                    painterResource(
                                        if (entry.protected) R.drawable.ic_protected_locked
                                        else R.drawable.ic_protected_unlocked
                                    ),
                                    stringResource(R.string.trust_apps_info_protected),
                                )
                            }
                    }
                }
            }
        }
        if (helpVisible)
            AlertDialog(
                onDismissRequest = { helpVisible = false },
                title = {
                    Text(
                        stringResource(R.string.trust_apps_help),
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Text(stringResource(R.string.trust_apps_info_hidden))
                        Text(stringResource(R.string.trust_apps_info_protected))
                        if (!secure) Text(stringResource(R.string.trust_apps_no_lock_error))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { helpVisible = false }) {
                        Text(stringResource(android.R.string.ok))
                    }
                },
            )
    }
}
