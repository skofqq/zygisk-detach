// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import com.topjohnwu.superuser.Shell

private const val VENDING = "com.android.vending"

/**
 * Whether the module's hook is actually running inside Play Store right now. The module logs
 * "Loaded com.android.vending" under the zygisk-detach tag from inside every Play Store process it
 * patched, and "ERROR ..." when a step failed. Those lines carry the pid of the process, so they are
 * matched against the Play Store processes that are running now.
 *
 * "Loaded" only means that the hook was placed: some Zygisk versions take it back right after. Our own
 * module therefore also says "Active" once a call has gone through the hook, and keeps the last word
 * of every process in /data/adb/zygisk-detach/status, where it outlives the log.
 */
sealed interface HookState {
    /** The current Play Store process logged that the hook is in place. */
    data object Working : HookState
    /** The module ran in Play Store but failed; [error] is its log line. */
    data class Failed(val error: String) : HookState
    /** Play Store started after the oldest kept log line and the module said nothing: no hook. */
    data object NotLoaded : HookState
    data object StoreNotRunning : HookState
    /** The module only hooks Play Store when the list has something in it. */
    data object ListEmpty : HookState
    /** Play Store started before the oldest kept log line, so the log can't tell. */
    data object Unknown : HookState
}

object HookCheck {
    fun check(listEmpty: Boolean, ownModule: Boolean): HookState {
        if (listEmpty) return HookState.ListEmpty
        // one root call: Play Store processes with their start time, the boot time, the module's log
        // lines and the time of the oldest line still in the log buffer
        val script = """
            ticks=${'$'}(getconf CLK_TCK 2>/dev/null || echo 100)
            echo "tck:${'$'}ticks"
            sed -n 's/^btime /btime:/p' /proc/stat
            # one ps call: looping over /proc in the shell takes seconds
            ps -A -o PID,NAME 2>/dev/null | while read -r pid name; do
              case "${'$'}name" in ($VENDING|$VENDING:*)
                echo "proc:${'$'}pid:${'$'}(cut -d' ' -f22 /proc/${'$'}pid/stat 2>/dev/null)";;
              esac
            done
            for f in /data/adb/zygisk-detach/status/*; do
              [ -f "${'$'}f" ] && echo "status:${'$'}(tr '\n' ';' < "${'$'}f")"
            done
            logcat -d -b main -v epoch -s zygisk-detach 2>/dev/null | sed 's/^/log:/'
            logcat -d -b main -v epoch 2>/dev/null | head -n 3 | sed 's/^/first:/'
        """.trimIndent()
        val lines = Shell.cmd(script).exec().out
        return parse(lines, ownModule)
    }

    internal fun parse(lines: List<String>, ownModule: Boolean): HookState {
        val ticks = lines.firstOrNull { it.startsWith("tck:") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 100L
        val btime = lines.firstOrNull { it.startsWith("btime:") }?.substringAfter(':')?.trim()?.toLongOrNull()
        // pid -> start time in seconds since the epoch
        val procs = lines.filter { it.startsWith("proc:") }.mapNotNull {
            val parts = it.split(':')
            val pid = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val start = parts.getOrNull(2)?.trim()?.toLongOrNull()
            pid to (if (start != null && btime != null) btime + start / ticks else null)
        }.toMap()
        if (procs.isEmpty()) return HookState.StoreNotRunning

        // reports of the processes that run now; the time tells a pid that was used again apart
        val reports = lines.filter { it.startsWith("status:") }.map { line ->
            line.removePrefix("status:").split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        }.filter { report ->
            val pid = report["pid"]?.toIntOrNull()
            val time = report["time"]?.toLongOrNull()
            pid in procs && time != null && time >= (procs[pid] ?: 0L) - 2
        }
        reports.firstOrNull { it["state"] == "failed" }?.let { return HookState.Failed(it["error"].orEmpty()) }
        if (reports.any { it["state"] == "active" }) return HookState.Working

        val logs = lines.filter { it.startsWith("log:") }.mapNotNull { parseLogLine(it.removePrefix("log:")) }
        val ours = logs.filter { it.pid in procs }
        val proof = if (ownModule) "Active in Play Store" else "Loaded $VENDING"
        ours.lastOrNull { it.message.contains(proof) }?.let { return HookState.Working }
        ours.lastOrNull { it.message.contains("ERROR") }?.let {
            return HookState.Failed(it.message.substringAfter("] ").trim())
        }

        // placed, but nothing has gone through it yet
        if (ownModule && (reports.isNotEmpty() || ours.any { it.message.contains("Loaded") })) return HookState.Unknown

        // nothing from the running Play Store: either the hook never ran, or the line already left
        // the log buffer. The oldest kept line tells which.
        val firstLog = lines.filter { it.startsWith("first:") }
            .firstNotNullOfOrNull { parseLogLine(it.removePrefix("first:"))?.time }
        val newestStart = procs.values.filterNotNull().maxOrNull()
        return if (firstLog != null && newestStart != null && newestStart > firstLog + 1) HookState.NotLoaded
        else HookState.Unknown
    }

    private class LogLine(val time: Long, val pid: Int, val message: String)

    /** "1734790000.123  1234  1250 D zygisk-detach: [122] Loaded com.android.vending" */
    private fun parseLogLine(line: String): LogLine? {
        val parts = line.trim().split(Regex("\\s+"), limit = 5)
        if (parts.size < 5) return null
        val time = parts[0].substringBefore('.').toLongOrNull() ?: return null
        val pid = parts[1].toIntOrNull() ?: return null
        return LogLine(time, pid, parts[4].substringAfter(": ", parts[4]))
    }

    /** Stops Play Store, so its next start loads the hook (and the current list) again. */
    fun restartStore() {
        Shell.cmd("am force-stop $VENDING").exec()
    }
}
