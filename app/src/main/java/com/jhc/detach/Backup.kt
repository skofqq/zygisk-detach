package com.jhc.detach

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Export and import of the detach list, so it can move to another device or be restored after a
 * reflash. The file is plain text: one package name per line, lines starting with # are comments.
 */
internal object Backup {
    private const val HEADER = "# Zygisk Detach list: one package name per line"
    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    sealed interface Result {
        data class Exported(val count: Int) : Result
        data class Imported(val added: Int, val total: Int) : Result
        data object EmptyList : Result
        data object InvalidFile : Result
        data class Failed(val message: String) : Result
    }

    fun suggestedFileName() = "zygisk-detach-list.txt"

    /** Checked before the file picker opens, so an empty list doesn't leave an empty file behind. */
    suspend fun hasDetached(): Boolean = withContext(Dispatchers.IO) { !detachedNow().isNullOrEmpty() }

    private fun detachedNow(): List<String>? = DetachList.read()

    internal fun listText(packages: List<String>) =
        (listOf(HEADER) + packages.sorted()).joinToString("\n", postfix = "\n")

    suspend fun exportTo(context: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        try {
            val packages = detachedNow() ?: return@withContext Result.Failed(
                context.getString(R.string.error_no_module)
            )
            if (packages.isEmpty()) return@withContext Result.EmptyList
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(listText(packages).toByteArray()) }
            Result.Exported(packages.size)
        } catch (e: Exception) {
            Result.Failed(e.message ?: e.toString())
        }
    }

    /** Adds the packages from the file to the current list; nothing already detached is removed. */
    suspend fun importFrom(context: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        try {
            val lines = context.contentResolver.openInputStream(uri)!!.use {
                // a detach list is tiny; anything bigger is not one
                val bytes = it.readNBytesCompat(256 * 1024)
                String(bytes).lines()
            }
            val fromFile = lines.map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
            if (fromFile.isEmpty() || fromFile.any { !PACKAGE_NAME.matches(it) }) {
                return@withContext Result.InvalidFile
            }
            val current = detachedNow() ?: return@withContext Result.Failed(
                context.getString(R.string.error_no_module)
            )
            val merged = (current + fromFile).distinct()
            val added = merged.size - current.size
            if (added > 0) {
                val result = DetachList.update(context, add = fromFile, source = HistorySource.IMPORT).result
                if (!result.ok) return@withContext Result.Failed(result.err)
            }
            Result.Imported(added, merged.size)
        } catch (e: Exception) {
            Result.Failed(e.message ?: e.toString())
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}

/**
 * Optional automatic backup: after every change the list is written to a file in a folder the user
 * picked once (through the system folder picker, so no storage permission is needed).
 */
internal object AutoBackup {
    private const val PREFS = "auto_backup"
    private const val FILE_NAME = "zygisk-detach-list.txt"

    fun enabled(context: Context) = folder(context) != null

    /** The picked folder, while auto backup is on. */
    fun folder(context: Context): Uri? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("folder", null)?.let(Uri::parse)

    /** A short name of the folder for the settings row: "Download/Backups". */
    fun folderName(context: Context): String? = folder(context)?.let { uri ->
        DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifEmpty {
            DocumentsContract.getTreeDocumentId(uri)
        }
    }

    /** Turns auto backup on with a folder from ACTION_OPEN_DOCUMENT_TREE, and saves the list there. */
    fun enable(context: Context, folder: Uri) {
        context.contentResolver.takePersistableUriPermission(
            folder, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        // the previous folder isn't needed any more
        folder(context)?.takeIf { it != folder }?.let { release(context, it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("folder", folder.toString()).remove("file").remove("failed").apply()
        DetachList.read()?.let { run(context, it) }
    }

    fun disable(context: Context) {
        folder(context)?.let { release(context, it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun release(context: Context, uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
    }

    /** Set when the last backup couldn't be written (the folder was deleted or access revoked). */
    fun failed(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("failed", false)

    /** Time of the last successful backup, 0 if none. */
    fun lastTime(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("time", 0)

    /**
     * Writes [packages] to the backup file, creating it on first use. Does nothing while off. An empty
     * list never replaces the last backup: after a reset or a lost list it is the only copy left.
     */
    fun run(context: Context, packages: List<String>) {
        if (packages.isEmpty()) return
        val folder = folder(context) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            val resolver = context.contentResolver
            val tree = DocumentsContract.buildDocumentUriUsingTree(
                folder, DocumentsContract.getTreeDocumentId(folder)
            )
            // the file made last time, if it is still there; otherwise a new one
            val file = prefs.getString("file", null)?.let(Uri::parse)?.takeIf { exists(context, it) }
                ?: findChild(context, folder, FILE_NAME)
                ?: DocumentsContract.createDocument(resolver, tree, "text/plain", FILE_NAME)
                ?: error("can't create $FILE_NAME")
            resolver.openOutputStream(file, "wt")!!.use { it.write(Backup.listText(packages).toByteArray()) }
            prefs.edit().putString("file", file.toString()).putLong("time", System.currentTimeMillis())
                .putBoolean("failed", false).apply()
        } catch (_: Exception) {
            prefs.edit().putBoolean("failed", true).apply()
        }
    }

    /** A file with this name already in the folder, say from before a reinstall. */
    private fun findChild(context: Context, folder: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            folder, DocumentsContract.getTreeDocumentId(folder)
        )
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(folder, c.getString(0))
            }
        }
        return null
    }

    private fun exists(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.moveToFirst() } == true
    } catch (_: Exception) {
        false
    }
}
