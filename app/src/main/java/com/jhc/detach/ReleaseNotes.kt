// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.os.Build
import android.text.format.Formatter
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toBitmap
import com.jhc.detach.ui.theme.AppTheme
import com.jhc.detach.ui.theme.SheetBlurBehind
import com.jhc.detach.ui.theme.UiScaled
import java.util.Locale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private enum class Phase { OFFER, DOWNLOADING, INSTALLING, DONE, FAILED }

/**
 * The update window, the same one that pops up at launch and opens from settings: a seal with
 * the app icon, the version, "What's new" folded under a link (in the reader's language first),
 * and Install / Later. Download and install progress, a failure and, after the restart,
 * "Update completed" all play out in this one window, the way Boxy shows its core updates.
 *
 * [completed] is the version that was just installed; [notes] then are its release notes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateDialog(
    state: UpdateState,
    offered: UpdateState.Available?,
    completed: String?,
    currentVersion: String,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val phase = when {
        completed != null -> Phase.DONE
        state is UpdateState.Downloading -> Phase.DOWNLOADING
        state is UpdateState.Installing -> Phase.INSTALLING
        state is UpdateState.Failed -> Phase.FAILED
        else -> Phase.OFFER
    }
    val version = completed ?: offered?.version.orEmpty()
    val notesText = if (completed != null) UpdatePrompt.completedNotes else offered?.notes.orEmpty()
    val notes = remember(notesText) { parseNotes(notesText) }
    var showDetails by rememberSaveable { mutableStateOf(false) }

    val view = LocalView.current
    LaunchedEffect(phase) {
        if (phase == Phase.FAILED) showDetails = true
        if (phase == Phase.DONE || phase == Phase.FAILED) {
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) {
                    if (phase == Phase.DONE) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
                } else HapticFeedbackConstants.LONG_PRESS
            )
        }
    }

    val busy = phase == Phase.DOWNLOADING || phase == Phase.INSTALLING
    ExpressiveDialogFrame(
        dismissable = !busy,
        onDismiss = { if (phase == Phase.OFFER) onLater() else onClose() }
    ) {
        Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = phase,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.5f, stiffness = 400f), initialScale = 0.5f) + fadeIn()) togetherWith
                        (scaleOut(targetScale = 0.6f) + fadeOut())
                },
                label = "update-visual",
            ) { p ->
                Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                    when (p) {
                        Phase.OFFER -> AppIconSeal()
                        Phase.DOWNLOADING -> {
                            val target = (state as? UpdateState.Downloading)?.progress ?: 1f
                            val shown by animateFloatAsState(
                                target,
                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessVeryLow),
                                label = "update-progress",
                            )
                            val track = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            // spins until the first bytes arrive, so 0% never looks like a grey ring
                            if (target <= 0f) CircularWavyProgressIndicator(Modifier.size(120.dp), trackColor = track)
                            else CircularWavyProgressIndicator(
                                progress = { shown },
                                modifier = Modifier.size(120.dp),
                                trackColor = track,
                            )
                            Text(
                                "${(shown * 100).toInt()}%",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Phase.INSTALLING -> LoadingIndicator(Modifier.size(104.dp))
                        Phase.DONE, Phase.FAILED -> {
                            val (fg, bg) = resultTint(ok = p == Phase.DONE)
                            Box(
                                Modifier
                                    .size(104.dp)
                                    .clip(MaterialShapes.Cookie9Sided.toShape())
                                    .background(bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (p == Phase.DONE) Icons.Filled.Check else Icons.Filled.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = fg,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        val failed = state as? UpdateState.Failed
        val status = when (phase) {
            Phase.OFFER -> stringResource(R.string.update_offer_status, currentVersion, version)
            Phase.DOWNLOADING -> stringResource(R.string.update_downloading_title)
            Phase.INSTALLING -> stringResource(R.string.update_installing_title)
            Phase.DONE -> stringResource(R.string.update_completed, version)
            Phase.FAILED -> stringResource(R.string.update_failed_title)
        }
        AnimatedContent(
            targetState = status,
            transitionSpec = { (fadeIn() togetherWith fadeOut()).using(SizeTransform(clip = false)) },
            label = "update-status",
        ) {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        // second line: size of the download, or what happens next
        val size = offered?.size?.takeIf { it > 0 }
        val hint = when (phase) {
            Phase.OFFER -> size?.let { Formatter.formatShortFileSize(context, it) }
            Phase.DOWNLOADING -> size?.let {
                val progress = (state as? UpdateState.Downloading)?.progress ?: 0f
                stringResource(
                    R.string.update_bytes,
                    Formatter.formatShortFileSize(context, (it * progress).toLong()),
                    Formatter.formatShortFileSize(context, it)
                )
            }
            Phase.INSTALLING -> stringResource(R.string.update_installing_hint)
            else -> null
        }
        AnimatedVisibility(hint != null, enter = fadeIn(), exit = fadeOut()) {
            Text(
                hint.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        val hasDetails = phase == Phase.FAILED || !notes.isEmpty
        if (hasDetails && !busy) {
            Spacer(Modifier.height(12.dp))
            DetailsToggle(
                label = if (phase == Phase.FAILED) R.string.update_details else R.string.update_whats_new_title,
                open = showDetails,
            ) { showDetails = !showDetails }
            AnimatedVisibility(showDetails, enter = fadeIn(), exit = fadeOut()) {
                if (phase == Phase.FAILED) {
                    Text(
                        when {
                            failed?.signatureMismatch == true -> stringResource(R.string.update_signature)
                            failed?.message == "no root access" -> stringResource(R.string.update_no_root)
                            else -> failed?.message.orEmpty()
                        },
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(detailsColor())
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        fontFamily = if (failed?.signatureMismatch == true || failed?.message == "no root access") FontFamily.Default
                        else FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = resultTint(ok = false).first,
                    )
                } else {
                    NotesBox(notes)
                }
            }
        }

        // no fade-out: the card shrinks right away instead of keeping the space of the buttons
        if (!busy) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(top = 24.dp)
                    .fillMaxWidth()
            ) {
                when (phase) {
                    Phase.OFFER -> {
                        DialogButton(stringResource(R.string.update_later), primary = false, Modifier.weight(1f), onLater)
                        DialogButton(stringResource(R.string.update_install), primary = true, Modifier.weight(1f), onInstall)
                    }
                    Phase.FAILED -> {
                        DialogButton(stringResource(R.string.update_close), primary = false, Modifier.weight(1f), onClose)
                        if (failed?.signatureMismatch != true && offered != null) {
                            DialogButton(stringResource(R.string.update_retry), primary = true, Modifier.weight(1f), onInstall)
                        }
                    }
                    else -> DialogButton(stringResource(R.string.update_done), primary = true, Modifier.weight(1f), onClose)
                }
            }
        }
    }
}

/** The app's icon on a scalloped seal, popping in with a little turn. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppIconSeal() {
    val context = LocalContext.current
    val icon = remember {
        context.packageManager.getApplicationIcon(context.packageName).toBitmap().asImageBitmap()
    }
    val pop = remember { Animatable(0.6f) }
    val turn = remember { Animatable(-24f) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
            launch { turn.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 200f)) }
        }
    }
    Box(
        Modifier
            .size(104.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                rotationZ = turn.value
            }
            .clip(MaterialShapes.Cookie9Sided.toShape())
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            icon,
            contentDescription = null,
            modifier = Modifier
                .size(88.dp)
                .graphicsLayer { rotationZ = -turn.value }
        )
    }
}

@Composable
private fun DetailsToggle(label: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** What changed, as a short list in the reader's language, the other languages a tap away. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotesBox(notes: ReleaseNotes) {
    val locale = LocalConfiguration.current.locales[0]
    var language by rememberSaveable(notes.languages) { mutableStateOf(notes.preferredLanguage(locale)) }
    Column(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (notes.languages.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                notes.languages.forEachIndexed { index, name ->
                    ToggleButton(
                        checked = language == name,
                        onCheckedChange = { language = name },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            notes.languages.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier.heightIn(min = 36.dp).widthIn(min = 104.dp)
                    ) {
                        Text(name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        val versions = notes.versions
        val scroll = rememberScrollState()
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(detailsColor())
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .fadingEdges(scroll)
                .verticalScroll(scroll)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            versions.forEachIndexed { vi, v ->
                if (v.version != null && versions.size > 1) {
                    Text(
                        stringResource(R.string.update_version_section, v.version),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = if (vi == 0) 0.dp else 8.dp)
                    )
                }
                for (block in v.blocksFor(language)) when (block) {
                    is NoteBlock.Heading -> Text(
                        block.text,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    is NoteBlock.Change -> {
                        Bullet("•", block.text, MaterialTheme.colorScheme.onSurface)
                        block.details.forEach {
                            Box(Modifier.padding(start = 16.dp)) {
                                Bullet("–", it, MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** Lines fade out at the edge they scroll under, instead of being cut off. */
