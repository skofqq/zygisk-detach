// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

/** Store icons, read once from the installed stores: no third-party logos ship with the app. */
private val storeIcons = HashMap<String, ImageBitmap?>()

/** Logos that ship with the app (Simple Icons glyphs), for stores that aren't installed. */
private val BUILT_IN = mapOf(
    "com.huawei.appmarket" to R.drawable.store_appgallery,
    "com.xiaomi.mipicks" to R.drawable.store_xiaomi,
    "com.xiaomi.market" to R.drawable.store_xiaomi,
    "org.fdroid.fdroid" to R.drawable.store_fdroid,
    "org.fdroid.basic" to R.drawable.store_fdroid,
    "dev.imranr.obtainium" to R.drawable.store_obtainium,
    "dev.imranr.obtainium.fdroid" to R.drawable.store_obtainium,
)

/**
 * The store's own launcher icon when it is installed; otherwise its logo when the app has one, or
 * the first letter of its name in a tonal circle.
 */
@Composable
internal fun StoreIcon(installer: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val icon = remember(installer) {
        synchronized(storeIcons) {
            storeIcons.getOrPut(installer) {
                try {
                    context.packageManager.getApplicationIcon(installer).toBitmap(128, 128).asImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    val builtIn = BUILT_IN[installer]
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier.size(size))
    } else if (builtIn != null) {
        Image(painterResource(builtIn), contentDescription = null, modifier = modifier.size(size).padding(size / 8))
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Text(
                name.firstOrNull()?.uppercase().orEmpty(),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontSize = (size.value * 0.5f).sp,
                maxLines = 1,
            )
        }
    }
}
