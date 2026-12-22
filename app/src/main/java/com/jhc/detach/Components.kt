// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhc.detach.ui.theme.GlassSurface
import com.jhc.detach.ui.theme.GlassTopBar
import com.jhc.detach.ui.theme.ProvideGlassBackdrop
import com.jhc.detach.ui.theme.UiScaled
import com.jhc.detach.ui.theme.glassSource
import com.jhc.detach.ui.theme.rememberGlassBackdrop
import kotlinx.coroutines.launch

/*
 * The building blocks every page is made of: page, cards, tiles and the floating bar.
 */

private val BAR_HEIGHT = 68.dp

/** What the floating bar takes from the bottom of a page, above the system navigation bar. */
internal val BAR_SPACE = BAR_HEIGHT + 32.dp

@Composable
internal fun navigationBarHeight(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Whether the window is too low to stack things at its bottom, as on a phone held sideways. */
@Composable
internal fun lowScreen(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/**
 * A page whose header stays in place while the list scrolls under it. The large title shrinks once
 * the list moves; the list keeps the room of the full header, so nothing jumps under the finger.
 */
@Composable
internal fun PinnedPage(
    title: String,
    subtitle: String? = null,
    /** Set on pages opened over the tabs: shows a back pill above the title. */
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    headerExtra: @Composable ColumnScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    listModifier: Modifier = Modifier,
    /** More room under the list, for what floats above the bar. */
    bottomExtra: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(14.dp),
    /** Shown instead of the list, e.g. while loading or when there is nothing to list. */
    placeholder: (@Composable (PaddingValues) -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberGlassBackdrop()
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    // the height to keep is measured anew when the header itself changes: loaded, resized, translated
    val headerKey = Triple(LocalConfiguration.current, density, placeholder == null)
    var measuredWidth by remember(headerKey) { mutableIntStateOf(0) }
    val scrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val collapsed = scrolled && placeholder == null
    val padding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = headerHeight + 4.dp,
        // pages under the tabs scroll clear of the floating bar
        bottom = navigationBarHeight() + if (onBack == null) BAR_SPACE + 8.dp + bottomExtra else 24.dp + bottomExtra,
    )
    val page = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(page)) {
        Box(Modifier.fillMaxSize().glassSource(backdrop).background(page)) {
            if (placeholder != null) placeholder(padding)
            else LazyColumn(
                state = listState,
                contentPadding = padding,
                verticalArrangement = verticalArrangement,
                modifier = Modifier.fillMaxSize().then(listModifier),
                content = content,
            )
        }
        ProvideGlassBackdrop(backdrop) {
            key(headerKey) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged {
                            val height = with(density) { it.height.toDp() }
                            // on rotation the new width comes a moment after the new configuration
                            if (it.width != measuredWidth || height > headerHeight) headerHeight = height
                            measuredWidth = it.width
                        }
                        // taps on the header never reach the rows under it
                        .pointerInput(Unit) { detectTapGestures { } }
                        .then(if (backdrop == null) Modifier.background(page) else Modifier)
                ) {
                    GlassTopBar(backdrop, scrolled = { if (collapsed) 1f else 0f }) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), bottom = 6.dp)
                        ) {
                            PageTitle(title, subtitle, collapsed, onBack, actions)
                            headerExtra()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageTitle(
    title: String,
    subtitle: String?,
    collapsed: Boolean,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    if (onBack != null) AnimatedVisibility(!collapsed) {
        BackPill(onBack, Modifier.padding(start = 14.dp, top = 8.dp))
    }
    val size by animateFloatAsState(if (collapsed) 1f else 0f, spring(stiffness = 600f), label = "title")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
    ) {
        if (onBack != null) AnimatedVisibility(collapsed) {
            HeaderAction(
                Icons.AutoMirrored.Filled.ArrowBack,
                stringResource(R.string.action_back),
                Modifier.padding(end = 12.dp),
                onClick = onBack,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = lerp(MaterialTheme.typography.headlineLarge, MaterialTheme.typography.titleLarge, size),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) AnimatedVisibility(!collapsed) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp),
            content = actions,
        )
    }
}

@Composable
private fun BackPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassSurface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.action_back),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

/** Round button of a page header; [active] tints it, e.g. while filters are on. */
@Composable
internal fun HeaderAction(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    GlassSurface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, Modifier.size(22.dp))
        }
    }
}

/** A group of rows: a rounded card with its title and a line about it inside. */
@Composable
internal fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 16.dp)
    ) {
        if (title != null) Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

/** Thin line between the rows of a card, starting where their text does. */
@Composable
internal fun RowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        modifier = Modifier.padding(start = 76.dp, end = 18.dp)
    )
}

@Composable
internal fun IconTile(icon: ImageVector) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
    }
}

/**
 * A row of a [SectionCard]. With [checked] it is a switch, otherwise it opens something and ends
 * with an arrow; [trailing] replaces either.
 */
