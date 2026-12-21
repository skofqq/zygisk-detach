// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.pm.ApplicationInfo
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private class Store(val installer: String, val name: String)

/**
 * Stores whose apps are not detached automatically, as a page of its own. Rows look like the app
 * rows of the main list: logo on the left, switch on the right. Changes are saved right away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.trusted_stores)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            storeGroup(R.string.trusted_stores_on_device, onDevice, trusted, onToggle)
            storeGroup(R.string.trusted_stores_other, others, trusted, onToggle)
        }
    }
}

private fun LazyListScope.storeGroup(
    @StringRes title: Int,
    stores: List<Store>,
    trusted: Set<String>,
    onToggle: (Store, Boolean) -> Unit,
) {
    if (stores.isEmpty()) return
    item(key = "title-$title") {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp)
        )
    }
    itemsIndexed(stores, key = { _, it -> it.installer }) { index, store ->
        StoreRow(store, store.installer in trusted, segmentShape(index, stores.size)) { onToggle(store, it) }
    }
}

/** Same look as an app row of the main list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StoreRow(
    store: Store,
    checked: Boolean,
    shape: androidx.compose.foundation.shape.RoundedCornerShape,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        shape = shape,
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onToggle)
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                val iconShape = if (checked) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Circle.toShape()
                val rotation by animateFloatAsState(
                    if (checked) 40f else 0f,
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .graphicsLayer { rotationZ = rotation }
                        .clip(iconShape)
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                ) {
                    StoreIcon(store.installer, store.name, 36.dp, Modifier.graphicsLayer { rotationZ = -rotation })
                }
            },
            headlineContent = {
                Text(
                    store.name,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            supportingContent = {
                Text(store.installer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    thumbContent = if (checked) {
                        {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize))
                        }
                    } else null
                )
            }
        )
    }
}
