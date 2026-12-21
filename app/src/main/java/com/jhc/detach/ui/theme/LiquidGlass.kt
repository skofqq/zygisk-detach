// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.Shader as PlatformShader
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * "Liquid glass" surfaces.
 *
 * The page content (the source) is recorded into a GraphicsLayer once per frame. Each glass
 * surface draws that same layer, shifted under itself, through a RenderEffect: a Gaussian blur
 * followed by an AGSL shader that bends the picture near the edges like a thick lens, tints it,
 * and adds a thin light rim. Nothing is rendered twice on the CPU: the layer is a display list the
 * RenderThread replays, so the cost is one small offscreen blur per surface.
 *
 * Android 13+ (AGSL) gets the full effect. Older versions, and the effect switched off, keep plain
 * surfaces; with the option on but no AGSL they become slightly translucent, without blur.
 */

/** Full effect is available: RuntimeShader in a RenderEffect needs Android 13. */
val GlassBlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** The recorded page content that glass surfaces show through themselves. */
@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Unspecified)
}

/** Provided only when the full effect is on; null means plain or translucent surfaces. */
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

/** How a glass surface bends and lights the backdrop. */
@Stable
data class GlassStyle(
    val blur: Dp = 3.dp,
    /**
     * How far beyond the rim the picture is taken from at the very edge: what is just outside
     * the glass shows up squeezed into its rim, the way a thick lens bends light around.
     */
    val refraction: Dp = 18.dp,
    /** Width of the band along the edge that bends; the middle stays flat and undistorted. */
    val refractionBand: Dp = 14.dp,
    /** Opacity of the light rim, 0 for none. */
    val highlight: Float = 0.55f,
    /** How much of the surface color covers the blurred backdrop. */
    val tintAlpha: Float = 0.5f,
) {
    companion object {
        /** Floating pills and buttons. */
        val Pill = GlassStyle()

        /** Text fields: more tint and a gentler lens, so typed text never competes with the page. */
        val Field = GlassStyle(refraction = 12.dp, refractionBand = 12.dp, tintAlpha = 0.72f)

        /** Edge-to-edge bars: a plain frosted pane, no lens and no rim. */
        val Bar = GlassStyle(blur = 20.dp, refraction = 0.dp, highlight = 0f, tintAlpha = 0.72f)
    }
}

/**
 * A [Surface] made of liquid glass when the option is on: blurred, bent backdrop on Android 13+,
 * a translucent fill on older versions, and a regular surface when the option is off.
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
    val backdrop = LocalGlassBackdrop.current
    val translucent = backdrop == null && AppTheme.liquidGlass
    val fill = when {
        backdrop != null -> Color.Transparent
        translucent -> color.copy(alpha = 0.9f)
        else -> color
    }
    // a shadow would show through a translucent fill as a grey smudge
    val elevation = if (translucent) 0.dp else shadowElevation
    val border = if (translucent) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    else null
    val inner: @Composable () -> Unit = {
        if (backdrop == null) content()
        else Box(
            Modifier.glassBackground(backdrop, shape, color, style),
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

/** Draws [backdrop] through the glass effect behind this element. */
@Composable
fun Modifier.glassBackground(
    backdrop: GlassBackdrop,
    shape: Shape,
    tint: Color,
    style: GlassStyle,
): Modifier {
    val layer = rememberGraphicsLayer()
    val effect = remember { GlassEffect() }
    val light = tint.luminance() > 0.5f
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    return this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawBehind {
            val source = backdrop.origin
            if (!origin.isSpecified || !source.isSpecified || !GlassBlurSupported) {
                drawRect(tint)
                return@drawBehind
            }
            // the layer reaches past the surface on every side: the lens samples outside the rim,
            // and the blur gets real neighbours instead of clamped edges
            val pad = ceil(style.refraction.toPx() + style.blur.toPx() * 3f).toInt()
            layer.renderEffect = effect.get(size, pad, shape, layoutDirection, this, tint, light, style)
            layer.topLeft = IntOffset(-pad, -pad)
            layer.record(IntSize(size.width.roundToInt() + 2 * pad, size.height.roundToInt() + 2 * pad)) {
                // opaque base: the parts of the backdrop that have nothing drawn
                drawRect(tint.copy(alpha = 1f))
                translate(source.x - origin.x + pad, source.y - origin.y + pad) { drawLayer(backdrop.layer) }
            }
            drawLayer(layer)
        }
}

/** Builds the RenderEffect for one surface and keeps it while nothing it depends on changes. */
private class GlassEffect {
    private var key: Any? = null
    private var cached: androidx.compose.ui.graphics.RenderEffect? = null