@Composable
internal fun SettingsRow(
    title: String,
    summary: String?,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    checked: Boolean? = null,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    /** More under the summary. */
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val action = if (checked != null) Modifier.toggleable(checked, role = Role.Switch) { onClick() }
    else Modifier.clickable(onClick = onClick)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(action)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            leading()
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (!summary.isNullOrEmpty()) Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                extra()
            }
            when {
                trailing != null -> trailing()
                checked != null -> CheckSwitch(checked)
                else -> RowArrow()
            }
        }
        if (divider) RowDivider()
    }
}

@Composable
internal fun RowArrow() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp)
    )
}

/** Switch without its own touch target: the whole row toggles it. */
@Composable
internal fun CheckSwitch(checked: Boolean) {
    Switch(
        checked = checked,
        onCheckedChange = null,
        thumbContent = if (checked) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else null
    )
}

/** Small colored label under an app's name. */
@Composable
internal fun Tag(text: String, color: Color, leading: (@Composable () -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .padding(start = if (leading != null) 3.dp else 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
    ) {
        if (leading != null) Box(Modifier.padding(end = 4.dp)) { leading() }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/** Two or three equal choices on one pill-shaped track. */
@Composable
internal fun SegmentedPill(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp)
            .selectableGroup()
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val container by animateColorAsState(
                MaterialTheme.colorScheme.primary.copy(alpha = if (active) 0.15f else 0f), label = "segment"
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(container)
                    .selectable(active, role = Role.Tab) { onSelect(index) }
                    .padding(horizontal = 6.dp, vertical = 11.dp)
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize
                    ),
                )
            }
        }
    }
}

/** [AlertDialog] that follows the interface scale. */
@Composable
internal fun ScaledAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) = AlertDialog(
    onDismissRequest = onDismissRequest,
    confirmButton = { UiScaled(confirmButton) },
    modifier = modifier,
    dismissButton = dismissButton?.let { { UiScaled(it) } },
    icon = icon?.let { { UiScaled(it) } },
    title = title?.let { { UiScaled(it) } },
    text = text?.let { { UiScaled(it) } },
)

/** [DropdownMenu] that follows the interface scale. */
@Composable
internal fun ScaledDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = DropdownMenu(expanded, onDismissRequest, shape = RoundedCornerShape(20.dp)) {
    val column = this
    UiScaled { column.content() }
}

/** A list of options in a window, the current one highlighted; picking one closes it. */
@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** An emoji before each option, such as a flag. */
    symbols: List<String>? = null,
) {
    ScaledAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .selectableGroup()
            ) {
                options.forEachIndexed { index, option ->
                    val active = index == selected
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                            .selectable(active, role = Role.RadioButton) { onSelect(index) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        if (symbols != null) Text(
                            symbols[index],
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(end = 14.dp)
                        )
                        Text(
                            option,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) Icon(
                            Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A short message over the bar, a floating card like the rest of the page. */
@Composable
internal fun FloatingMessage(data: SnackbarData) {
    val shape = RoundedCornerShape(24.dp)
    Snackbar(
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        action = data.visuals.actionLabel?.let { label ->
            { TextButton(onClick = data::performAction) { Text(label) } }
        },
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), shape)
    ) { Text(data.visuals.message) }
}

/** A tab of the floating bar. [motion] moves its icon on a tap, by an amount that springs from 1 to 0. */
internal class BarTab(val label: String, val icon: ImageVector, val motion: GraphicsLayerScope.(Float) -> Unit)

/** Floating pill with the app's sections; the highlight follows the finger as pages are swiped. */
@Composable
internal fun FloatingBar(
    tabs: List<BarTab>,
    selected: Int,
    /** Where the highlight is, between tabs while a swipe is under way. */
    position: () -> Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    GlassSurface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 10.dp,
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth(0.92f)
            .height(BAR_HEIGHT)
            // taps on the rim never reach the page under it
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CircleShape)
                .padding(4.dp)
        ) {
            val tabWidth = maxWidth / tabs.size
            Box(
                Modifier
                    .offset { IntOffset((tabWidth.toPx() * position()).toInt(), 0) }
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
            )
            Row(Modifier.fillMaxSize().selectableGroup()) {
                tabs.forEachIndexed { index, tab ->
                    val active = index == selected
                    val tint by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        label = "tab"
                    )
                    val kick = remember { Animatable(0f) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .width(tabWidth)
                            .fillMaxHeight()
                            .selectable(active, interactionSource = null, indication = null, role = Role.Tab) {
                                scope.launch {
                                    kick.snapTo(1f)
                                    kick.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 350f))
                                }
                                onSelect(index)
                            }
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer { tab.motion(this, kick.value) }
                        )
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = tint,
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize
                            ),
                            // the bar's round ends cut into the corners of the outer tabs
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
