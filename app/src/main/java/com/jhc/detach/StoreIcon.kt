// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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

/**
 * The store's own launcher icon when it is installed; otherwise the first letter of its name in a
 * tonal circle (a store that isn't on the device has no icon to borrow).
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
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier.size(size))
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
