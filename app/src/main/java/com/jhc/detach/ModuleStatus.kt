// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import com.topjohnwu.superuser.Shell
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

const val MODULE_ID = "zygisk-detach"
const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
const val MODULE_RELEASES = "https://github.com/skofqq/zygisk-detach/releases"

/** What the root shell sees of the zygisk-detach module. */
data class ModuleStatus(
    /** The detach binary is in place, so the detach list can be read and written. */
    val installed: Boolean,
    /** "v1.24.0" from module.prop, if any. */
    val version: String?,
    /** Our module rather than the original by j-hc. */
    val own: Boolean,
    /** Turned off in the root manager: Play Store is not patched until it is turned back on. */
    val disabled: Boolean,
    /** Marked for removal in the root manager. */
    val removing: Boolean,
    /** Installed or updated in the root manager, but the device hasn't rebooted since. */
    val updatePending: Boolean,
    /** Magisk reports Zygisk off and no other Zygisk provider module is active. */
    val zygiskOff: Boolean,
    /** No Magisk (KernelSU, APatch) and no module that provides Zygisk is active. */
    val zygiskMissing: Boolean = false,
    /** Other active modules that also detach apps or write the detach list: names from module.prop. */
    val conflicts: List<String> = emptyList(),
) {
    companion object {
        /** Reads everything in one root call, so app start doesn't wait on several. */
        fun read(): ModuleStatus {
            val script = """
                M=$MODULE_DIR
                [ -f ${'$'}M/detach ] && echo has:bin
                grep -qs skofqq/zygisk-detach ${'$'}M/module.prop && echo has:own
                [ -f ${'$'}M/disable ] && echo has:disable
                [ -f ${'$'}M/remove ] && echo has:remove
                [ -d /data/adb/modules_update/$MODULE_ID ] && echo has:update
                sed -n 's/^version=/prop:version=/p' ${'$'}M/module.prop 2>/dev/null
                if command -v magisk >/dev/null 2>&1; then
                  echo has:magisk
                  magisk --sqlite "SELECT value FROM settings WHERE key='zygisk'" 2>/dev/null | sed 's/^/zygisk:/'
                fi
                # the Zygisk built into SukiSU-Ultra has no module
                [ -f /data/adb/ksu/.builtin_zygisk ] && echo has:provider
                for d in /data/adb/modules/*; do
                  case "${'$'}{d##*/}" in ($MODULE_ID) continue;; esac
                  case "${'$'}{d##*/}" in (rezygisk|zygisksu|zygisknextsu|*[Nn]eozygisk*|*[Nn]yazygisk*)
                    [ -f "${'$'}d/disable" ] || [ -f "${'$'}d/remove" ] || echo has:provider;; esac
                  # a provider under another id still ships its daemon
                  for z in "${'$'}d"/bin/zygiskd* "${'$'}d"/bin/zygisk-ptrace*; do
                    [ -f "${'$'}z" ] && [ ! -f "${'$'}d/disable" ] && [ ! -f "${'$'}d/remove" ] && echo has:provider
                  done
                  [ -f "${'$'}d/disable" ] || [ -f "${'$'}d/remove" ] && continue
                  # another detach module, or one whose boot scripts rewrite the list (play-detach,
                  # morphe-autodetach, ReVanced modules with their own detach step)
                  conflict=
                  case "${'$'}{d##*/}" in (*[Dd]etach*) conflict=1;; esac
                  [ -z "${'$'}conflict" ] && grep -qsE 'detach\.(bin|txt)' "${'$'}d"/post-fs-data.sh "${'$'}d"/service.sh "${'$'}d"/boot-completed.sh && conflict=1
                  if [ -n "${'$'}conflict" ]; then
                    name=${'$'}(sed -n 's/^name=//p' "${'$'}d/module.prop" 2>/dev/null | head -n 1)
                    echo "conflict:${'$'}{name:-${'$'}{d##*/}}"
                  fi
                done
            """.trimIndent()
            val lines = Shell.cmd(script).exec().out
            fun has(flag: String) = "has:$flag" in lines
            val zygiskSetting = lines.firstOrNull { it.startsWith("zygisk:") }
            return ModuleStatus(
                installed = has("bin"),
                version = lines.firstOrNull { it.startsWith("prop:version=") }
                    ?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() },
                own = has("own"),
                disabled = has("disable"),
                removing = has("remove"),
                updatePending = has("update"),
                // Magisk prints "value=0"; without Magisk (KernelSU, APatch) nothing is printed
                zygiskOff = zygiskSetting?.substringAfter("value=")?.trim() == "0" && !has("provider"),
                zygiskMissing = !has("magisk") && !has("provider"),
                conflicts = lines.filter { it.startsWith("conflict:") }
                    .map { it.substringAfter(':').trim() }.filter { it.isNotEmpty() }.distinct(),
            )
        }

        fun enable(): Boolean = Shell.cmd("rm -f $MODULE_DIR/disable").exec().isSuccess

        /** Takes back a removal marked in the root manager. */
        fun keep(): Boolean = Shell.cmd("rm -f $MODULE_DIR/remove").exec().isSuccess

        fun reboot() {
            Shell.cmd("svc power reboot || reboot").submit()
        }
    }
}

