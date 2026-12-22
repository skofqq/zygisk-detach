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

    /** What [update] did: the shell result, and the module's whole list after it. */
    class Update(val result: ShellResult, val list: List<String>)

    /**
     * Adds and removes packages on top of what the module has right now, so a change made by something
     * else in the meantime (automatic detaching runs in the background) is never undone by accident.
     */
    @Synchronized
    fun update(
        context: Context,
        add: Collection<String>,
        remove: Collection<String> = emptyList(),
        source: HistorySource,
    ): Update {
        val before = read()
            ?: return Update(ShellResult(false, "", context.getString(R.string.error_list_unreadable)), emptyList())
        val after = mergeList(before, add, remove)
        // nothing to write: don't restart Play Store for it
        if (after == before) return Update(ShellResult(true, "", ""), before)
        val result = replace(context, before, after, source)
        return Update(result, if (result.ok) after else before)
    }

    internal fun mergeList(now: List<String>, add: Collection<String>, remove: Collection<String>): List<String> =
        (now + add).distinct() - remove.toSet()

    /** The list as the app last saw it, empty if it never did. */
    fun lastKnown(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_KNOWN, null)
            .orEmpty().split(' ').filter { it.isNotEmpty() }

    /** Puts [packages] in place of a list the module can't read any more. */
    @Synchronized
    fun recover(context: Context, packages: List<String>): ShellResult =
        replace(context, lastKnown(context), packages, HistorySource.MANUAL)

    private fun replace(
        context: Context, before: List<String>, packages: List<String>, source: HistorySource,
    ): ShellResult {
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
    @Synchronized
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
