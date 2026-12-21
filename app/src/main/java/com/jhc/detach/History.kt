// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

    @Synchronized
    fun clear(context: Context) {
        file(context).delete()
    }
}

/** An installed app's name, or a known name of one that isn't installed, or the package name. */
internal fun Context.appLabel(packageName: String): String = try {
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
} catch (_: Exception) {
    KNOWN_APP_NAMES[packageName] ?: packageName
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(History.entries(context)) }
    var confirmClear by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val labels = remember { HashMap<String, String>() }
    fun label(pkg: String) = labels.getOrPut(pkg) { context.appLabel(pkg) }

    if (confirmClear) {
        AlertDialog(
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

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                subtitle = { Text(stringResource(R.string.history_subtitle)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (entries.isNotEmpty()) IconButton(onClick = { confirmClear = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.history_clear))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        if (entries.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.history_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        // entries grouped by day, each day as one segmented block
        val days = entries.groupBy { DateUtils.formatDateTime(context, it.time, DateUtils.FORMAT_SHOW_DATE) }
        LazyColumn(
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            days.forEach { (day, dayEntries) ->
                item(key = "day-$day") {
                    Text(
                        day,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp)
                    )
                }
                itemsIndexed(dayEntries, key = { _, e -> "e-${e.time}-${e.source}" }) { index, entry ->
                    HistoryCard(entry, index, dayEntries.size, ::label)
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(entry: HistoryEntry, index: Int, count: Int, label: (String) -> String) {
    val context = LocalContext.current
    Surface(
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    DateFormat.getTimeFormat(context).format(entry.time),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    " · " + stringResource(entry.source.label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (pkg in entry.added) ChangeLine("+", label(pkg), MaterialTheme.colorScheme.primary)
            for (pkg in entry.removed) ChangeLine("−", label(pkg), MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ChangeLine(sign: String, text: String, color: androidx.compose.ui.graphics.Color) {
    Row(Modifier.padding(top = 4.dp)) {
        Text(sign, color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
