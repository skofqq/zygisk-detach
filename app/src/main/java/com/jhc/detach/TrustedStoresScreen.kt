// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.pm.ApplicationInfo
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

private class Store(val installer: String, val name: String)

/**
 * Stores whose apps are not detached automatically, as a page of its own. Rows look like the app
 * rows of the main list: logo on the left, switch on the right. Changes are saved right away.
 */
@Composable
fun TrustedStoresScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // stores and other installers on this device first, then the other popular stores
    val (onDevice, others) = remember {
        val pm = context.packageManager
        val found = pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .mapNotNull { pm.installerOf(it.packageName) }
            .filter { it != context.packageName }
            .toSet() +
            // stores that are installed but haven't installed anything yet
            AutoDetach.KNOWN_STORES.keys.filter {
                try {
                    pm.getApplicationInfo(it, 0)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        fun stores(packages: Collection<String>) = packages
            .map { Store(it, AutoDetach.storeName(context, it)) }
            .distinctBy { it.name }
            .sortedWith(compareBy({ it.installer != PLAY_STORE }, { it.name.lowercase() }))
        val here = stores(found + PLAY_STORE)
        val hereNames = here.map { it.name }.toSet()
        here to stores(AutoDetach.KNOWN_STORES.keys - found - PLAY_STORE).filter { it.name !in hereNames }
    }
    var trusted by remember { mutableStateOf(AutoDetach.trusted(context)) }
    val onToggle: (Store, Boolean) -> Unit = { store, on ->
        // every package of a store that has several (Obtainium, Aurora) goes together
        val packages = AutoDetach.KNOWN_STORES.filterValues { it == store.name }.keys + store.installer
        trusted = if (on) trusted + packages else trusted - packages
        AutoDetach.setTrusted(context, trusted)
    }
    PinnedPage(
        title = stringResource(R.string.trusted_stores),
        subtitle = stringResource(R.string.trusted_stores_summary),
        onBack = onBack,
    ) {
        storeCard(R.string.trusted_stores_on_device, onDevice, trusted, onToggle)
        storeCard(R.string.trusted_stores_other, others, trusted, onToggle)
    }
}

private fun LazyListScope.storeCard(
    @StringRes title: Int,
    stores: List<Store>,
    trusted: Set<String>,
    onToggle: (Store, Boolean) -> Unit,
) {
    if (stores.isEmpty()) return
    item(key = title) {
        SectionCard(stringResource(title)) {
            stores.forEachIndexed { index, store ->
                val checked = store.installer in trusted
                SettingsRow(
                    title = store.name,
                    summary = store.installer,
                    leading = {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            StoreIcon(store.installer, store.name, 36.dp)
                        }
                    },
                    onClick = { onToggle(store, !checked) },
                    checked = checked,
                    divider = index < stores.lastIndex,
                )
            }
        }
    }
}
