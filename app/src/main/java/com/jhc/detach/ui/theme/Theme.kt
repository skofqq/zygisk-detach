// Modified by skofqq in 2026: Material 3 Expressive redesign. Original: j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Built-in palette (Material You colors off): neutral greys with a clear blue accent
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0969DA),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E7FB),
    onPrimaryContainer = Color(0xFF0A3069),
    inversePrimary = Color(0xFFB2C5FF),
    secondary = Color(0xFF595F72),
    onSecondary = Color(0xFFF9F8FF),
    secondaryContainer = Color(0xFFDFE7F7),
    onSecondaryContainer = Color(0xFF0B4A9E),
    tertiary = Color(0xFF6B567F),
    onTertiary = Color(0xFFFFF6FF),
    tertiaryContainer = Color(0xFFE8CDFD),
    onTertiaryContainer = Color(0xFF56426A),
    background = Color(0xFFF1F0F7),
    onBackground = Color(0xFF0D1117),
    surface = Color(0xFFF1F0F7),
    onSurface = Color(0xFF0D1117),
    surfaceVariant = Color(0xFFE1E2ED),
    onSurfaceVariant = Color(0xFF57606A),
    surfaceTint = Color(0xFF0969DA),
    inverseSurface = Color(0xFF0D0E12),
    inverseOnSurface = Color(0xFF9D9CA2),
    error = Color(0xFFA83836),
    onError = Color(0xFFFFF7F6),
    errorContainer = Color(0xFFFA746F),
    onErrorContainer = Color(0xFF6E0A12),
    outline = Color(0xFF797A84),
    outlineVariant = Color(0xFFB0B1BC),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFAF8FE),
    surfaceContainer = Color(0xFFFEFBFF),
    surfaceContainerHigh = Color(0xFFFEFBFF),
    surfaceContainerHighest = Color(0xFFF0F0FA),
    surfaceContainerLow = Color(0xFFF1F0F7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD9D9E4),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF58A6FF),
    onPrimary = Color(0xFF04244D),
    primaryContainer = Color(0xFF153A66),
    onPrimaryContainer = Color(0xFFD3E6FF),
    inversePrimary = Color(0xFF0B57D0),
    secondary = Color(0xFFC0C6DD),
    onSecondary = Color(0xFF3A4052),
    secondaryContainer = Color(0xFF1B2C44),
    onSecondaryContainer = Color(0xFF9CCAFF),
    tertiary = Color(0xFFF2DEFF),
    onTertiary = Color(0xFF5F4B73),
    tertiaryContainer = Color(0xFFE8CDFD),
    onTertiaryContainer = Color(0xFF56426A),
    background = Color(0xFF0A0C0F),
    onBackground = Color(0xFFF5F7FA),
    surface = Color(0xFF0A0C0F),
    onSurface = Color(0xFFF5F7FA),
    surfaceVariant = Color(0xFF23262E),
    onSurfaceVariant = Color(0xFFB4BCC8),
    surfaceTint = Color(0xFF58A6FF),
    inverseSurface = Color(0xFFFAF8FE),
    inverseOnSurface = Color(0xFF545559),
    error = Color(0xFFFA746F),
    onError = Color(0xFF490006),
    errorContainer = Color(0xFF871F21),
    onErrorContainer = Color(0xFFFF9993),
    outline = Color(0xFF73757F),
    outlineVariant = Color(0xFF454850),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2A2C34),
    surfaceContainer = Color(0xFF1C1F26),
    surfaceContainerHigh = Color(0xFF1C1F26),
    surfaceContainerHighest = Color(0xFF252930),
    surfaceContainerLow = Color(0xFF12151A),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceDim = Color(0xFF0D0E12),
)

/**
 * The wallpaper scheme with its surfaces rearranged the way the pages use them: a tinted page
 * (background), cards that stand out on it (surfaceContainer) and tiles inside the cards
 * (surfaceContainerHighest). The built-in palettes above are laid out like this already.
 */
private fun ColorScheme.asCards(dark: Boolean): ColorScheme {
    val page = surfaceContainer
    val card = if (dark) surfaceContainerHigh else surfaceContainerLowest
    return copy(
        background = page,
        surface = page,
        surfaceContainerLow = page,
        surfaceContainer = card,
        surfaceContainerHigh = card,
    )
}

/** Colors of a state: works, needs attention. */
object StatusColors {
    val good @Composable get() = if (AppTheme.isDark()) Color(0xFF3FB950) else Color(0xFF1F883D)
    val warning @Composable get() = if (AppTheme.isDark()) Color(0xFFD29922) else Color(0xFF9A6700)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZygiskdetachTheme(
    darkTheme: Boolean = AppTheme.isDark(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = AppTheme.dynamicColor,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && AppTheme.supportsDynamicColor -> {
            val context = LocalContext.current
            (if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).asCards(darkTheme)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    // System bar icon colors follow darkTheme via enableEdgeToEdge() in MainActivity.
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = content
    )
}