private fun Modifier.fadingEdges(scroll: androidx.compose.foundation.ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = 20.dp.toPx() / size.height
        val top = if (scroll.value > 0) 0f else 1f
        val bottom = if (scroll.value < scroll.maxValue) 0f else 1f
        drawRect(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = top),
                edge to Color.Black,
                1f - edge to Color.Black,
                1f to Color.Black.copy(alpha = bottom),
            ),
            blendMode = BlendMode.DstIn
        )
    }

@Composable
private fun Bullet(mark: String, text: AnnotatedString, color: Color) {
    Row {
        Text(mark, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

/** Main action filled with the accent colour, the other one tonal, so both read on frosted glass. */
@Composable
private fun DialogButton(text: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun detailsColor(): Color = MaterialTheme.colorScheme.surfaceContainerHighest.let {
    if (frostedDialogs()) it.copy(alpha = 0.7f) else it
}

/** Green for a finished update, red for a failed one, each with its soft background. */
@Composable
private fun resultTint(ok: Boolean): Pair<Color, Color> {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val fg = when {
        ok && dark -> Color(0xFF3FB950)
        ok -> Color(0xFF1F883D)
        dark -> Color(0xFFF85149)
        else -> Color(0xFFCF222E)
    }
    return fg to fg.copy(alpha = if (dark) 0.18f else 0.13f)
}

@Composable
private fun frostedDialogs(): Boolean =
    AppTheme.liquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * A centred card that springs in and grows smoothly with its content. With liquid glass it is
 * frosted with a light rim over the blurred app; otherwise it has the regular dialog colour.
 * [dismissable] lets Back and a tap outside close it.
 */
@Composable
fun ExpressiveDialogFrame(
    dismissable: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (dismissable) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = dismissable,
            dismissOnClickOutside = dismissable,
            usePlatformDefaultWidth = false,
        ),
    ) {
        UiScaled {
            val frosted = frostedDialogs()
            if (frosted) {
                SheetBlurBehind()
                val window = (LocalView.current.parent as? DialogWindowProvider)?.window
                DisposableEffect(window) {
                    window?.setDimAmount(0.2f)
                    onDispose { }
                }
            }
            val appear = remember { Animatable(0f) }
            LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 420f)) }
            val shape = RoundedCornerShape(32.dp)
            val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            // the window fills the screen and centres the card itself, so a taller card grows in place
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { if (dismissable) onDismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .clickable(remember { MutableInteractionSource() }, indication = null) {}
                        .padding(horizontal = 28.dp)
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .graphicsLayer {
                            val v = appear.value
                            scaleX = 0.85f + 0.15f * v
                            scaleY = 0.85f + 0.15f * v
                            alpha = v.coerceIn(0f, 1f)
                        }
                        .clip(shape)
                        .then(
                            if (frosted) Modifier
                                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.78f))
                                .border(
                                    1.dp,
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.White.copy(alpha = if (dark) 0.22f else 0.7f),
                                            Color.White.copy(alpha = 0.06f)
                                        )
                                    ),
                                    shape
                                )
                            else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                        .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // a Dialog has no Surface, so text would fall back to black in the dark theme
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        content()
                    }
                }
            }
        }
    }
}

