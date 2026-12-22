// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlin.concurrent.thread

internal const val PLAY_STORE = "com.android.vending"

/** The app store (or other app) that installed [packageName], null when unknown or preinstalled. */
internal fun PackageManager.installerOf(packageName: String): String? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) getInstallSourceInfo(packageName).installingPackageName
    else @Suppress("DEPRECATION") getInstallerPackageName(packageName)
} catch (_: Exception) {
    null
}

/**
 * Detaches newly installed apps that didn't come from Play Store, such as patched builds from
 * ReVanced or Morphe, or apps from RuStore, so Play Store doesn't offer to replace them. Android 8+
 * doesn't deliver "package added" to apps in the background, so a periodic job (and every app start)
 * compares the installed apps with the ones already seen.
 */
object AutoDetach {
    private const val PREFS = "auto_detach"
    private const val JOB_ID = 4201
    private const val CHANNEL = "auto_detach"
    private const val NOTIFICATION_ID = 4201

    /** Popular app stores by installer package, with the names people know them by. */
    val KNOWN_STORES: Map<String, String> = linkedMapOf(
        PLAY_STORE to "Google Play",
        "com.aurora.store" to "Aurora Store",
        "com.aurora.store.nightly" to "Aurora Store Nightly",
        "ru.vk.store" to "RuStore",
        "com.sec.android.app.samsungapps" to "Galaxy Store",
        "com.huawei.appmarket" to "AppGallery",
        "com.xiaomi.mipicks" to "GetApps",
        "com.xiaomi.market" to "Xiaomi Market",
        "com.heytap.market" to "App Market (OPPO)",
        "com.oppo.market" to "App Market (OPPO)",
        "com.bbk.appstore" to "V-Appstore (vivo)",
        "com.amazon.venezia" to "Amazon Appstore",
        "com.uptodown" to "Uptodown",
        "com.apkpure.aegon" to "APKPure",
        "com.sec.android.app.samsungapps.beta" to "Galaxy Store Beta",
        "org.fdroid.fdroid" to "F-Droid",
        "org.fdroid.basic" to "F-Droid Basic",
        "com.looker.droidify" to "Droid-ify",
        "com.machiav3lli.fdroid" to "Neo Store",
        "app.accrescent.client" to "Accrescent",
        "dev.imranr.obtainium" to "Obtainium",
        "dev.imranr.obtainium.fdroid" to "Obtainium",
    )

    /**
     * Installers whose apps are left alone by default: the official stores. Their builds are the
     * same ones Play has, or are signed differently so Play can't replace them anyway. Apps from
     * Obtainium, APK sites, a file manager, ReVanced or Morphe Manager, or adb count as "not from Play"
     * and get detached: those are usually patched builds.
     */
    val DEFAULT_TRUSTED = setOf(
        PLAY_STORE, "com.aurora.store", "com.aurora.store.nightly", "ru.vk.store",
        "com.sec.android.app.samsungapps", "com.sec.android.app.samsungapps.beta", "com.huawei.appmarket",
        "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market", "com.oppo.market", "com.bbk.appstore",
        "com.amazon.venezia", "org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify",
        "com.machiav3lli.fdroid", "app.accrescent.client",
    )

    /** Installers that put the very builds from Play on the device: Play Store and its clients. */
    val PLAY_BUILDS = setOf(PLAY_STORE, "com.aurora.store", "com.aurora.store.nightly")

    /** The store's name for a known store, otherwise the installing app's label. */
    fun storeName(context: Context, installer: String): String =
        KNOWN_STORES[installer] ?: context.appLabel(installer)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)

    fun trusted(context: Context): Set<String> =
        prefs(context).getStringSet("trusted", null) ?: DEFAULT_TRUSTED

    fun setTrusted(context: Context, installers: Set<String>) {
        prefs(context).edit().putStringSet("trusted", installers).apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val pm = context.packageManager
        prefs(context).edit()
            .putBoolean("enabled", enabled)
            // only apps installed from now on: the ones already here stay as they are
            .putStringSet("seen", if (enabled) userApps(pm).keys else null)
            .putInt("seen_format", 2)
            .apply()
        if (enabled) schedule(context) else cancel(context)
    }

    /**
     * User apps of this profile with their installers, keyed by "package:first install time", so an
     * app removed and installed again between two checks still counts as new.
     */
    private fun userApps(pm: PackageManager): Map<String, String?> =
        pm.getInstalledPackages(0)
            .filter { (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM == 0 }
            .associate { "${it.packageName}:${it.firstInstallTime}" to pm.installerOf(it.packageName) }

    /** Whether an app of this profile counts as "not from Play" (system apps never do). */
    fun isFromElsewhere(installer: String?, trusted: Set<String>) = installer !in trusted

    /**
     * Detaches the apps installed since the last run that came from elsewhere. Returns the packages
     * it detached. Root is only asked for when there is something to detach.
     */
    @Synchronized
    fun run(context: Context): List<String> {
        if (!enabled(context)) return emptyList()
        val prefs = prefs(context)
        val apps = userApps(context.packageManager)
        // the first version kept bare package names: take everything installed now as seen
        val seen = if (prefs.getInt("seen_format", 1) < 2) apps.keys else prefs.getStringSet("seen", null).orEmpty()
        val trusted = trusted(context)
        val fresh = apps.filterKeys { it !in seen && it.substringBefore(':') != context.packageName }
            .filterValues { isFromElsewhere(it, trusted) }.keys
        var detached = emptyList<String>()
        var pending = emptySet<String>()
        if (fresh.isNotEmpty()) {
            val current = DetachList.read()
            if (current == null) {
                // module not there right now: try again next time
                pending = fresh
            } else {
                val toAdd = fresh.map { it.substringBefore(':') }.toSet() - current.toSet()
                if (toAdd.isNotEmpty()) {
                    val result = DetachList.update(context, add = toAdd, source = HistorySource.AUTO).result
                    // the module's CLI restarts Play Store itself, so it picks up the new list
                    if (result.ok) detached = toAdd.toList() else pending = fresh
                }
            }
        }
        prefs.edit().putStringSet("seen", apps.keys - pending).putInt("seen_format", 2).apply()
        return detached
    }

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, AutoDetachJob::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
        )
    }

    private fun cancel(context: Context) {
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    /** [title] replaces the one about new apps. */
    fun notify(context: Context, packages: List<String>, title: String? = null) {
        if (packages.isEmpty()) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL, context.getString(R.string.auto_detach_channel), NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val names = packages.map { context.appLabel(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_apps)
            .setContentTitle(
                title ?: context.resources.getQuantityString(R.plurals.auto_detach_notification, names.size, names.size)
            )
            .setContentText(names.joinToString(", "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(names.joinToString(", ")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // notifications permission withdrawn
        }
    }
}

/** The periodic check; runs off the main thread and finishes as soon as the check is done. */
class AutoDetachJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            try {
                AutoDetach.notify(applicationContext.withAppLanguage(), AutoDetach.run(applicationContext))
            } catch (_: Exception) {
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
