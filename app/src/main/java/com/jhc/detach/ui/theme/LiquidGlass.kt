// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.Shader as PlatformShader
import kotlin.math.roundToInt

/*
 * "Liquid glass" surfaces, frosted like the user's reference app Boxy.
 *
 * The page content (the source) is recorded into a GraphicsLayer once per frame. Each glass
 * surface draws that same layer, shifted under itself, through a blur RenderEffect, then a milky
 * fill of its own color and a 1dp rim. Nothing is rendered twice on the CPU: the layer is a
 * display list the RenderThread replays, so the cost is one small offscreen blur per surface.
 *
 * Android 12+ gets the blur. Older versions with the option on get a translucent fill and the
 * rim, without blur; with the option off everything is drawn as before.
 */

/** Real backdrop blur: a blur RenderEffect on a GraphicsLayer needs Android 12. */
val GlassBlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The recorded page content that glass surfaces show through themselves. */
@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Unspecified)
}

/** Provided only when the blur is on; null means plain or translucent surfaces. */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/** A backdrop for this screen, or null when liquid glass is off or not supported. */
@Composable
fun rememberGlassBackdrop(): GlassBackdrop? {
    if (!AppTheme.liquidGlass || !GlassBlurSupported) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** Provides [backdrop] to the glass surfaces in [content]. */
@Composable
fun ProvideGlassBackdrop(backdrop: GlassBackdrop?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop, content = content)
}

/**
 * Marks the content glass shows through. Everything drawn after this modifier (put an opaque
 * background right after it) is recorded into the backdrop. Glass surfaces must not be inside it.
 */
fun Modifier.glassSource(backdrop: GlassBackdrop?): Modifier =
    if (backdrop == null) this
    else this
        .onGloballyPositioned { backdrop.origin = it.positionInWindow() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }

/** How strongly a glass surface frosts the page behind it. */
@Stable
data class GlassStyle(
    val blur: Dp,
    /** How much of the surface color covers the blurred page, in light and dark theme. */
    val tintLight: Float,
    val tintDark: Float,
) {
    companion object {
        /**
         * Floating pills and buttons: milky, nearly opaque glass, so labels always read and the
         * page behind is only a soft hint of colour.
         */
        val Pill = GlassStyle(blur = 32.dp, tintLight = 0.84f, tintDark = 0.93f)

        /** Text fields: a little more body, so typed text never competes with the page. */
        val Field = GlassStyle(blur = 32.dp, tintLight = 0.9f, tintDark = 0.94f)

        /** The area behind the top bar: heavy blur, the page dissolves into colour. */
        val Bar = GlassStyle(blur = 40.dp, tintLight = 0.72f, tintDark = 0.8f)
    }
}

/**
 * A [Surface] made of frosted glass when the option is on: the blurred page shows faintly through
 * a milky fill with a 1dp light rim (Android 12+), a translucent fill on older versions, and a
 * regular surface when the option is off.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = contentColorFor(color),
    shadowElevation: Dp = 0.dp,
    style: GlassStyle = GlassStyle.Pill,
    content: @Composable () -> Unit,
) {
    val glass = AppTheme.liquidGlass
    val backdrop = LocalGlassBackdrop.current
    val dark = color.luminance() < 0.5f
    val fill = when {
        !glass -> color
        backdrop != null -> Color.Transparent
        else -> color.copy(alpha = 0.94f)
    }
    // a soft shadow under light glass; dark glass is set off by its outline instead
    val elevation = if (glass && dark) 0.dp else shadowElevation
    val border = if (!glass) null
    else BorderStroke(
        1.dp,
        if (dark) MaterialTheme.colorScheme.outlineVariant else Color.White.copy(alpha = 0.6f)
    )
    val inner: @Composable () -> Unit = {
        if (backdrop == null) content()
        else Box(
            Modifier.glassBackground(backdrop, color, if (dark) style.tintDark else style.tintLight, style.blur),
            propagateMinConstraints = true
        ) { content() }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = fill,
            contentColor = contentColor,
            shadowElevation = elevation,
            border = border,
            content = inner,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = fill,
            contentColor = contentColor,
            shadowElevation = elevation,
            border = border,
            content = inner,
        )
    }
}

/**
 * Draws the part of [backdrop] under this element, blurred, then [tint] at [tintAlpha] over it.
 * Clipping to the shape is left to the enclosing Surface.
 */
