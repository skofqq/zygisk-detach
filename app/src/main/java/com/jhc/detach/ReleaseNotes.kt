// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.jhc.detach.ui.theme.AppTheme
import com.jhc.detach.ui.theme.SheetBlurBehind
import com.jhc.detach.ui.theme.glassSheetContainerColor
import java.util.Locale

/**
 * The update sheet: app icon and the new version up top, what changed as cards in the reader's
 * language (others one tap away), and Install / Later at the bottom. Download and install
 * progress stay in the same sheet, so the person sees the whole update through.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateSheet(
    update: UpdateState.Available,
    state: UpdateState,
    currentVersion: String,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val notes = remember(update.notes) { parseNotes(update.notes) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = glassSheetContainerColor(),
    ) {
        SheetBlurBehind()
        Column(Modifier.navigationBarsPadding()) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
            ) {
                UpdateHeader(update, currentVersion)
                Spacer(Modifier.height(24.dp))
                NotesContent(notes)
                Spacer(Modifier.height(16.dp))
            }
            UpdateActions(state, update, onInstall, onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateHeader(update: UpdateState.Available, currentVersion: String) {
    val context = LocalContext.current
    val icon = remember {
        context.packageManager.getApplicationIcon(context.packageName).toBitmap().asImageBitmap()
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(top = 8.dp)
                .size(96.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.primary)
        ) {
            Image(icon, contentDescription = null, modifier = Modifier.size(80.dp))
        }
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(top = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    ImageVector.vectorResource(R.drawable.ic_new_releases),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    stringResource(R.string.update_badge),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        Text(
            stringResource(R.string.update_title, update.version),
            style = MaterialTheme.typography.displaySmallEmphasized,
            modifier = Modifier.padding(top = 12.dp)
        )
        val size = update.size.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
        Text(
            listOfNotNull(stringResource(R.string.update_from_to, currentVersion, update.version), size)
                .joinToString("  ·  "),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotesContent(notes: ReleaseNotes) {
    if (notes.isEmpty) {
        Text(
            stringResource(R.string.update_no_notes),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    var language by rememberSaveable(notes) { mutableStateOf(notes.preferredLanguage(locale)) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    ) {
        Text(
            stringResource(R.string.update_whats_new_title),
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.weight(1f)
        )
        if (notes.languages.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                notes.languages.forEachIndexed { index, name ->
                    ToggleButton(
                        checked = language == name,
                        onCheckedChange = { language = name },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            notes.languages.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = ToggleButtonDefaults.tonalToggleButtonColors(),
                        contentPadding = ButtonDefaults.ExtraSmallContentPadding,
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Text(languageCode(name), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    AnimatedContent(
        targetState = language,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "notes-language"
    ) { lang ->
        Column {
            val versions = notes.versions
            versions.forEachIndexed { vi, version ->
                if (version.version != null && versions.size > 1) {
                    Text(
                        stringResource(R.string.update_version_section, version.version),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(
                            start = 12.dp, top = if (vi == 0) 0.dp else 20.dp, bottom = 8.dp
                        )
                    )
                }
                ChangeCards(version.blocksFor(lang))
            }
        }
    }
}

/** Each change is a card of its own, connected into one rounded group like the settings rows. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChangeCards(blocks: List<NoteBlock>) {
    val cardColor = MaterialTheme.colorScheme.surfaceContainerHigh.let {
        if (AppTheme.liquidGlass) it.copy(alpha = 0.7f) else it
    }
    // headings inside a language ("Fixes") split the cards into groups
    val groups = mutableListOf<Pair<String?, MutableList<NoteBlock.Change>>>()
    for (block in blocks) when (block) {
        is NoteBlock.Heading -> groups += block.text to mutableListOf()
        is NoteBlock.Change -> {
            if (groups.isEmpty()) groups += null to mutableListOf()
            groups.last().second += block
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        groups.forEachIndexed { gi, (title, changes) ->
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = if (gi == 0) 0.dp else 14.dp, bottom = 6.dp)
                )
            }
            changes.forEachIndexed { index, change ->
                Surface(
                    shape = segmentShape(index, changes.size),
                    color = cardColor,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Box(
                            Modifier
                                .padding(top = 6.dp)
                                .size(10.dp)
                                .clip(MaterialShapes.Cookie4Sided.toShape())
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(change.text, style = MaterialTheme.typography.bodyLarge)
                            change.details.forEach { detail ->
                                Row(Modifier.padding(top = 6.dp)) {
                                    Text(
                                        "–",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Install and Later, replaced in place by download and install progress. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateActions(
    state: UpdateState,
    update: UpdateState.Available,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val phase = when (state) {
        is UpdateState.Downloading -> 1
        is UpdateState.Installing -> 2
        is UpdateState.Failed -> 3
        else -> 0
    }
    AnimatedContent(
        targetState = phase,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "update-actions",
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)
    ) { current ->
        when (current) {
            0 -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = ButtonDefaults.MediumContainerHeight),
                    contentPadding = ButtonDefaults.MediumContentPadding,
                ) {
                    Text(stringResource(R.string.update_later), style = MaterialTheme.typography.titleMedium)
                }
                Button(
                    onClick = onInstall,
                    modifier = Modifier.weight(1.4f).heightIn(min = ButtonDefaults.MediumContainerHeight),
                    contentPadding = ButtonDefaults.MediumContentPadding,
                ) {
                    Icon(
                        ImageVector.vectorResource(R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.MediumIconSize)
                    )
                    Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing))
                    Text(stringResource(R.string.update_install), style = MaterialTheme.typography.titleMedium)
                }
            }
            1, 2 -> ProgressPanel(state, update, onDismiss)
            else -> Column {
                val failed = state as? UpdateState.Failed
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (failed?.signatureMismatch == true) stringResource(R.string.update_signature)
                        else stringResource(R.string.update_failed, failed?.message.orEmpty()),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    FilledTonalButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).heightIn(min = ButtonDefaults.MediumContainerHeight),
                    ) { Text(stringResource(R.string.update_close), style = MaterialTheme.typography.titleMedium) }
                    if (failed?.signatureMismatch != true) {
                        Button(
                            onClick = onInstall,
                            modifier = Modifier.weight(1.4f).heightIn(min = ButtonDefaults.MediumContainerHeight),
                        ) { Text(stringResource(R.string.update_retry), style = MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressPanel(state: UpdateState, update: UpdateState.Available, onHide: () -> Unit) {
    val context = LocalContext.current
    // the state may already be past downloading while this panel fades out
    val downloading = state as? UpdateState.Downloading
    val progress by animateFloatAsState(downloading?.progress ?: 1f, label = "update-progress")
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer.let {
            if (AppTheme.liquidGlass) it.copy(alpha = 0.8f) else it
        },
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (downloading != null) stringResource(R.string.update_downloading_title)
                    else stringResource(R.string.update_installing_title),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    modifier = Modifier.weight(1f)
                )
                if (downloading != null) {
                    Text(
                        "${(downloading.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        fontFamily = FontFamily.Default,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            val indicator = Modifier.fillMaxWidth().height(10.dp)
            if (downloading != null) {
                LinearWavyProgressIndicator(progress = { progress }, modifier = indicator)
            } else {
                LinearWavyProgressIndicator(modifier = indicator)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    downloading != null && update.size > 0 -> stringResource(
                        R.string.update_bytes,
                        Formatter.formatShortFileSize(context, (update.size * downloading.progress).toLong()),
                        Formatter.formatShortFileSize(context, update.size)
                    )
                    downloading != null -> stringResource(R.string.update_downloading_hint)
                    else -> stringResource(R.string.update_installing_hint)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
    }
    if (downloading != null) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.TextButton(onClick = onHide) {
                Text(stringResource(R.string.update_hide))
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

/** Short label for a language heading: "Русский" → "RU", "English" → "EN". */
private fun languageCode(heading: String): String =
    Locale.getAvailableLocales().firstOrNull { l ->
        l.country.isEmpty() && (heading.equals(l.getDisplayLanguage(l), true) ||
            heading.equals(l.getDisplayLanguage(Locale.ENGLISH), true))
    }?.language?.uppercase() ?: heading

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