/**
 * Newest release of our module, from module/update.json on main: the same file root managers read.
 * Cached for a few hours so every app start doesn't go to the network.
 */
object ModuleRelease {
    private const val UPDATE_JSON = "https://raw.githubusercontent.com/skofqq/zygisk-detach/main/module/update.json"
    private const val CACHE_MS = 6 * 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences("module", Context.MODE_PRIVATE)

    /** "1.0", or null when nothing is known yet. */
    fun latest(context: Context): String? {
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val cached = prefs.getString("own_latest", null)
        if (cached != null && now - prefs.getLong("own_checked", 0) in 0 until CACHE_MS) return cached
        val fresh = try {
            fetch().version
        } catch (_: Exception) {
            return cached
        }
        prefs.edit().putString("own_latest", fresh).putLong("own_checked", now).apply()
        return fresh
    }

    private class Release(val version: String, val zipUrl: String)

    private fun <T> open(url: String, read: (HttpURLConnection) -> T): T {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", "zygisk-detach-app")
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) error("GitHub HTTP ${conn.responseCode}")
            return read(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetch(): Release {
        val json = JSONObject(open(UPDATE_JSON) { c -> c.inputStream.bufferedReader().use { it.readText() } })
        return Release(json.getString("version").removePrefix("v"), json.getString("zipUrl"))
    }

    /**
     * Downloads the newest module and hands it to the root manager, which puts it in place at the next
     * reboot. The detach list isn't touched. Returns what went wrong, or null.
     */
    @Synchronized
    fun install(context: Context): String? {
        val zip = File(context.cacheDir, "module.zip")
        return try {
            open(fetch().zipUrl) { c -> c.inputStream.use { from -> zip.outputStream().use { from.copyTo(it) } } }
            // a login page or half a file must not reach the root manager
            val id = ZipFile(zip).use { z ->
                z.getEntry("module.prop")?.let { e -> z.getInputStream(e).bufferedReader().use { it.readText() } }
            }.orEmpty().lines()
            if ("id=$MODULE_ID" !in id) error("not the $MODULE_ID module")
            val result = Shell.cmd(
                """
                Z='${zip.absolutePath}'
                if command -v magisk >/dev/null 2>&1; then magisk --install-module "${'$'}Z"
                elif [ -x /data/adb/ksud ]; then /data/adb/ksud module install "${'$'}Z"
                elif [ -x /data/adb/apd ]; then /data/adb/apd module install "${'$'}Z"
                else echo "no root manager found"; false; fi 2>&1
                """.trimIndent()
            ).exec()
            if (result.isSuccess) null else result.out.takeLast(3).joinToString("\n").ifEmpty { "error ${result.code}" }
        } catch (e: Exception) {
            e.message ?: e.toString()
        } finally {
            zip.delete()
        }
    }

    /** The release the user chose to stop hearing about. */
    fun dismissed(context: Context): String? = prefs(context).getString("own_dismissed", null)

    fun dismiss(context: Context, version: String) {
        prefs(context).edit().putString("own_dismissed", version).apply()
    }
}

/** Compares dotted version numbers, e.g. "1.10" is newer than "1.9". A leading "v" is ignored. */
fun isNewerVersion(candidate: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', ' ').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
