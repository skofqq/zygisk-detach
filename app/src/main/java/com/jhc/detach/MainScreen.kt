// Modified by skofqq in 2026: Material 3 Expressive redesign. Original: j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.pm.PackageManager
import android.os.UserManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jhc.detach.ui.theme.ProvideGlassBackdrop
import com.jhc.detach.ui.theme.glassSource
import com.jhc.detach.ui.theme.rememberGlassBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's sections, left to right as on the floating bar. */
private enum class Tab { HOME, APPS, PRESETS, SETTINGS }

/** Loads the app list once and shows it through the four tabs; pages that need the whole screen open over them. */
@Composable
internal fun MainScreen(packageManager: PackageManager, icons: AppIcons, version: String) {
    val context = LocalContext.current
    val userManager = context.getSystemService(UserManager::class.java)
    var state by remember { mutableStateOf<LoadState>(LoadState.Loading) }
    // what the module actually has detached; pending switch changes don't count until applied
    var applied by remember { mutableStateOf(emptySet<String>()) }
    var reloadKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(reloadKey) {
        state = LoadState.Loading
        val loaded = withContext(Dispatchers.IO) {
            try {
                loadApps(context.applicationContext, packageManager, userManager)
            } catch (e: Exception) {
                LoadState.Failed(message = e.message ?: e.toString())
            }
        }
        // together with the list: groups that change a moment later would leave it scrolled past their title
        if (loaded is LoadState.Loaded) applied = loaded.apps.filter { it.detached }.mapTo(HashSet()) { it.packageName }
        state = loaded
    }

    // takes over the module's list; switches the user moved but hasn't applied yet stay as they are
    fun syncApplied(list: Collection<String>) {
        val now = list.toHashSet()
        for (app in (state as? LoadState.Loaded)?.apps.orEmpty()) {
            val listed = app.packageName in now
            if (listed != (app.packageName in applied)) app.detached = listed
        }
        applied = now
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = context.resources
    val list = remember { AppListState() }
    val listState = rememberLazyListState()
    // results start from the top as the query or the filters change
    LaunchedEffect(list.query, list.filters, list.source) { listState.scrollToItem(0) }

    val apps = (state as? LoadState.Loaded)?.apps.orEmpty()
    val module = (state as? LoadState.Loaded)?.module

    // newest module release, checked once per start in the background (cached for a few hours)
    var latestModule by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        latestModule = withContext(Dispatchers.IO) { ModuleRelease.latest(context.applicationContext) }
    }
    var dismissedModule by remember { mutableStateOf(ModuleRelease.dismissed(context)) }
    var dismissedConflicts by remember { mutableStateOf(ConflictNotice.dismissed(context)) }
    // whether the hook is really running in Play Store; checked after loading and on every return
    // to the app (the user may have just opened Play Store to check)
    var hook by remember { mutableStateOf<HookState?>(null) }
    var hookCheck by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        hookCheck++
        onPauseOrDispose { }
    }
    // turned back on from the notice: it only takes effect after a reboot
    var enabledModule by rememberSaveable { mutableStateOf(false) }
    var confirmReboot by remember { mutableStateOf(false) }
    val notices = buildList {
        if (module == null) return@buildList
        when {
            module.removing -> add(ModuleNotice.Removing)
            module.updatePending || enabledModule -> add(ModuleNotice.Reboot)
            module.disabled -> add(ModuleNotice.Disabled)
            // a hook that works is the better proof, should the provider be one the check doesn't know
            hook == HookState.Working -> {}
            module.zygiskOff -> add(ModuleNotice.ZygiskOff)
            module.zygiskMissing -> add(ModuleNotice.ZygiskMissing)
        }
        val latest = latestModule
        val current = module.version
        // the hook only matters while nothing more basic is wrong
        if (isEmpty()) when (val h = hook) {
            is HookState.Failed -> add(ModuleNotice.HookFailed(h.error))
            HookState.NotLoaded -> add(ModuleNotice.HookMissing)
            else -> {}
        }
        val conflicts = module.conflicts.filter { it !in dismissedConflicts }
        if (conflicts.isNotEmpty()) add(ModuleNotice.Conflict(conflicts))
        if (latest != null && current != null && !module.updatePending &&
            latest != dismissedModule && isNewerVersion(latest, current)
        ) {
            if (module.own) add(ModuleNotice.Outdated(current.removePrefix("v"), latest))
        }
        if (latest != null && !module.own && !module.updatePending && latest != dismissedModule) {
            add(ModuleNotice.Switch(current?.removePrefix("v").orEmpty(), latest))
        }
    }
    fun restartStore() {
        scope.launch {
            withContext(Dispatchers.IO) { HookCheck.restartStore() }
            hook = null
            snackbarHostState.showSnackbar(resources.getString(R.string.hook_restarted))
        }
    }
    var installingModule by remember { mutableStateOf(false) }
    fun installModule() {
        if (installingModule) return
        installingModule = true
        scope.launch {
            // stays up until it is replaced, the download may take a while
            val progress = launch {
                snackbarHostState.showSnackbar(
                    resources.getString(R.string.module_installing), duration = SnackbarDuration.Indefinite
                )
            }
            val error = withContext(Dispatchers.IO) { ModuleRelease.install(context.applicationContext) }
            progress.cancel()
            installingModule = false
            // the module now waits for a reboot, and the reload shows that
            if (error == null) reloadKey++
            else snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_error, error))
        }
    }
    val onNoticeAction: (ModuleNotice) -> Unit = { notice ->
        when (notice) {
            ModuleNotice.Disabled -> scope.launch {
                if (withContext(Dispatchers.IO) { ModuleStatus.enable() }) enabledModule = true
            }
            ModuleNotice.Reboot -> confirmReboot = true
            ModuleNotice.Removing -> scope.launch {
                withContext(Dispatchers.IO) { ModuleStatus.keep() }
                reloadKey++
            }
            ModuleNotice.ZygiskOff, ModuleNotice.ZygiskMissing, is ModuleNotice.Conflict -> {}
            is ModuleNotice.Outdated, is ModuleNotice.Switch -> installModule()
            is ModuleNotice.HookFailed, ModuleNotice.HookMissing -> restartStore()
        }
    }
    val onNoticeDismiss: (ModuleNotice) -> Unit = { notice ->
        if (notice is ModuleNotice.Outdated) {
            ModuleRelease.dismiss(context, notice.latest)
            dismissedModule = notice.latest
        }
        if (notice is ModuleNotice.Switch) {
            ModuleRelease.dismiss(context, notice.latest)
            dismissedModule = notice.latest
        }
        if (notice is ModuleNotice.Conflict) {
            dismissedConflicts = dismissedConflicts + notice.modules
            ConflictNotice.dismiss(context, dismissedConflicts)
        }
    }
    if (confirmReboot) {
        RebootDialog(onConfirm = { confirmReboot = false; ModuleStatus.reboot() }, onDismiss = { confirmReboot = false })
    }
    // apps patched through root modules, scanned in the background as soon as the list is there,
    // so the presets page opens with them already in place
    var moduleApps by remember { mutableStateOf(emptyList<ModuleApp>()) }
    LaunchedEffect(state) {
        val loaded = state as? LoadState.Loaded ?: return@LaunchedEffect
        val installed = loaded.apps.filter { it.installed }.mapTo(HashSet()) { it.packageName }
        moduleApps = withContext(Dispatchers.IO) {
            try {
                ModuleScan.scan(installed)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    // icons decoded in the background, so the first scroll through the list doesn't stutter
    LaunchedEffect(state) {
        val loaded = state as? LoadState.Loaded ?: return@LaunchedEffect
        withContext(Dispatchers.Default) { icons.preload(loaded.apps) }
    }
    // the language is switched in place, so names of apps that are translated themselves are read again
    val locale = LocalConfiguration.current.locales[0]
    var labelLocale by remember { mutableStateOf(locale) }
    LaunchedEffect(locale, state) {
        if (locale == labelLocale || state !is LoadState.Loaded) return@LaunchedEffect
        val labels = withContext(Dispatchers.IO) {
            apps.filter { it.installed && it.profileIcon == null }.map { app ->
                app to try {
                    packageManager.getApplicationInfo(app.packageName, 0).loadLabel(packageManager).toString()
                } catch (_: PackageManager.NameNotFoundException) {
                    app.label
                }
            }
        }
        labels.forEach { (app, label) -> app.label = label }
        labelLocale = locale
        // a new order, and the note about automatic detaching isn't shown twice
        (state as? LoadState.Loaded)?.let { loaded ->
            state = loaded.copy(
                apps = loaded.apps.sortedBy { it.label.lowercase() }.sortedBy { it.packageName !in applied },
                autoDetached = emptyList(),
                detachedAgain = emptyList(),
            )
        }
    }
    fun onceDone(packages: List<String>) =
        resources.getString(R.string.once_done) + ": " + packages.joinToString(", ") { context.appLabel(it) }
    // automatic detaching may have changed the list while the app was in the background
    LaunchedEffect(hookCheck) {
        if (state !is LoadState.Loaded) return@LaunchedEffect
        val (again, now) = withContext(Dispatchers.IO) {
            val again = try {
                UpdateOnce.check(context.applicationContext)
            } catch (_: Exception) {
                emptyList()
            }
            again to DetachList.read()
        }
        now?.let { syncApplied(it) }
        if (again.isNotEmpty()) snackbarHostState.showSnackbar(onceDone(again))
    }
    LaunchedEffect(state, hookCheck, applied) {
        if (state !is LoadState.Loaded) return@LaunchedEffect
        hook = withContext(Dispatchers.IO) {
            try {
                HookCheck.check(listEmpty = applied.isEmpty(), ownModule = module?.own == true)
            } catch (_: Exception) {
                null
            }
        }
    }
    // new apps detached automatically while loading
    LaunchedEffect(state) {
        val again = (state as? LoadState.Loaded)?.detachedAgain.orEmpty()
        if (again.isNotEmpty()) snackbarHostState.showSnackbar(onceDone(again))
        val auto = (state as? LoadState.Loaded)?.autoDetached.orEmpty()
        if (auto.isNotEmpty()) snackbarHostState.showSnackbar(
            resources.getQuantityString(R.plurals.auto_detach_notification, auto.size, auto.size) +
                    ": " + auto.joinToString(", ") { context.appLabel(it) }
        )
    }
    // a warning before detaching an app that checks Play Integrity or Play licensing
    var integrityApp by remember { mutableStateOf<DetachedApp?>(null) }
    integrityApp?.let { app ->
        IntegrityDialog(
            app.label,
            onConfirm = { mute ->
                if (mute) Integrity.mute(context)
                app.detached = true
                integrityApp = null
            },
            onDismiss = { integrityApp = null },
        )
    }
    val onToggle: (DetachedApp, Boolean) -> Unit = { app, on ->
        if (on && !Integrity.muted(context) && Integrity.isSensitive(context, app.packageName, app.apk)) integrityApp = app
        else app.detached = on
    }
    var longPressed by remember { mutableStateOf<DetachedApp?>(null) }
    longPressed?.let { app ->
        DetachedAppDialog(
            app,
            onUpdateOnce = {
                longPressed = null
                scope.launch {
                    val update = withContext(Dispatchers.IO) {
                        UpdateOnce.start(context.applicationContext, app.packageName)
                    }
                    if (update.result.ok) {
                        syncApplied(update.list)
                        context.openInPlayStore(app.packageName)
                    } else snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_error, update.result.err))
                }
            },
            onOpenInPlay = {
                longPressed = null
                context.openInPlayStore(app.packageName)
            },
            onDismiss = { longPressed = null },
        )
    }
    // an app only in the work profile can't be watched for its update, so it just opens
    val onLongClick: (DetachedApp) -> Unit = { app ->
        if (app.packageName in applied && app.installed && app.profileIcon == null) longPressed = app
        else context.openInPlayStore(app.packageName)
    }

    val pager = rememberPagerState { Tab.entries.size }
    val focusManager = LocalFocusManager.current
    fun open(tab: Tab) {
        focusManager.clearFocus()
        scope.launch { pager.animateScrollToPage(tab.ordinal) }
    }
    // the keyboard belongs to the search on the Apps tab
    LaunchedEffect(pager.currentPage) { focusManager.clearFocus() }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showStores by rememberSaveable { mutableStateOf(false) }
    // kept after closing, so the editor stays drawn while it slides out
    var editing by remember { mutableStateOf<EditorRequest?>(null) }
    var editorOpen by remember { mutableStateOf(false) }

    // the newest changes for Home, read again whenever the list changes
    var recent by remember { mutableStateOf(emptyList<HistoryEntry>()) }
    LaunchedEffect(state, applied, showHistory) {
        recent = withContext(Dispatchers.IO) { History.entries(context).take(RECENT_CHANGES) }
    }

    // back goes to the first tab, clearing the search on the way
    BackHandler(enabled = pager.currentPage != 0) { open(Tab.HOME) }
    BackHandler(enabled = pager.currentPage == Tab.APPS.ordinal && list.query.isNotEmpty()) { list.query = "" }

    val problem: (@Composable (PaddingValues) -> Unit)? = when (val s = state) {
        is LoadState.NoModule -> { padding ->
            NoModuleScreen(
                pendingReboot = s.pendingReboot,
                innerPadding = padding,
                installing = installingModule,
                onInstall = ::installModule,
                onOpenReleases = { context.openUri(MODULE_RELEASES) },
                onReboot = { confirmReboot = true },
                onRetry = { reloadKey++ },
            )
        }
        is LoadState.ListUnreadable -> { padding ->
            fun recover(packages: List<String>) {
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        DetachList.recover(context.applicationContext, packages)
                    }
                    if (result.ok) reloadKey++
                    else snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_error, result.err))
                }
            }
            ListUnreadableScreen(
                error = s.error,
                lastKnown = s.lastKnown.size,
                innerPadding = padding,
                onRestore = { recover(s.lastKnown) },
                onStartEmpty = { recover(emptyList()) },
                onRetry = { reloadKey++ },
            )
        }
        is LoadState.Failed -> { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (s.messageRes != 0) stringResource(s.messageRes) else s.message,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        else -> null
    }
    val applyChanges: () -> Unit = {
        focusManager.clearFocus()
        scope.launch {
            // only what the user switched goes to the module, not the whole list as it was at start
            val changed = apps.filter { it.detached != (it.packageName in applied) }
            val (on, off) = changed.partition { it.detached }
            val update = withContext(Dispatchers.IO) {
                DetachList.update(
                    context.applicationContext,
                    add = on.map { it.packageName },
                    remove = off.map { it.packageName },
                    source = HistorySource.MANUAL,
                )
            }
            val result = update.result
            val detached = update.list
            if (result.ok) syncApplied(detached)
            snackbarHostState.showSnackbar(
                when {
                    !result.ok -> resources.getString(R.string.snackbar_error, result.err)
                    detached.isEmpty() -> resources.getString(R.string.snackbar_emptied)
                    else -> resources.getString(R.string.snackbar_detached, detached.size)
                }
            )
        }
    }
    val applyPreset: (List<String>) -> Unit = { packages ->
        // the picked apps join what the module already has; other pending switches stay pending
        packages.forEach { pkg -> apps.firstOrNull { it.packageName == pkg }?.detached = true }
        scope.launch {
            val update = withContext(Dispatchers.IO) {
                DetachList.update(context.applicationContext, add = packages, source = HistorySource.PRESET)
            }
            val result = update.result
            if (result.ok) syncApplied(update.list)
            snackbarHostState.showSnackbar(
                if (result.ok) resources.getQuantityString(
                    R.plurals.snackbar_preset_detached, packages.size, packages.size
                )
                else resources.getString(R.string.snackbar_error, result.err)
            )
        }
    }

    val backdrop = rememberGlassBackdrop()
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // sideways: clear of the camera and of the navigation buttons
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        HorizontalPager(
            pager,
            // the neighbours stay ready, so a swipe doesn't build a page while it moves
            beyondViewportPageCount = 1,
            key = { Tab.entries[it] },
            modifier = Modifier
                .fillMaxSize()
                .glassSource(backdrop)
                .background(MaterialTheme.colorScheme.background)
        ) { page ->
            Box(Modifier.fillMaxSize().focusProperties { canFocus = page == pager.currentPage }) {
                when (Tab.entries[page]) {
                    Tab.HOME -> HomeScreen(
                        module = module,
                        hook = hook,
                        notices = notices,
                        problem = problem,
                        detached = applied.size,
                        exposed = apps.count { it.fromElsewhere && it.packageName !in applied },
                        recent = recent,
                        onNoticeAction = onNoticeAction,
                        onNoticeDismiss = onNoticeDismiss,
                        onReload = { reloadKey++ },
                        onRestartStore = ::restartStore,
                        onOpenDetached = { list.show(); open(Tab.APPS) },
                        onOpenExposed = { list.show(AppFilter.NOT_FROM_PLAY, AppFilter.NOT_DETACHED); open(Tab.APPS) },
                        onOpenHistory = { showHistory = true },
                    )
                    Tab.APPS -> AppsScreen(
                        apps = (state as? LoadState.Loaded)?.apps,
                        problem = problem,
                        list = list,
                        listState = listState,
                        icons = icons,
                        applied = applied,
                        onReload = { reloadKey++ },
                        onToggle = onToggle,
                        onLongClick = onLongClick,
                        onMarkAll = { marked ->
                            marked.forEach { it.detached = true }
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    resources.getQuantityString(R.plurals.snackbar_marked_all, marked.size, marked.size)
                                )
                            }
                        },
                    )
                    Tab.PRESETS -> PresetsScreen(
                        apps = apps,
                        icons = icons,
                        moduleApps = moduleApps,
                        problem = problem,
                        snackbarHostState = snackbarHostState,
                        onDetach = applyPreset,
                        onEdit = {
                            editing = it
                            editorOpen = true
                        },
                    )
                    Tab.SETTINGS -> SettingsScreen(
                        version = version,
                        snackbarHostState = snackbarHostState,
                        onListImported = { reloadKey++ },
                        onOpenHistory = { showHistory = true },
                        onOpenStores = { showStores = true },
                    )
                }
            }
        }
        ProvideGlassBackdrop(backdrop) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                SnackbarHost(snackbarHostState) { FloatingMessage(it) }
                BottomDock(
                    selected = pager.currentPage,
                    position = { pager.currentPage + pager.currentPageOffsetFraction },
                    onSelect = { open(Tab.entries[it]) },
                    searchRow = if (pager.currentPage == Tab.APPS.ordinal && state is LoadState.Loaded) {
                        {
                            AppsSearchRow(
                                list,
                                workProfile = remember(apps) { apps.any { it.otherProfile } },
                                pendingChanges = { apps.count { it.detached != (it.packageName in applied) } },
                                onDetach = applyChanges,
                            )
                        }
                    } else null,
                )
            }
        }

        OverlayPage(visible = showStores, onBack = { showStores = false }) {
            TrustedStoresScreen(onBack = { showStores = false })
        }
        OverlayPage(visible = showHistory, onBack = { showHistory = false }) {
            HistoryScreen(onBack = { showHistory = false }, onRestored = { syncApplied(it) })
        }
        OverlayPage(visible = editorOpen, onBack = { editorOpen = false }) {
            editing?.let { request ->
                PresetEditor(
                    request = request,
                    apps = apps,
                    icons = icons,
                    onCancel = { editorOpen = false },
                    onSave = { name, packages ->
                        if (request.id == null) PresetStore.create(name, packages, request.description)
                        else PresetStore.save(CustomPreset(request.id, name, packages, request.description))
                        editorOpen = false
                        scope.launch { snackbarHostState.showSnackbar(resources.getString(R.string.presets_saved, name)) }
                    },
                )
            }
        }
    }
}

