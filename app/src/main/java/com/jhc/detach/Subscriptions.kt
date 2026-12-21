// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * A preset list followed by link: a JSON file in the export format of "My presets" (or a plain
 * detach list), usually kept on GitHub or in a Gist. Its presets are read-only here and are
 * fetched again when the list gets old.
 */
internal data class Subscription(
    val id: String,
    /** The link as the user gave it. */
    val url: String,
    /** The file's own "name", else taken from the link. */
    val name: String,
    val description: String?,
    val presets: List<CustomPreset>,
    /** When the list was last fetched, in epoch millis. */
    val updatedAt: Long,
    /** Why the last refresh failed; the presets from before are kept. */
    val error: String? = null,
)

internal object SubscriptionStore {
    private const val KEY = "subscriptions"
    private const val MAX_BYTES = 1024 * 1024
    /** Lists older than this are fetched again when the presets screen opens. */
    private const val STALE_AFTER_MS = 12 * 60 * 60 * 1000L

    private lateinit var prefs: SharedPreferences

    val subscriptions = mutableStateListOf<Subscription>()
    /** Ids of the subscriptions being fetched right now. */
    val refreshing = mutableStateMapOf<String, Boolean>()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("presets", Context.MODE_PRIVATE)
        subscriptions.clear()
        subscriptions += load(prefs.getString(KEY, null).orEmpty())
    }

    sealed interface Result {
        data class Added(val subscription: Subscription) : Result
        data class Updated(val count: Int) : Result
        data object AlreadyAdded : Result
        data object InvalidLink : Result
        data object InvalidFile : Result
        data class Failed(val message: String) : Result
    }

    /** Fetches the list behind [link] and keeps it; nothing is saved when that fails. */
    suspend fun add(link: String): Result {
        val url = normalize(link) ?: return Result.InvalidLink
        if (subscriptions.any { normalize(it.url) == url }) return Result.AlreadyAdded
        val fetched = when (val r = fetch(url)) {
            is Fetched.Ok -> r
            is Fetched.Error -> return r.result
        }
        val subscription = Subscription(
            id = UUID.randomUUID().toString(),
            url = link.trim(),
            name = fetched.name ?: nameFromLink(url),
            description = fetched.description,
            presets = fetched.presets,
            updatedAt = System.currentTimeMillis(),
        )
        subscriptions += subscription
        persist()
        return Result.Added(subscription)
    }

    /** Fetches one list again. On failure the old presets stay and the error is shown. */
    suspend fun refresh(id: String): Result {
        val current = subscriptions.firstOrNull { it.id == id } ?: return Result.Updated(0)
        if (refreshing[id] == true) return Result.Updated(0)
        refreshing[id] = true
        try {
            val url = normalize(current.url) ?: return Result.InvalidLink
            val result = fetch(url)
            val latest = subscriptions.firstOrNull { it.id == id } ?: return Result.Updated(0)
            val updated = when (result) {
                is Fetched.Ok -> latest.copy(
                    name = result.name ?: latest.name,
                    description = result.description,
                    presets = result.presets,
                    updatedAt = System.currentTimeMillis(),
                    error = null,
                )
                is Fetched.Error -> latest.copy(error = result.message)
            }
            replace(updated)
            return if (result is Fetched.Error) result.result else Result.Updated(1)
        } finally {
            refreshing.remove(id)
        }
    }

    /** Refreshes every list, or only the old ones; returns how many were fetched without errors. */
    suspend fun refreshAll(onlyStale: Boolean): Int {
        val now = System.currentTimeMillis()
        var ok = 0
        subscriptions.toList()
            .filter { !onlyStale || now - it.updatedAt > STALE_AFTER_MS }
            .forEach { if (refresh(it.id) is Result.Updated) ok++ }
        return ok
    }

    fun remove(id: String) {
        subscriptions.removeAll { it.id == id }
        persist()
    }

    /** Puts back a removed subscription (undo). */
    fun restore(subscription: Subscription, index: Int) {
        if (subscriptions.any { it.id == subscription.id }) return
        subscriptions.add(index.coerceIn(0, subscriptions.size), subscription)
        persist()
    }

    private fun replace(subscription: Subscription) {
        val index = subscriptions.indexOfFirst { it.id == subscription.id }
        if (index < 0) return
        subscriptions[index] = subscription
        persist()
    }

    /**
     * The address to download: GitHub file pages become raw links, Gist pages their raw file.
     * Null when it's not an https link.
     */
    fun normalize(link: String): String? {
        val trimmed = link.trim()
        val uri = Uri.parse(if ("://" in trimmed) trimmed else "https://$trimmed")
        if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrEmpty()) return null
        val host = uri.host!!.lowercase()
        val segments = uri.pathSegments
        return when {
            // github.com/<owner>/<repo>/blob/<ref>/<path> -> raw.githubusercontent.com/<owner>/<repo>/<ref>/<path>
            host == "github.com" && segments.size >= 5 && segments[2] == "blob" ->
                "https://raw.githubusercontent.com/" +
                        (listOf(segments[0], segments[1]) + segments.drop(3)).joinToString("/")
            // gist.github.com/<user>/<id> -> its first file, latest revision
            host == "gist.github.com" && segments.size in 1..2 ->
                "https://gist.githubusercontent.com/${segments.joinToString("/")}/raw"
            else -> uri.buildUpon().fragment(null).build().toString()
        }
    }

    private fun nameFromLink(url: String): String {
        val uri = Uri.parse(url)
        val file = uri.pathSegments.lastOrNull { it != "raw" }
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() && it.length < 40 }
        return file ?: uri.host.orEmpty()
    }

    private sealed interface Fetched {
        class Ok(val name: String?, val description: String?, val presets: List<CustomPreset>) : Fetched
        class Error(val result: Result, val message: String) : Fetched
    }

    private suspend fun fetch(url: String): Fetched = withContext(Dispatchers.IO) {
        val text = try {
            download(url)
        } catch (e: TooLarge) {
            return@withContext Fetched.Error(Result.InvalidFile, e.message.orEmpty())
        } catch (e: Exception) {
            val message = e.message ?: e.javaClass.simpleName
            return@withContext Fetched.Error(Result.Failed(message), message)
        }
        parseList(text)
            ?.let { Fetched.Ok(it.first, it.second, it.third) }
            ?: Fetched.Error(Result.InvalidFile, "not a preset list")
    }

    private class TooLarge : IOException("file is larger than 1 MB")

    private fun download(url: String): String {
        var address = URL(url)
        // HttpURLConnection follows redirects only within one protocol; allow a few https hops
        repeat(5) {
            val conn = address.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", "zygisk-detach-app")
                conn.setRequestProperty("Cache-Control", "no-cache")
                when (val code = conn.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        if (conn.contentLengthLong > MAX_BYTES) throw TooLarge()
                        return conn.inputStream.use { input ->
                            val bytes = input.readNBytesCompat(MAX_BYTES + 1)
                            if (bytes.size > MAX_BYTES) throw TooLarge()
                            String(bytes)
                        }
                    }
                    301, 302, 303, 307, 308 -> {
                        val next = URL(address, conn.getHeaderField("Location") ?: throw IOException("HTTP $code"))
                        if (next.protocol != "https") throw IOException("redirect to ${next.protocol}")
                        address = next
                    }
                    else -> throw IOException("HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** (name, description, presets) of a presets file or a plain detach list; null if neither. */
    private fun parseList(text: String): Triple<String?, String?, List<CustomPreset>>? {
        val trimmed = text.trimStart()
        if (trimmed.startsWith("{")) {
            val presets = PresetStore.parse(text)?.takeIf { it.isNotEmpty() } ?: return null
            val root = try {
                JSONObject(text)
            } catch (_: Exception) {
                return null
            }
            return Triple(
                root.optString("name").trim().takeIf { it.isNotEmpty() },
                root.optString("description").trim().takeIf { it.isNotEmpty() },
                presets,
            )
        }
        val packages = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (packages.isEmpty() || packages.any { !PACKAGE_NAME.matches(it) }) return null
        return Triple(null, null, listOf(CustomPreset(UUID.randomUUID().toString(), "", packages.distinct())))
    }

    private fun persist() {
        prefs.edit().putString(KEY, JSONArray().apply {
            subscriptions.forEach { s ->
                put(JSONObject()
                    .put("id", s.id)
                    .put("url", s.url)
                    .put("name", s.name)
                    .put("description", s.description ?: "")
                    .put("updatedAt", s.updatedAt)
                    .put("error", s.error ?: "")
                    .put("presets", JSONArray().apply {
                        s.presets.forEach { p ->
                            put(JSONObject()
                                .put("id", p.id)
                                .put("name", p.name)
                                .put("description", p.description ?: "")
                                .put("packages", JSONArray(p.packages)))
                        }
                    }))
            }
        }.toString()).apply()
    }

    private fun load(text: String): List<Subscription> = try {
        val array = JSONArray(text.ifBlank { "[]" })
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val presets = item.getJSONArray("presets")
            Subscription(
                id = item.getString("id"),
                url = item.getString("url"),
                name = item.getString("name"),
                description = item.optString("description").takeIf { it.isNotEmpty() },
                presets = (0 until presets.length()).map { j ->
                    val p = presets.getJSONObject(j)
                    val packages = p.getJSONArray("packages")
                    CustomPreset(
                        id = p.getString("id"),
                        name = p.getString("name"),
                        packages = (0 until packages.length()).map { packages.getString(it) },
                        description = p.optString("description").takeIf { it.isNotEmpty() },
                    )
                },
                updatedAt = item.optLong("updatedAt"),
                error = item.optString("error").takeIf { it.isNotEmpty() },
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}
