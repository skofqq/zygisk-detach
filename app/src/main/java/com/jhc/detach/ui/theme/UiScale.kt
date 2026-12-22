// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit

/** [base] with everything measured in dp and sp drawn [factor] times larger; the system font size still applies. */
private class ScaledDensity(private val base: Density, factor: Float) : Density {
    override val density = base.density * factor
    override val fontScale get() = base.fontScale
    override fun TextUnit.toDp(): Dp = with(base) { this@toDp.toDp() }
    override fun Dp.toSp(): TextUnit = with(base) { this@toSp.toSp() }
}

/**
 * Applies the interface scale from settings to [content]. Dialogs, menus and sheets are windows of
 * their own and start over from the system's density, so their content needs it once more.
 */
@Composable
fun UiScaled(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val percent = AppTheme.uiScale
    val density = remember(base, percent) { if (percent == 100) base else ScaledDensity(base, percent / 100f) }
    CompositionLocalProvider(LocalDensity provides density, content = content)
}
