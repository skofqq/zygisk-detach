// Modified by skofqq in 2026: Material 3 Expressive redesign. Original: j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Default = Typography()

/** Material 3 sizes with heavier titles: a bold page title, semibold card and row titles. */
val Typography = Default.copy(
    headlineLarge = Default.headlineLarge.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = Default.headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleLarge = Default.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = Default.titleMedium.copy(lineHeight = 22.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = Default.bodyLarge.copy(lineHeight = 22.sp, letterSpacing = 0.sp),
    bodyMedium = Default.bodyMedium.copy(letterSpacing = 0.sp),
)