// ---- release notes model ------------------------------------------------------------------

internal sealed interface NoteBlock {
    data class Heading(val text: AnnotatedString) : NoteBlock
    data class Change(val text: AnnotatedString, val details: List<AnnotatedString>) : NoteBlock
}

internal class VersionNotes(val version: String?, private val byLanguage: Map<String?, List<NoteBlock>>) {
    /** The blocks in [language]; notes with no language headings are shown for every language. */
    fun blocksFor(language: String?): List<NoteBlock> =
        byLanguage[language] ?: byLanguage[null] ?: byLanguage.values.firstOrNull().orEmpty()
}

internal class ReleaseNotes(val versions: List<VersionNotes>, val languages: List<String>) {
    val isEmpty get() = versions.isEmpty()

    /**
     * The language heading that matches the app's language ("Русский" for ru), else Russian for
     * the other languages of the region whose readers mostly read it too, else English, else the
     * first one.
     */
    fun preferredLanguage(locale: Locale): String? {
        if (languages.isEmpty()) return null
        fun find(lang: String) = languages.firstOrNull {
            it.equals(Locale.forLanguageTag(lang).getDisplayLanguage(Locale.forLanguageTag(lang)), ignoreCase = true) ||
                it.equals(Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH), ignoreCase = true)
        }
        return find(locale.language)
            ?: (if (locale.language in setOf("be", "kk", "uk")) find("ru") else null)
            ?: find("en")
            ?: languages.first()
    }
}

