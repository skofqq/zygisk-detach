// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhc.detach.ui.theme.StatusColors

/** How many of the newest history entries Home shows. */
internal const val RECENT_CHANGES = 3

/** The first tab: whether detaching works right now, and the ways into the rest of the app. */
@Composable
internal fun HomeScreen(
    /** Null while loading. */
    module: ModuleStatus?,
    hook: HookState?,
    notices: List<ModuleNotice>,
    problem: (@Composable (PaddingValues) -> Unit)?,
    detached: Int,
    /** Apps from outside Play Store that Play Store may still update. */
    exposed: Int,
    recent: List<HistoryEntry>,
    onNoticeAction: (ModuleNotice) -> Unit,
    onNoticeDismiss: (ModuleNotice) -> Unit,
    onReload: () -> Unit,
    onRestartStore: () -> Unit,
    onOpenDetached: () -> Unit,
    onOpenExposed: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val context = LocalContext.current
    PinnedPage(
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.home_subtitle),
        actions = { HeaderAction(Icons.Filled.Refresh, stringResource(R.string.action_reload), onClick = onReload) },
        placeholder = problem,
    ) {
        // one item: as an item of its own above the status, a notice that comes a moment later would
        // open above the edge of the screen, because the list holds on to what it already shows
        item(key = "status") {
            Column {
                ModuleNotices(notices, onNoticeAction, onNoticeDismiss)
                // with the notice's own margin, as much as between the other cards
                if (notices.isNotEmpty()) Spacer(Modifier.height(6.dp))
                StatusCard(module, hook, broken = notices.any { it.critical }, detached, onReload, onRestartStore)
            }
        }
        item(key = "tiles") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.height(IntrinsicSize.Min)
            ) {
                Tile(
                    stringResource(R.string.group_detached),
                    detached,
                    stringResource(R.string.home_detached_hint),
                    MaterialTheme.colorScheme.primary,
                    onOpenDetached,
                    Modifier.weight(1f),
                )
                Tile(
                    stringResource(R.string.filter_not_from_play),
                    exposed,
                    stringResource(R.string.home_exposed_hint),
                    if (exposed > 0) StatusColors.warning else StatusColors.good,
                    onOpenExposed,
                    Modifier.weight(1f),
                )
            }
        }
        item(key = "recent") {
            SectionCard(stringResource(R.string.home_recent), subtitle = stringResource(R.string.history_subtitle)) {
                if (recent.isEmpty()) Text(
                    stringResource(R.string.history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
                recent.forEachIndexed { index, entry ->
                    val names = entry.added.map { "+ " + context.appLabel(it) } +
                            entry.removed.map { "− " + context.appLabel(it) }
                    val shown = names.take(3).joinToString(", ") +
                            if (names.size > 3) " … +${names.size - 3}" else ""
                    val time = DateUtils.getRelativeDateTimeString(
                        context, entry.time, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0
                    )
                    SettingsRow(
                        title = shown,
                        summary = "$time · ${stringResource(entry.source.label)}",
                        leading = { IconTile(ImageVector.vectorResource(R.drawable.ic_history)) },
                        onClick = onOpenHistory,
                        divider = index < recent.lastIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusCard(
    module: ModuleStatus?,
    hook: HookState?,
    broken: Boolean,
    detached: Int,
    onCheck: () -> Unit,
    onRestartStore: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val error = MaterialTheme.colorScheme.error
    val (status, statusColor) = when {
        module == null -> stringResource(R.string.home_status_checking) to muted
        broken -> stringResource(R.string.home_status_broken) to error
        hook == HookState.Working -> stringResource(R.string.home_status_working) to StatusColors.good
        else -> stringResource(R.string.home_status_active) to StatusColors.good
    }
    // the hook line only makes sense while the module itself is fine
    val detail = when (hook) {
        HookState.Working -> R.string.hook_working
        is HookState.Failed -> R.string.hook_failed_title
        HookState.NotLoaded -> R.string.hook_missing_title
        HookState.StoreNotRunning -> R.string.hook_store_not_running
        HookState.ListEmpty -> R.string.hook_list_empty
        HookState.Unknown -> R.string.hook_unknown
        null -> null
    }
    SectionCard(null) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(stringResource(R.string.home_status), style = MaterialTheme.typography.titleMedium, color = muted)
                Text(status, style = MaterialTheme.typography.headlineMedium, color = statusColor)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(0.9f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Fact(stringResource(R.string.home_module), module?.version ?: "—")
                Fact(
                    stringResource(R.string.home_hook),
                    when (hook) {
                        HookState.Working -> stringResource(R.string.home_hook_ok)
                        is HookState.Failed, HookState.NotLoaded -> stringResource(R.string.home_hook_error)
                        else -> "—"
                    }
                )
                Fact(stringResource(R.string.group_detached), if (module == null) "—" else "$detached")
            }
        }
        if (module != null && detail != null) Text(
            stringResource(detail),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp)
        ) {
            // the short label takes what it needs, the long one gets all the rest
            TonalAction(stringResource(R.string.home_check), MaterialTheme.colorScheme.primary, onCheck)
            TonalAction(
                stringResource(R.string.home_restart_store), StatusColors.warning, onRestartStore, Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun Fact(name: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize
            ),
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Button in a soft shade of its own text color. The label stays on one line and shrinks if it has to. */
@Composable
private fun TonalAction(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        val style = MaterialTheme.typography.titleMedium
        Text(
            text,
            style = style,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = style.fontSize),
        )
    }
}

@Composable
private fun Tile(
    title: String,
    count: Int,
    hint: String,
    dot: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize
                ),
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        Text(
            hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                "$count",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            RowArrow()
        }
    }
}
