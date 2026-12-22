// Modified by skofqq in 2026: Material 3 Expressive redesign. Original: j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jhc.detach.ui.theme.GlassStyle
import com.jhc.detach.ui.theme.GlassSurface

/** Which apps the list shows, switched right under its title. */
internal enum class AppSource(@StringRes val label: Int) {
    ALL(R.string.section_all),
    USER(R.string.section_user),
    SYSTEM(R.string.section_system);

    fun matches(app: DetachedApp) = when (this) {
        ALL -> true
        USER -> !app.system
        SYSTEM -> app.system
    }
}

/**
 * Extra filters behind the button next to the search; they add up. Detached apps need none, they
 * are always the first group of the list.
 */
internal enum class AppFilter(@StringRes val label: Int, val matches: (DetachedApp) -> Boolean) {
    NOT_FROM_PLAY(R.string.filter_not_from_play, { it.fromElsewhere }),
    NOT_DETACHED(R.string.filter_not_detached, { !it.detached }),
    /** Only offered when there is another profile on the device. */
    WORK_PROFILE(R.string.filter_work_profile, { it.otherProfile }),
}

/** What the list is narrowed to; kept above the tabs so Home can open the list already filtered. */
internal class AppListState {
    var source by mutableStateOf(AppSource.ALL)
    var filters by mutableStateOf(emptySet<AppFilter>())
    var query by mutableStateOf("")

    fun toggle(filter: AppFilter) {
        filters = if (filter in filters) filters - filter else filters + filter
    }