private val languageNames: Set<String> by lazy {
    Locale.getAvailableLocales().flatMap {
        listOf(it.getDisplayLanguage(it).lowercase(), it.getDisplayLanguage(Locale.ENGLISH).lowercase())
    }.filter { it.isNotEmpty() }.toSet()
}

/**
 * Release notes as the updater gets them: one version's CHANGELOG section, or several as
 * "## 1.12" sections. Inside a version, "### English" / "### Русский" headings split it by
 * language; other headings become group titles. Bullets become changes, indented bullets
 * their details.
 */
internal fun parseNotes(markdown: String): ReleaseNotes {
    val versions = mutableListOf<VersionNotes>()
    val languages = linkedSetOf<String>()
    var version: String? = null
    var byLanguage = linkedMapOf<String?, MutableList<NoteBlock>>()
    var language: String? = null

    fun flush() {
        val filled = byLanguage.filterValues { it.isNotEmpty() }
        if (filled.isNotEmpty()) versions += VersionNotes(version, filled)
        byLanguage = linkedMapOf()
        language = null
    }
    fun blocks() = byLanguage.getOrPut(language) { mutableListOf() }

    for (raw in markdown.lines()) {
        if (raw.isBlank()) continue
        val indent = raw.length - raw.trimStart().length
        val line = raw.trim()
        when {
            line.startsWith("## ") -> {
                flush()
                version = line.removePrefix("## ").trim().substringBefore(' ').removePrefix("v")
            }
            line.startsWith("#") -> {
                val title = line.trimStart('#').trim()
                if (title.lowercase() in languageNames) {
                    language = title
                    languages += title
                } else {
                    blocks() += NoteBlock.Heading(inline(title))
                }
            }
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") -> {
                val text = inline(line.substring(2).trim())
                val list = blocks()
                val last = list.lastOrNull()
                if (indent >= 2 && last is NoteBlock.Change) {
                    list[list.lastIndex] = last.copy(details = last.details + text)
                } else {
                    list += NoteBlock.Change(text, emptyList())
                }
            }
            line.startsWith("**Full Changelog**") -> {}
            else -> blocks() += NoteBlock.Change(inline(line), emptyList())
        }
    }
    flush()
    return ReleaseNotes(versions, languages.toList())
}

private val inlinePattern = Regex("""\*\*(.+?)\*\*|\[([^\]]+)]\([^)]*\)|`([^`]+)`""")

/** **bold**, links (text only: the sheet is not the place to leave the app) and `code`. */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (match in inlinePattern.findAll(text)) {
        append(text.substring(last, match.range.first))
        val (bold, link, code) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            link.isNotEmpty() -> append(link)
            else -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color.Transparent)) {
                append(code)
            }
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}