    fun get(
        size: Size,
        pad: Int,
        shape: Shape,
        layoutDirection: LayoutDirection,
        density: Density,
        tint: Color,
        light: Boolean,
        style: GlassStyle,
    ): androidx.compose.ui.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val outline = shape.createOutline(size, layoutDirection, density)
        val radius = when (outline) {
            is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
            else -> 0f
        }
        val newKey = listOf(size, pad, radius, tint, light, style, density.density)
        if (newKey != key) {
            key = newKey
            cached = with(density) {
                create(size, pad, radius, tint, light, style)
            }
        }
        return cached
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun Density.create(
        size: Size,
        pad: Int,
        radius: Float,
        tint: Color,
        light: Boolean,
        style: GlassStyle,
    ): androidx.compose.ui.graphics.RenderEffect {
        val blurPx = style.blur.toPx()
        val blur = PlatformRenderEffect.createBlurEffect(blurPx, blurPx, PlatformShader.TileMode.CLAMP)
        val shader = RuntimeShader(GLASS_SHADER).apply {
            setFloatUniform("size", size.width, size.height)
            setFloatUniform("pad", pad.toFloat())
            setFloatUniform("radius", radius.coerceAtMost(minOf(size.width, size.height) / 2f))
            setFloatUniform("refraction", style.refraction.toPx())
            setFloatUniform("band", style.refractionBand.toPx())
            setFloatUniform("rimWidth", 1.5.dp.toPx())
            setFloatUniform("highlight", style.highlight * if (light) 1f else 0.6f)
            // dark glass needs a bit more body to keep light text behind it from showing through
            val alpha = if (light) style.tintAlpha else (style.tintAlpha + 0.1f).coerceAtMost(1f)
            setFloatUniform("tint", tint.red, tint.green, tint.blue, alpha)
        }
        val glass = PlatformRenderEffect.createRuntimeShaderEffect(shader, "content")
        return PlatformRenderEffect.createChainEffect(glass, blur).asComposeRenderEffect()
    }
}

/**
 * Rounded-rect lens. The middle is flat; along the rim the picture is sampled from further out,
 * so what lies just past the edge shows up squeezed into the rim, then tinted with the surface color, and a thin rim catches light from the top left and,
 * weaker, from the bottom right. Outside the shape it is transparent, antialiased.
 */
private const val GLASS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float pad;
uniform float radius;
uniform float refraction;
uniform float band;
uniform float rimWidth;
uniform float highlight;
uniform float4 tint;

half4 main(float2 layerPos) {
    // layer coordinates include the padding around the surface
    float2 p = layerPos - pad;
    float2 halfSize = size * 0.5;
    float2 c = p - halfSize;
    float2 q = abs(c) - (halfSize - radius);
    float dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    float inside = -dist;
    float alpha = clamp(inside + 0.5, 0.0, 1.0);
    if (alpha <= 0.0) return half4(0.0);

    float2 n;
    if (q.x > 0.0 && q.y > 0.0) n = normalize(q);
    else if (q.x > q.y) n = float2(1.0, 0.0);
    else n = float2(0.0, 1.0);
    n *= sign(c + 0.0001);

    // lens profile: flat in the middle, then a circular rim that bends faster toward the edge
    float t = clamp(1.0 - inside / max(band, 1.0), 0.0, 1.0);
    float bend = (1.0 - sqrt(max(1.0 - t * t, 0.0))) * refraction;
    float2 sp = layerPos + n * bend;
    // dispersion toward the rim, as thick glass does
    float2 fringe = n * bend * 0.06;
    half4 col = content.eval(sp);
    col.r = content.eval(sp + fringe).r;
    col.b = content.eval(sp - fringe).b;

    col.rgb = mix(col.rgb, half3(tint.rgb), half(tint.a));

    float rim = smoothstep(rimWidth, 0.0, inside);
    float lit = max(dot(n, normalize(float2(-0.6, -0.8))), 0.0);
    float back = max(dot(n, normalize(float2(0.6, 0.8))), 0.0) * 0.45;
    float glow = rim * (0.25 + 0.75 * max(lit, back)) * highlight;
    // a soft sheen over the top of the lens
    glow += t * t * lit * highlight * 0.18;
    col.rgb = mix(col.rgb, half3(1.0), half(clamp(glow, 0.0, 1.0)));
    col.a = 1.0;
    return col * half(alpha);
}
"""

/**
 * Frosted pane behind a top app bar. [scrolled] is how much content is under the bar (0..1): the
 * pane goes from the page background to the scrolled bar color, with a hairline at the bottom.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GlassTopBar(backdrop: GlassBackdrop?, scrolled: () -> Float, content: @Composable () -> Unit) {
    if (backdrop == null) {
        content()
        return
    }
    val under = scrolled() > 0.01f
    val tint by animateColorAsState(
        if (under) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "glass-bar",
    )
    val hairline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (under) 0.6f else 0f)
    Box(
        Modifier
            .glassBackground(backdrop, RectangleShape, tint, GlassStyle.Bar)
            .drawWithContent {
                drawContent()
                val y = size.height - 0.5.dp.toPx()
                drawLine(hairline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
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