/**
 * The floating bar with what the open tab adds on top of it. While the keyboard is up the sections
 * fold away and the search sits right on the keyboard.
 */
@Composable
private fun BottomDock(
    selected: Int,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    searchRow: (@Composable () -> Unit)?,
) {
    val navigation = navigationBarHeight()
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val typing = searchRow != null && keyboard > navigation + 40.dp
    val page = MaterialTheme.colorScheme.background
    // on a phone held sideways the search and the bar share one line
    val low = lowScreen()
    // Back closes only the keyboard; the cursor goes with it
    val focusManager = LocalFocusManager.current
    LaunchedEffect(typing) { if (!typing) focusManager.clearFocus() }
    // the last row stays drawn while it folds away on another tab
    var lastRow by remember { mutableStateOf(searchRow) }
    if (searchRow != null) lastRow = searchRow
    val dock = Modifier
        .fillMaxWidth()
        // the list fades into the page under the search, so the pills stand apart from the rows
        .then(
            if (searchRow == null) Modifier
            else Modifier
                .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.4f to page.copy(alpha = 0.8f), 1f to page))
                // taps between the pills don't reach the rows under them
                .pointerInput(Unit) { detectTapGestures { } }
        )
        .padding(bottom = if (typing) keyboard + 10.dp else navigation + 16.dp)
    val search: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedVisibility(
            visible = searchRow != null,
            modifier = modifier,
            enter = expandVertically(expandFrom = Alignment.Top, clip = false) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top, clip = false) + fadeOut(),
        ) {
            Box(Modifier.padding(top = if (low) 0.dp else 16.dp, bottom = if (typing || low) 0.dp else 12.dp)) { lastRow?.invoke() }
        }
    }
    val bar: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedVisibility(
            visible = !typing,
            modifier = modifier,
            enter = expandVertically(clip = false) + fadeIn(),
            exit = shrinkVertically(clip = false) + fadeOut(),
        ) {
            FloatingBar(
                tabs = listOf(
                    // a hop, a squeeze, a tilt and a turn of the gear
                    BarTab(stringResource(R.string.tab_home), Icons.Filled.Home) { translationY = -7.dp.toPx() * it },
                    BarTab(stringResource(R.string.tab_apps), ImageVector.vectorResource(R.drawable.ic_apps)) {
                        scaleX = 1f - 0.28f * it
                        scaleY = 1f - 0.28f * it
                    },
                    BarTab(stringResource(R.string.presets), ImageVector.vectorResource(R.drawable.ic_bookmarks)) {
                        rotationZ = -18f * it
                    },
                    BarTab(stringResource(R.string.settings), Icons.Filled.Settings) { rotationZ = -90f * it },
                ),
                selected = selected,
                position = position,
                onSelect = onSelect,
            )
        }
    }
    if (low) Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = dock
    ) {
        search(Modifier.weight(1f))
        bar(Modifier.weight(1f, fill = false))
    } else Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
        modifier = dock
    ) {
        search(Modifier)
        bar(Modifier)
    }
}
