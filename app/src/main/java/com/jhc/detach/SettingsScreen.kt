package com.jhc.detach

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import com.jhc.detach.ui.theme.AppTheme
import com.jhc.detach.ui.theme.GlassBlurSupported
import com.jhc.detach.ui.theme.ThemeMode
import com.jhc.detach.ui.theme.UI_SCALES
import com.jhc.detach.ui.theme.UI_SCALE_STEP
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where this app is published; Obtainium tracks its GitHub releases. */
private const val REPO_URL = "https://github.com/skofqq/zygisk-detach"
private const val OBTAINIUM_URL = "https://github.com/ImranR98/Obtainium/releases/latest"
private const val MODULE_REPO_URL = "https://github.com/skofqq/zygisk-detach/tree/main/module"
private const val ORIGINAL_URL = "https://github.com/j-hc/zygisk-detach-app"

private class SettingsItem(
    val icon: ImageVector,
    @StringRes val title: Int,
    val summary: String,
    val progress: Float? = null,
    /** Shown as a switch when set. */
    val checked: Boolean? = null,
    val onClick: () -> Unit,
)

internal fun Context.openUri(uri: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
internal fun SettingsScreen(
    version: String,
    snackbarHostState: SnackbarHostState,
    onListImported: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenStores: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val obtainiumMissing = stringResource(R.string.obtainium_missing)

    // export / import of the detach list through the system file picker
    fun showBackupResult(result: Backup.Result) {
        val message = when (result) {
            is Backup.Result.Exported -> context.getString(R.string.backup_exported, result.count)
            is Backup.Result.Imported ->
                if (result.added == 0) context.getString(R.string.backup_imported_nothing)
                else context.getString(R.string.backup_imported, result.added, result.total)
            Backup.Result.EmptyList -> context.getString(R.string.backup_empty)
            Backup.Result.InvalidFile -> context.getString(R.string.backup_invalid)
            is Backup.Result.Failed -> context.getString(R.string.snackbar_error, result.message)
        }
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) scope.launch { showBackupResult(Backup.exportTo(context, uri)) }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            val result = Backup.importFrom(context, uri)
            if (result is Backup.Result.Imported && result.added > 0) onListImported()
            showBackupResult(result)
        }
    }
    // automatic backup into a folder picked once
    var autoBackupFolder by remember { mutableStateOf(AutoBackup.folderName(context)) }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { AutoBackup.enable(context, uri) }
            autoBackupFolder = AutoBackup.folderName(context)
            snackbarHostState.showSnackbar(
                context.getString(
                    if (AutoBackup.failed(context)) R.string.auto_backup_failed else R.string.auto_backup_on,
                    autoBackupFolder.orEmpty()
                )
            )
        }
    }
    val backup = listOf(
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_upload),
            R.string.backup_export,
            stringResource(R.string.backup_export_summary)
        ) {
            scope.launch {
                if (Backup.hasDetached()) exportLauncher.launch(Backup.suggestedFileName())
                else showBackupResult(Backup.Result.EmptyList)
            }
        },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_download),
            R.string.backup_import,
            stringResource(R.string.backup_import_summary)
        ) { importLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_description),
            R.string.auto_backup,
            autoBackupFolder?.let {
                if (AutoBackup.failed(context)) stringResource(R.string.auto_backup_failed, it)
                else stringResource(R.string.auto_backup_summary_on, it)
            } ?: stringResource(R.string.auto_backup_summary_off),
            checked = autoBackupFolder != null,
        ) {
            // starts in Documents: Android doesn't let apps pick the root of Download
            if (autoBackupFolder == null) folderLauncher.launch(
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")
            )
            else {
                AutoBackup.disable(context)
                autoBackupFolder = null
            }
        },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_history),
            R.string.history_title,
            stringResource(R.string.history_summary),
            onClick = onOpenHistory,
        ),
    )

    // detaching new apps from outside Play Store in the background
    var autoDetach by remember { mutableStateOf(AutoDetach.enabled(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val automation = buildList {
        add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_apps),
            R.string.auto_detach,
            stringResource(R.string.auto_detach_summary),
            checked = autoDetach,
        ) {
            autoDetach = !autoDetach
            AutoDetach.setEnabled(context, autoDetach)
            if (autoDetach && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !NotificationManagerCompat.from(context).areNotificationsEnabled()
            ) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        })
        if (autoDetach) add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_verified),
            R.string.trusted_stores,
            stringResource(R.string.trusted_stores_summary),
            onClick = onOpenStores,
        ))
    }

    val update = Updater.state
    val updateSummary = when (update) {
        UpdateState.Idle -> stringResource(R.string.update_idle, version)
        UpdateState.Checking -> stringResource(R.string.update_checking)
        UpdateState.UpToDate -> stringResource(R.string.update_latest, version)
        is UpdateState.Available -> stringResource(R.string.update_available, update.version)
        is UpdateState.Downloading ->
            stringResource(R.string.update_downloading, update.version, (update.progress * 100).toInt())
        is UpdateState.Installing -> stringResource(R.string.update_installing, update.version)
        is UpdateState.Failed ->
            if (update.signatureMismatch) stringResource(R.string.update_signature)
            else stringResource(R.string.update_failed, update.message)
    }
    val updates = listOf(
        SettingsItem(
            Icons.Filled.Notifications,
            R.string.update_on_launch,
            stringResource(R.string.update_on_launch_summary),
            checked = UpdatePrompt.checkOnLaunch,
        ) { UpdatePrompt.updateCheckOnLaunch(!UpdatePrompt.checkOnLaunch) },
        SettingsItem(
            Icons.Filled.Refresh,
            R.string.update_check,
            updateSummary,
            progress = when (update) {
                is UpdateState.Downloading -> update.progress
                UpdateState.Checking, is UpdateState.Installing -> -1f
                else -> null
            }
        ) {
            when {
                update is UpdateState.Available || update is UpdateState.Downloading ||
                    update is UpdateState.Installing -> UpdatePrompt.show()
                update is UpdateState.Failed && update.signatureMismatch ->
                    context.openUri("$REPO_URL/releases/latest")
                else -> Updater.check(version)
            }
        },
        SettingsItem(
            Icons.Filled.Add,
            R.string.settings_obtainium,
            stringResource(R.string.settings_obtainium_summary)
        ) {
            // obtainium://add/<url> opens Obtainium's "add app" screen prefilled with the repo
            if (!context.openUri("obtainium://add/$REPO_URL")) {
                scope.launch { snackbarHostState.showSnackbar(obtainiumMissing) }
                context.openUri(OBTAINIUM_URL)
            }
        },
    )
    val about = listOf(
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_new_releases),
            R.string.settings_releases,
            stringResource(R.string.settings_releases_summary)
        ) { context.openUri("$REPO_URL/releases") },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_code),
            R.string.settings_source,
            stringResource(R.string.settings_source_summary)
        ) { context.openUri(REPO_URL) },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_extension),
            R.string.settings_module,
            stringResource(R.string.settings_module_summary)
        ) { context.openUri(MODULE_REPO_URL) },
        SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_fork),
            R.string.settings_original,
            stringResource(R.string.settings_original_summary)
        ) { context.openUri(ORIGINAL_URL) },
    )

    var themeDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    val language = AppLanguage.current(context)
    val appearance = buildList {
        add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_palette),
            R.string.settings_theme,
            stringResource(AppTheme.mode.label),
        ) { themeDialog = true })
        add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_language),
            R.string.settings_language,
            language.nativeName ?: stringResource(R.string.language_system),
        ) { languageDialog = true })
        if (AppTheme.supportsDynamicColor) add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_contrast),
            R.string.settings_dynamic_color,
            stringResource(R.string.settings_dynamic_color_summary),
            checked = AppTheme.dynamicColor,
        ) { AppTheme.updateDynamicColor(!AppTheme.dynamicColor) })
        add(SettingsItem(
            ImageVector.vectorResource(R.drawable.ic_liquid_glass),
            R.string.settings_liquid_glass,
            stringResource(
                if (GlassBlurSupported) R.string.settings_liquid_glass_summary
                else R.string.settings_liquid_glass_summary_legacy
            ),
            checked = AppTheme.liquidGlass,
        ) { AppTheme.updateLiquidGlass(!AppTheme.liquidGlass) })
    }

    PinnedPage(stringResource(R.string.settings), stringResource(R.string.settings_subtitle)) {
        settingsCard(R.string.settings_appearance, R.string.settings_appearance_hint, appearance) { ScaleRow() }
        settingsCard(R.string.auto_group, R.string.auto_group_hint, automation)
        settingsCard(R.string.backup_group, R.string.backup_group_hint, backup)
        settingsCard(R.string.settings_updates, R.string.settings_updates_hint, updates)
        settingsCard(R.string.settings_about, R.string.settings_about_hint, about)
        item(key = "license") {
            Text(
                stringResource(R.string.settings_license),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 4.dp)
            )
        }
    }

    if (themeDialog) ChoiceDialog(
        title = stringResource(R.string.settings_theme),
        options = ThemeMode.entries.map { stringResource(it.label) },
        selected = AppTheme.mode.ordinal,
        onSelect = {
            themeDialog = false
            AppTheme.updateMode(ThemeMode.entries[it])
        },
        onDismiss = { themeDialog = false },
    )
    if (languageDialog) {
        val activity = LocalActivity.current
        ChoiceDialog(
            title = stringResource(R.string.settings_language),
            options = AppLanguage.entries.map { it.nativeName ?: stringResource(R.string.language_system) },
            symbols = AppLanguage.entries.map { it.flag },
            selected = language.ordinal,
            onSelect = {
                languageDialog = false
                if (activity != null) AppLanguage.set(activity, AppLanguage.entries[it])
            },
            onDismiss = { languageDialog = false },
        )
    }
}