@Composable
fun Modifier.glassBackground(backdrop: GlassBackdrop, tint: Color, tintAlpha: Float, blur: Dp): Modifier {
    val layer = rememberGraphicsLayer()
    val base = MaterialTheme.colorScheme.background
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    return this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawBehind {
            val source = backdrop.origin
            if (origin.isSpecified && source.isSpecified) {
                val radius = blur.toPx()
                // the layer reaches past this element so the blur near its edges averages the real
                // page instead of a stretched edge row; what spills over is clipped off below
                val pad = (radius * 2f).roundToInt()
                layer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                layer.clip = true
                layer.record(IntSize(size.width.roundToInt() + 2 * pad, size.height.roundToInt() + 2 * pad)) {
                    // opaque base: the parts of the page that have nothing drawn
                    drawRect(base)
                    translate(source.x - origin.x + pad, source.y - origin.y + pad) { drawLayer(backdrop.layer) }
                }
                clipRect {
                    translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
                }
            }
            drawRect(tint.copy(alpha = if (origin.isSpecified && source.isSpecified) tintAlpha else 1f))
        }
}

/**
 * Frosted pane behind a top app bar: the page scrolling under the header dissolves into colour.
 * [scrolled] is how much content is under the bar (0..1); with nothing under it the pane is
 * simply the page background.
 */
@Composable
fun GlassTopBar(backdrop: GlassBackdrop?, scrolled: () -> Float, content: @Composable () -> Unit) {
    if (backdrop == null) {
        content()
        return
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val style = GlassStyle.Bar
    Box(
        Modifier.glassBackground(
            backdrop,
            MaterialTheme.colorScheme.background,
            if (dark) style.tintDark else style.tintLight,
            style.blur,
        )
    ) { content() }
}

/** Top app bar colors that let [GlassTopBar] show through, or the defaults without glass. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopAppBarColors(backdrop: GlassBackdrop?): TopAppBarColors =
    if (backdrop == null) TopAppBarDefaults.topAppBarColors()
    else TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent,
        scrolledContainerColor = Color.Transparent,
    )

/** Whether sheets can blur the page behind them: RenderEffect needs Android 12. */
@Composable
private fun sheetBlurAvailable(): Boolean =
    AppTheme.liquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Container color for a ModalBottomSheet: translucent when the page behind it gets blurred
 * (see [SheetBlurBehind]), the regular one otherwise, so text never sits over a sharp page.
 */
@Composable
fun glassSheetContainerColor(): Color {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    return if (sheetBlurAvailable()) base.copy(alpha = 0.8f) else base
}

/**
 * Call inside a ModalBottomSheet's content: blurs the activity's page while the sheet is open.
 * The blur is drawn by the app (RenderEffect on the page view), not by the system compositor,
 * so it needs no cross-window blur support and has no dithering.
 */
@Composable
fun SheetBlurBehind() {
    if (!sheetBlurAvailable() || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val page = LocalContext.current.findActivity()?.findViewById<View>(android.R.id.content) ?: return
    val radius = with(LocalDensity.current) { 24.dp.toPx() }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(300)) }
    val r = progress.value * radius
    DisposableEffect(page) {
        onDispose { page.setRenderEffect(null) }
    }
    SideEffect {
        page.setRenderEffect(
            if (r < 0.5f) null
            else PlatformRenderEffect.createBlurEffect(r, r, PlatformShader.TileMode.CLAMP)
        )
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
