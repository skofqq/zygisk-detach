// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context

/**
 * Every write to the module's detach list goes through here, so each change lands in the history
 * and in the automatic backup, whatever made it: the ✓ button, an import or automatic detaching.
 */
internal object DetachList {
    /** The module's list now, or null when the module or its binary is not there. */
    fun read(): List<String>? {
        if (!runShell("test -f $DETACH_BIN").ok) return null
        val list = runShell("$DETACH_BIN list")
        return if (list.ok) list.out.splitn().map { it.trim() }.filter { it.isNotEmpty() } else null
    }

    /**
     * Replaces the list with [packages]. Returns the shell result; on success the change is recorded
     * as coming from [source] and backed up.
     */
    fun write(context: Context, packages: List<String>, source: HistorySource): ShellResult {
        val before = read().orEmpty()
        val result = if (packages.isEmpty()) runShell("$DETACH_BIN reset")
        else runShell("$DETACH_BIN detachall ${packages.joinToString(" ")}")
        if (result.ok) changed(context, before, packages, source)
        return result
    }

    private fun changed(context: Context, before: List<String>, after: List<String>, source: HistorySource) {
        History.record(context, source, added = after - before.toSet(), removed = before - after.toSet())
        remember(context, after)
        AutoBackup.run(context, after)
    }

    /**
     * Called with the list as it was read at start: if something else changed it since the app last
     * saw it (the module's own CLI, another app, a reflash), that goes into the history too.
     */
    fun noticeOutsideChanges(context: Context, now: List<String>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val known = prefs.getString(KEY_KNOWN, null)
        if (known == null) {
            // first start with history: take the list as it is
            remember(context, now)
            return
        }
        val before = known.split(' ').filter { it.isNotEmpty() }
        if (before.toSet() != now.toSet()) changed(context, before, now, HistorySource.OUTSIDE)
    }

    private fun remember(context: Context, list: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_KNOWN, list.sorted().joinToString(" ")).apply()
    }

    private const val PREFS = "detach_list"
    private const val KEY_KNOWN = "known"
}