private fun LazyListScope.settingsCard(
    @StringRes title: Int,
    @StringRes hint: Int,
    items: List<SettingsItem>,
    /** One more row after [items], with a control of its own. */
    last: (@Composable () -> Unit)? = null,
) {
    item(key = title) {
        SectionCard(stringResource(title), subtitle = stringResource(hint)) {
            items.forEachIndexed { index, item ->
                SettingsRow(
                    title = stringResource(item.title),
                    summary = item.summary,
                    leading = { IconTile(item.icon) },
                    onClick = item.onClick,
                    checked = item.checked,
                    divider = index < items.lastIndex || last != null,
                ) {
                    item.progress?.let { progress -> UpdateProgress(progress) }
                }
            }
            last?.invoke()
        }
    }
}

/** Slider for the interface scale. It applies on release: the slider itself would move under the finger. */
@Composable
private fun ScaleRow() {
    val name = stringResource(R.string.settings_scale)
    var percent by remember(AppTheme.uiScale) { mutableIntStateOf(AppTheme.uiScale) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        IconTile(ImageVector.vectorResource(R.drawable.ic_scale))
        Column(Modifier.padding(start = 14.dp)) {
            Row {
                Text(
                    name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Text(
                    "$percent%",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = percent.toFloat(),
                onValueChange = { percent = (it / UI_SCALE_STEP).roundToInt() * UI_SCALE_STEP },
                onValueChangeFinished = { AppTheme.updateUiScale(percent) },
                valueRange = UI_SCALES.first.toFloat()..UI_SCALES.last.toFloat(),
                steps = (UI_SCALES.last - UI_SCALES.first) / UI_SCALE_STEP - 1,
                // at 120% the thumb is where a swipe from the edge means Back
                modifier = Modifier
                    .systemGestureExclusion()
                    .semantics { contentDescription = name },
            )
        }
    }
}

/** Progress of a check or a download under the row's text; negative while the amount is unknown. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateProgress(progress: Float) {
    val modifier = Modifier
        .fillMaxWidth()
        .padding(top = 8.dp)
    if (progress < 0f) LinearWavyProgressIndicator(modifier)
    else LinearWavyProgressIndicator(progress = { progress }, modifier = modifier)
}
