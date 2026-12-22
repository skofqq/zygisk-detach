// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What made a change to the detach list. */
enum class HistorySource(@StringRes val label: Int) {
    MANUAL(R.string.history_manual),
    IMPORT(R.string.history_import),
    PRESET(R.string.history_preset),
    AUTO(R.string.history_auto),
    OUTSIDE(R.string.history_outside),
    ONCE(R.string.history_once),
    UNDO(R.string.history_undo),
}

class HistoryEntry(
    val time: Long,
    val source: HistorySource,
    val added: List<String>,
    val removed: List<String>,
)

/**
 * A local log of changes to the detach list: when, what was added and removed, and by what. One JSON
 * object per line in the app's files; only the newest entries are kept.
 */
object History {
    private const val FILE = "history.jsonl"
    private const val MAX_ENTRIES = 300

    private fun file(context: Context) = File(context.filesDir, FILE)

    @Synchronized
    fun record(context: Context, source: HistorySource, added: List<String>, removed: List<String>) {
        if (added.isEmpty() && removed.isEmpty()) return
        val line = JSONObject()
            .put("t", System.currentTimeMillis())
            .put("s", source.name)
            .put("a", JSONArray(added.sorted()))
            .put("r", JSONArray(removed.sorted()))
            .toString()
        val f = file(context)
        val lines = (if (f.exists()) f.readLines() else emptyList()) + line
        f.writeText(lines.takeLast(MAX_ENTRIES).joinToString("\n", postfix = "\n"))
    }

    /** Newest first. */
    @Synchronized
    fun entries(context: Context): List<HistoryEntry> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            try {
                val o = JSONObject(line)
                HistoryEntry(
                    time = o.getLong("t"),
                    source = HistorySource.valueOf(o.getString("s")),
                    added = o.getJSONArray("a").let { a -> List(a.length()) { a.getString(it) } },
                    removed = o.getJSONArray("r").let { r -> List(r.length()) { r.getString(it) } },
                )
            } catch (_: Exception) {
                null
            }
        }.reversed()
    }

    /**
     * The list as it was right before [entries]`[index]`: every change from the newest down to that one
     * taken back from [now]. The entries are newest first.
     */
    internal fun listBefore(now: Collection<String>, entries: List<HistoryEntry>, index: Int): Set<String> {
        val list = now.toMutableSet()
        for (entry in entries.take(index + 1)) {
            list -= entry.added.toSet()
            list += entry.removed
        }
        return list
    }

    @Synchronized
    fun clear(context: Context) {
        file(context).delete()
    }
}

/** What going back to an earlier list changes. */
private data class Restore(
    val add: List<String> = emptyList(),
    val remove: List<String> = emptyList(),
    val error: String? = null,
) {
    val isEmpty get() = add.isEmpty() && remove.isEmpty()
}

/** An installed app's name, or a known name of one that isn't installed, or the package name. */
internal fun Context.appLabel(packageName: String): String = try {
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
} catch (_: Exception) {
    KNOWN_APP_NAMES[packageName] ?: packageName
}

@Composable
fun HistoryScreen(onBack: () -> Unit, onRestored: (List<String>) -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(History.entries(context)) }
    var confirmClear by remember { mutableStateOf(false) }
    val labels = remember { HashMap<String, String>() }
    fun label(pkg: String) = labels.getOrPut(pkg) { context.appLabel(pkg) }

    if (confirmClear) {
        ScaledAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_title)) },
            confirmButton = {
                TextButton(onClick = {
                    History.clear(context)
                    entries = emptyList()
                    confirmClear = false
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    // the change to go back to, with what that means for the list as it is now
    var restoring by remember { mutableStateOf<Restore?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    restoring?.let { restore ->
        ScaledAlertDialog(
            onDismissRequest = { if (!busy) restoring = null },
            title = { Text(stringResource(R.string.history_restore_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        restore.error ?: stringResource(
                            if (restore.isEmpty) R.string.history_restore_nothing else R.string.history_restore_text
                        ),
                        color = if (restore.error != null) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                    for (pkg in restore.add) ChangeLine("+", label(pkg), MaterialTheme.colorScheme.primary)
                    for (pkg in restore.remove) ChangeLine("−", label(pkg), MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (restore.error == null && !restore.isEmpty) TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val update = withContext(Dispatchers.IO) {
                            DetachList.update(
                                context.applicationContext, restore.add, restore.remove, HistorySource.UNDO
                            )
                        }
                        busy = false
                        if (update.result.ok) {
                            restoring = null
                            entries = History.entries(context)
                            onRestored(update.list)
                        } else restoring = restore.copy(error = update.result.err)
                    }
                }) { Text(stringResource(R.string.history_restore)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { restoring = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    fun restoreBefore(entry: HistoryEntry) {
        val index = entries.indexOf(entry)
        if (index < 0) return
        scope.launch {
            val now = withContext(Dispatchers.IO) { DetachList.read() }
            restoring = if (now == null) Restore(error = context.getString(R.string.error_list_unreadable)) else {
                val target = History.listBefore(now, entries, index)
                Restore(add = (target - now.toSet()).sorted(), remove = (now - target).sorted())
            }
        }
    }

    // entries grouped by day, each day as one card
    val days = remember(entries) {
        entries.groupBy { DateUtils.formatDateTime(context, it.time, DateUtils.FORMAT_SHOW_DATE) }
    }
    PinnedPage(
        title = stringResource(R.string.history_title),
        subtitle = stringResource(R.string.history_subtitle),
        onBack = onBack,
        actions = {
            if (entries.isNotEmpty()) HeaderAction(Icons.Filled.Delete, stringResource(R.string.history_clear)) {
                confirmClear = true
            }
        },
        placeholder = if (entries.isNotEmpty()) null else {
            { padding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) {
        days.forEach { (day, dayEntries) ->
            item(key = "day-$day") {
                SectionCard(day) {
                    dayEntries.forEach { entry -> HistoryItem(entry, ::label) { restoreBefore(entry) } }
                }
            }
        }
    }
}

@Composable
private fun HistoryItem(entry: HistoryEntry, label: (String) -> String, onUndo: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    DateFormat.getTimeFormat(context).format(entry.time),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(entry.source.label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onUndo) { Text(stringResource(R.string.history_undo_action)) }
        }
        for (pkg in entry.added) ChangeLine("+", label(pkg), MaterialTheme.colorScheme.primary)
        for (pkg in entry.removed) ChangeLine("−", label(pkg), MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun ChangeLine(sign: String, text: String, color: Color) {
    Row(Modifier.padding(top = 4.dp)) {
        Text(sign, color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
