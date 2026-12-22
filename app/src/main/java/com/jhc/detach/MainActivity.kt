// Modified by skofqq in 2026: Material 3 Expressive redesign. Original: j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.jhc.detach.ui.theme.AppTheme
import com.jhc.detach.ui.theme.UiScaled
import com.jhc.detach.ui.theme.ZygiskdetachTheme
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal const val DETACH_BIN = "$MODULE_DIR/detach"

class DetachedApp(
    val packageName: String,
    label: String,
    detached: Boolean = false,
    val installed: Boolean = true,
    val system: Boolean = false,
    /** Installed only in another profile (work, private space): its icon, already badged. */
    val profileIcon: ImageBitmap? = null,
    /** A user app of this profile installed by something other than Play Store (or Aurora, a Play client). */
    val fromElsewhere: Boolean = false,
    /** Name of the store that installed it, when it's a known one other than Play. */
    val storeName: String? = null,
    /** Package of that store, for its icon. */
    val store: String? = null,
    /** APK of an app installed only in another profile, to read its manifest. */
    val apk: String? = null,
) {
    var detached by mutableStateOf(detached)

    /** Changes only when the app's language does. */
    var label by mutableStateOf(label)

    /** Installed in the work profile or private space (possibly in ours too). */
    var otherProfile = false
}

/**
 * App icons, loaded once and shared by the list and the presets. They are decoded in the background
 * by [preload] right after the list loads, so scrolling doesn't decode them on the main thread,
 * and at the size they are drawn at rather than the drawable's own (often 3-4 times larger).
 */
class AppIcons(
    private val packageManager: PackageManager,
    val uninstalled: ImageBitmap,
    /** Edge of the decoded icon, in pixels: the largest size it is drawn at. */
    private val sizePx: Int,
) {
    // filled from a background thread while the list may already read it
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun of(app: DetachedApp): ImageBitmap = app.profileIcon ?: cache.getOrPut(app.packageName) { load(app) }

    /** Decodes every icon not cached yet; call off the main thread. */
    fun preload(apps: List<DetachedApp>) {
        for (app in apps) {
            if (app.profileIcon == null && !cache.containsKey(app.packageName)) cache.putIfAbsent(app.packageName, load(app))
        }
    }

    private fun load(app: DetachedApp): ImageBitmap =
        if (!app.installed) uninstalled
        else try {
            packageManager.getApplicationIcon(app.packageName).toBitmap(sizePx, sizePx).asImageBitmap()
        } catch (_: Exception) {
            uninstalled
        }
}

internal sealed interface LoadState {
    data object Loading : LoadState
    data class Failed(@StringRes val messageRes: Int = 0, val message: String = "") : LoadState
    /** The module's detach binary is missing; [pendingReboot] when it's installed but not active yet. */
    data class NoModule(val pendingReboot: Boolean) : LoadState
    /** The module couldn't read its list; [lastKnown] is what the app last saw in it. */
    data class ListUnreadable(val error: String, val lastKnown: List<String>) : LoadState
    data class Loaded(
        val apps: List<DetachedApp>,
        val module: ModuleStatus,
        /** Detached automatically during this load: new apps from outside Play Store. */
        val autoDetached: List<String> = emptyList(),
        /** Put back on the list during this load after [UpdateOnce]. */
        val detachedAgain: List<String> = emptyList(),
    ) : LoadState
}

internal class ShellResult(val ok: Boolean, val out: String, val err: String)

internal fun runShell(cmd: String): ShellResult {
    val op = Shell.cmd(cmd).exec()
    return ShellResult(op.code == 0, op.out.joinToString("\n"), op.err.joinToString("\n"))
}

internal fun String.splitn() =
    if (isEmpty()) emptyList()
    else this.split('\n')

/**
 * Apps installed only in the work profile (or private space) are invisible to getInstalledPackages,
 * which covers just our own user. Root lists them with their APK paths, and the label and icon are
 * read from the APK itself. The detach list is by package name, so one entry covers every profile.
 */
private fun addOtherProfileApps(
    packageManager: PackageManager,
    userManager: UserManager,
    apps: MutableList<DetachedApp>,
) {
    val byName = apps.associateBy { it.packageName }.toMutableMap()
    for (profile in userManager.userProfiles) {
        if (profile == Process.myUserHandle()) continue
        // UserHandle.hashCode() is the user id
        for (line in runShell("pm list packages -f -3 --user ${profile.hashCode()}").out.splitn()) {
            if (!line.startsWith("package:")) continue
            val apk = line.removePrefix("package:").substringBeforeLast('=')
            val packageName = line.substringAfterLast('=')
            val existing = byName[packageName]
            if (existing != null) {
                existing.otherProfile = true
                continue
            }
            val info = packageManager.getPackageArchiveInfo(apk, 0)?.applicationInfo?.apply {
                sourceDir = apk
                publicSourceDir = apk
            }
            val icon = info?.loadIcon(packageManager) ?: packageManager.defaultActivityIcon
            val app = DetachedApp(
                packageName,
                info?.loadLabel(packageManager)?.toString() ?: packageName,
                profileIcon = packageManager.getUserBadgedIcon(icon, profile).toBitmap().asImageBitmap(),
                apk = apk,
            )
            app.otherProfile = true
            apps += app
            byName[packageName] = app
        }
    }
}