    /** Shows all apps with exactly these filters. */
    fun show(vararg only: AppFilter) {
        query = ""
        source = AppSource.ALL
        filters = only.toSet()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppsScreen(
    /** Null until the list is loaded. */
    apps: List<DetachedApp>?,
    /** Shown instead of the list when it can't be loaded. */
    problem: (@Composable (PaddingValues) -> Unit)?,
    list: AppListState,
    listState: LazyListState,
    icons: AppIcons,
    applied: Set<String>,
    onReload: () -> Unit,
    onToggle: (DetachedApp, Boolean) -> Unit,
    onLongClick: (DetachedApp) -> Unit,
    onMarkAll: (List<DetachedApp>) -> Unit,
) {
    val search = list.query.trim()
    // search looks through every app, whatever section was open
    val source = if (search.isNotEmpty()) AppSource.ALL else list.source
    val filters = list.filters

    // Worked out again only when an input changes (or a switch, with the Not detached filter on), not
    // on every recomposition of the list: it goes through every installed app.
    // Detached apps always go first, as their own group. Grouping follows the applied state so
    // rows don't jump around while switches are being flipped.
    val groups by remember(apps, source, filters, search, applied) {
        derivedStateOf {
            apps.orEmpty().filter { app ->
                source.matches(app) && filters.all { it.matches(app) } && (search.isEmpty() ||
                        app.packageName.contains(search, ignoreCase = true) ||
                        app.label.contains(search, ignoreCase = true))
            }.partition { it.packageName in applied }
        }
    }
    val (detachedGroup, otherGroup) = groups

    PinnedPage(
        title = stringResource(R.string.tab_apps),
        subtitle = if (apps == null) stringResource(R.string.subtitle_hint)
        else stringResource(R.string.apps_summary, apps.size, applied.size),
        listState = listState,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        actions = {
            HeaderAction(Icons.Filled.Refresh, stringResource(R.string.action_reload), onClick = onReload)
        },
        // the search row sits on top of the bar on this tab, or beside it on a low screen
        bottomExtra = if (lowScreen()) 0.dp else SEARCH_ROW_HEIGHT + 12.dp,
        headerExtra = {
            if (apps != null) SegmentedPill(
                labels = AppSource.entries.map { stringResource(it.label) },
                selected = list.source.ordinal,
                onSelect = { list.source = AppSource.entries[it] },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
        placeholder = when {
            problem != null -> problem
            apps == null -> {
                {
                    Box(Modifier.fillMaxWidth().padding(it).padding(top = 120.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(96.dp))
                    }
                }
            }
            else -> null
        },
    ) {
        if (filters.isNotEmpty()) item(key = "filters") {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    filters.sortedBy { it.ordinal }.forEach { filter ->
                        InputChip(
                            selected = true,
                            onClick = { list.toggle(filter) },
                            label = { Text(stringResource(filter.label)) },
                            trailingIcon = {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            shape = CircleShape,
                        )
                    }
                }
                // apps from outside Play Store are the usual ones to detach: offer them all at once
                val notDetached = if (AppFilter.NOT_FROM_PLAY in filters) (detachedGroup + otherGroup).filter { !it.detached }
                else emptyList()
                if (notDetached.isNotEmpty()) FilledTonalButton(onClick = { onMarkAll(notDetached) }) {
                    Text(pluralStringResource(R.plurals.mark_all_not_from_play, notDetached.size, notDetached.size))
                }
            }
        }
        if (detachedGroup.isEmpty() && otherGroup.isEmpty()) item(key = "empty") {
            Text(
                stringResource(R.string.no_apps),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        appGroup(R.string.group_detached, detachedGroup, icons, onToggle, onLongClick)
        appGroup(if (detachedGroup.isEmpty()) 0 else R.string.group_other, otherGroup, icons, onToggle, onLongClick)
    }
}

private fun LazyListScope.appGroup(
    @StringRes title: Int,
    group: List<DetachedApp>,
    icons: AppIcons,
    onToggle: (DetachedApp, Boolean) -> Unit,
    onLongClick: (DetachedApp) -> Unit,
) {
    if (group.isEmpty()) return
    if (title != 0) item(key = "title-$title") {
        Text(
            "${stringResource(title)} (${group.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 10.dp)
        )
    }
    items(group, key = { it.packageName }) { app ->
        AppRow(app, icons.of(app), onToggle, onLongClick, Modifier.animateItem())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(
    app: DetachedApp,
    icon: ImageBitmap,
    onToggle: (DetachedApp, Boolean) -> Unit,
    onLongClick: (DetachedApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (app.detached) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
            // a tap flips the switch, a long press opens the app's Play Store page
            .combinedClickable(
                role = Role.Switch,
                onClickLabel = stringResource(R.string.action_detach),
                onLongClickLabel = stringResource(R.string.action_open_in_play),
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick(app)
                },
                onClick = { onToggle(app, !app.detached) },
            )
            .semantics { toggleableState = ToggleableState(app.detached) }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                app.label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (app.installed) app.packageName else stringResource(R.string.not_installed, app.packageName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (app.fromElsewhere || app.storeName != null || app.otherProfile) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                if (app.fromElsewhere || app.storeName != null) Tag(
                    app.storeName ?: stringResource(R.string.label_not_from_play),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    leading = if (app.store != null && app.storeName != null) {
                        { StoreIcon(app.store, app.storeName, 14.dp) }
                    } else null,
                )
                if (app.otherProfile) Tag(
                    stringResource(if (app.profileIcon != null) R.string.filter_work_profile else R.string.both_profiles),
                    MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        CheckSwitch(app.detached)
    }
}

internal val SEARCH_ROW_HEIGHT = 56.dp

/**
 * What the floating bar gains on the Apps tab, right above the sections and under the thumb: the
 * search with the filter beside it and, when switches were flipped, the button that applies them.
 */
@Composable
internal fun AppsSearchRow(
    list: AppListState,
    /** Whether any app lives in another profile. */
    workProfile: Boolean,
    /** Read only here, so flipping a switch recomposes the row and not the whole screen. */
    pendingChanges: () -> Int,
    onDetach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = pendingChanges()
    val focusManager = LocalFocusManager.current
    val rim = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CircleShape)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(SEARCH_ROW_HEIGHT)
    ) {
        GlassSurface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 8.dp,
            style = GlassStyle.Field,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            TextField(
                value = list.query,
                onValueChange = { list.query = it },
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (list.query.isEmpty()) null else {
                    {
                        IconButton(onClick = { list.query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear))
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                // package names, not words: suggestions would only add stray text
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .then(rim)
            )
        }
        val filtered = list.filters.isNotEmpty()
        var menu by remember { mutableStateOf(false) }
        GlassSurface(
            onClick = { focusManager.clearFocus(); menu = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = if (filtered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            shadowElevation = 8.dp,
            modifier = Modifier.size(SEARCH_ROW_HEIGHT)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = rim) {
                Icon(
                    ImageVector.vectorResource(R.drawable.ic_filter),
                    contentDescription = stringResource(R.string.action_filter),
                    modifier = Modifier.size(22.dp)
                )
                // a dot while filters are on
                if (filtered) Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                ScaledDropdownMenu(menu, onDismissRequest = { menu = false }) {
                    AppFilter.entries.forEach { filter ->
                        val active = filter in list.filters
                        if (filter == AppFilter.WORK_PROFILE && !workProfile && !active) return@forEach
                        DropdownMenuItem(
                            text = { Text(stringResource(filter.label)) },
                            trailingIcon = if (active) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else null,
                            onClick = { menu = false; list.toggle(filter) },
                            modifier = Modifier.semantics { selected = active },
                        )
                    }
                }
            }
        }
        // only offered when there is something to apply
        AnimatedVisibility(pending > 0) {
            Button(
                onClick = onDetach,
                contentPadding = PaddingValues(horizontal = 16.dp),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp),
                modifier = Modifier.height(SEARCH_ROW_HEIGHT)
            ) {
                Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.action_apply))
                Text("$pending", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
