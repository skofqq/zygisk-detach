// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lets Play Store update a detached app once: takes it off the list and puts it back as soon as it has
 * been updated, or after an hour if it hasn't. Checked every time the app is opened and by a job, so
 * the app gets detached again even when this one isn't opened any more.
 */
internal object UpdateOnce {
    private const val PREFS = "update_once"
    private const val JOB_ID = 4202
    private val TIMEOUT_MS = TimeUnit.HOURS.toMillis(1)

    /** An app waiting for its update; [updated] is its last update time when the wait began. */
    data class Waiting(val updated: Long, val since: Long)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun lastUpdate(context: Context, packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Takes [packageName] off the list for the update. */
    @Synchronized
    fun start(context: Context, packageName: String): DetachList.Update {
        val waiting = Waiting(lastUpdate(context, packageName) ?: 0, System.currentTimeMillis())
        // written down first: if the app is killed in between, the package is still put back
        prefs(context).edit().putString(packageName, "${waiting.updated} ${waiting.since}").commit()
        val update = DetachList.update(
            context, add = emptyList(), remove = listOf(packageName), source = HistorySource.ONCE
        )
        if (update.result.ok) schedule(context) else prefs(context).edit().remove(packageName).commit()
        return update
    }

    /** Whether the wait is over: updated, removed ([updated] is null then) or it took too long. */
    internal fun isOver(waiting: Waiting, updated: Long?, now: Long): Boolean =
        updated == null || updated != waiting.updated || now - waiting.since !in 0 until TIMEOUT_MS

    /** Detaches the apps whose wait is over and returns them. Root is only used when there are any. */
    @Synchronized
    fun check(context: Context): List<String> {
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val over = prefs.all.mapNotNull { (packageName, value) ->
            val parts = (value as? String).orEmpty().split(' ').mapNotNull { it.toLongOrNull() }
            val waiting = Waiting(parts.getOrElse(0) { 0 }, parts.getOrElse(1) { 0 })
            packageName.takeIf { isOver(waiting, lastUpdate(context, packageName), now) }
        }
        if (over.isEmpty()) return emptyList()
        if (!DetachList.update(context, add = over, source = HistorySource.ONCE).result.ok) return emptyList()
        prefs.edit().apply { over.forEach { remove(it) } }.commit()
        return over
    }

    /** Checks again in a minute or two while anything is waiting. */
    fun schedule(context: Context) {
        if (prefs(context).all.isEmpty()) return
        context.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, UpdateOnceJob::class.java))
                .setMinimumLatency(TimeUnit.MINUTES.toMillis(1))
                .setOverrideDeadline(TimeUnit.MINUTES.toMillis(2))
                .setPersisted(true)
                .build()
        )
    }
}

class UpdateOnceJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            try {
                val context = applicationContext.withAppLanguage()
                val detached = UpdateOnce.check(applicationContext)
                if (detached.isNotEmpty()) AutoDetach.notify(context, detached, context.getString(R.string.once_done))
            } catch (_: Exception) {
            }
            jobFinished(params, false)
            // after jobFinished: scheduling the same id would stop this run
            UpdateOnce.schedule(applicationContext)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** What a long press on a detached app offers. */
@Composable
internal fun DetachedAppDialog(
    app: DetachedApp,
    onUpdateOnce: () -> Unit,
    onOpenInPlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    ScaledAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.once_text))
                if (app.fromElsewhere) Text(stringResource(R.string.once_warning))
            }
        },
        confirmButton = { TextButton(onClick = onUpdateOnce) { Text(stringResource(R.string.once_action)) } },
        dismissButton = {
            TextButton(onClick = onOpenInPlay) { Text(stringResource(R.string.action_open_in_play)) }
        },
    )
}