internal fun loadApps(context: Context, packageManager: PackageManager, userManager: UserManager): LoadState {
    if (!Shell.getShell().isRoot) return LoadState.Failed(R.string.error_no_root)
    val module = ModuleStatus.read()
    if (!module.installed) return LoadState.NoModule(pendingReboot = module.updatePending)
    // new apps from outside Play Store, if that option is on; before the list is read below
    val autoDetached = try {
        AutoDetach.run(context)
    } catch (_: Exception) {
        emptyList()
    }

    val detachedAgain = try {
        UpdateOnce.check(context).also { UpdateOnce.schedule(context) }
    } catch (_: Exception) {
        // the job tries again
        emptyList()
    }

    val apps = packageManager.getInstalledPackages(0).mapNotNull {
        it.applicationInfo?.let { info ->
            val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val installer = if (system) null else packageManager.installerOf(it.packageName)
            DetachedApp(
                it.packageName,
                packageManager.getApplicationLabel(info).toString(),
                system = system,
                fromElsewhere = !system && it.packageName != context.packageName &&
                        installer !in AutoDetach.PLAY_BUILDS,
                storeName = installer?.takeIf { it != PLAY_STORE }?.let { AutoDetach.KNOWN_STORES[it] },
                store = installer?.takeIf { it != PLAY_STORE && it in AutoDetach.KNOWN_STORES },
            )
        }
    }.toMutableList()
    addOtherProfileApps(packageManager, userManager, apps)
    val list = runShell("$DETACH_BIN list")
    // a corrupted detach.bin, or the module's CLI failed: the user decides what happens to the list
    if (!list.ok) return LoadState.ListUnreadable(list.err.trim(), DetachList.lastKnown(context))
    val alDetach = list.out.splitn()
    DetachList.noticeOutsideChanges(context, alDetach)
    for (d in alDetach) {
        if (apps.none { it.packageName == d }) {
            apps.add(DetachedApp(d, KNOWN_APP_NAMES[d] ?: d, installed = false))
        }
    }
    apps.forEach { it.detached = alDetach.contains(it.packageName) }
    return LoadState.Loaded(
        apps.sortedBy { it.label.lowercase() }.sortedBy { !it.detached }, module, autoDetached, detachedAgain
    )
}

/** Shapes of a segmented list: large outer corners, small inner corners. */
internal fun segmentShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 6.dp
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == count - 1) outer else inner,
        bottomEnd = if (index == count - 1) outer else inner,
    )
}

// the scrims enableEdgeToEdge() uses by default for 3-button navigation
private val LightScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    companion object {
        init {
            Shell.setDefaultBuilder(Shell.Builder.create().setFlags(Shell.FLAG_MOUNT_MASTER))
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLanguage())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        applyAppLanguage()
        super.onConfigurationChanged(newConfig)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        // ask for root in the background while the splash plays; loadApps() then reuses the shell
        Shell.getShell { }
        AppTheme.init(this)
        PresetStore.init(this)
        SubscriptionStore.init(this)
        Updater.cleanUp(this)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        UpdatePrompt.init(this, version)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val uninstalledIcon = getDrawable(R.mipmap.unistalled_app)!!.toBitmap().asImageBitmap()
        setContent {
            // keep status/navigation bar icons readable when the app theme differs from the system one
            val dark = AppTheme.isDark()
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT
                    ) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark }
                )
            }
            ZygiskdetachTheme(darkTheme = dark) {
                // rows draw them at 40dp, up to 48 with the interface scale at its largest
                val iconPx = with(LocalDensity.current) { 48.dp.roundToPx() }
                val icons = remember { AppIcons(packageManager, uninstalledIcon, iconPx) }
                UiScaled { MainScreen(packageManager, icons, version) }
                // the update window, from the launch check or from settings
                LaunchedEffect(Unit) { UpdatePrompt.checkAtLaunch(version) }
                val offered = Updater.offered
                if (UpdatePrompt.visible && (offered != null || UpdatePrompt.completed != null)) {
                    UpdateDialog(
                        state = Updater.state,
                        offered = offered,
                        completed = UpdatePrompt.completed,
                        currentVersion = version,
                        onInstall = { Updater.downloadAndInstall(this@MainActivity) },
                        onLater = UpdatePrompt::later,
                        onClose = UpdatePrompt::close,
                    )
                }
            }
        }
    }
}
