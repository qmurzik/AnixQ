package ru.qmods.anixq.tv.ui.glass

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.ui.TvAppearance
import kotlin.math.min

/** TV chips often decode UHD video in a separate SurfaceView. Never sample that view. */
internal enum class TvOpticalTier { STATIC, BLUR, LENS }

internal fun tvOpticalTier(api: Int, economy: Boolean, weak: Boolean, powerSave: Boolean, thermalLimited: Boolean): TvOpticalTier {
    if (api < 31 || economy || weak || powerSave || thermalLimited) return TvOpticalTier.STATIC
    return if (api >= 33) TvOpticalTier.LENS else TvOpticalTier.BLUR
}

/** Limit effect textures, not screen layout. One small pane is cheaper than an extra UHD render target. */
private const val MAX_OPTICAL_PANE_PIXELS = 1_250_000f

@Stable
private class TvGlassScene(val layer: GraphicsLayer, val view: View, val tier: TvOpticalTier, val full: Boolean) {
    var origin by mutableStateOf(Offset.Unspecified)
}

private val LocalTvGlassScene = staticCompositionLocalOf<TvGlassScene?> { null }

/** Subscribe once per artwork backdrop, never per visible card or button. */
@Composable
private fun rememberTvOpticalTier(active: Boolean): Pair<TvOpticalTier, Boolean> {
    val context = LocalContext.current.applicationContext
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    val quality by TvAppearance.glassQuality.collectAsState()
    val eligible = active && Build.VERSION.SDK_INT >= 31 &&
        quality != TvAppearance.GlassQuality.ECONOMY && !Store.weakDevice
    var powerSave by remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    var thermalLimited by remember(power) {
        mutableStateOf(if (Build.VERSION.SDK_INT >= 29) TvThermalBudget29.limited(power) else false)
    }
    DisposableEffect(context, power, eligible) {
        if (!eligible || power == null) {
            onDispose { }
        } else {
            // Even explicitly selected full optics yield to low power or overheating.
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    powerSave = power.isPowerSaveMode
                }
            }
            val registered = try {
                ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED)
                true
            } catch (_: RuntimeException) { false }
            powerSave = power.isPowerSaveMode
            val stopThermal = if (Build.VERSION.SDK_INT >= 29) {
                TvThermalBudget29.observe(power) { thermalLimited = it }
            } else null
            onDispose {
                if (registered) runCatching { context.unregisterReceiver(receiver) }
                stopThermal?.invoke()
            }
        }
    }
    val full = quality == TvAppearance.GlassQuality.FULL
    return (if (eligible) tvOpticalTier(Build.VERSION.SDK_INT, false, Store.weakDevice, powerSave, thermalLimited)
        else TvOpticalTier.STATIC) to full
}

@RequiresApi(29)
private object TvThermalBudget29 {
    fun limited(power: PowerManager?) = try {
        power != null && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    } catch (_: RuntimeException) { false }

    fun observe(power: PowerManager, set: (Boolean) -> Unit): (() -> Unit)? {
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            set(status >= PowerManager.THERMAL_STATUS_MODERATE)
        }
        set(limited(power))
        return try {
            power.addThermalStatusListener(listener)
            val stop: () -> Unit = { runCatching { power.removeThermalStatusListener(listener) }; Unit }
            stop
        } catch (_: RuntimeException) { null }
    }
}

/**
 * Record artwork once, then draw it and the foreground separately. There is no
 * recursive feedback into the source layer and no CPU screenshot/readback.
 * The caller must give the box a definite size and keep video/AndroidViews OUT
 * of the content slot (set active=false whenever such a source would be involved).
 */
@Composable
internal fun TvGlassBackdrop(
    modifier: Modifier = Modifier.fillMaxSize(),
    active: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val (tier, full) = rememberTvOpticalTier(active)
    val layer = if (tier != TvOpticalTier.STATIC) rememberGraphicsLayer() else null
    val view = LocalView.current
    val scene = remember(layer, view, tier, full) { layer?.let { TvGlassScene(it, view, tier, full) } }
    Box(modifier) {
        val source = if (scene != null) Modifier.onGloballyPositioned {
            scene.origin = it.positionInRoot()
        }.drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                try {
                    scene.layer.record { this@drawWithContent.drawContent() }
                    drawLayer(scene.layer)
                } catch (_: RuntimeException) {
                    // Incompatible vendor drawing backend: continue to show artwork.
                    drawContent()
                }
            } else drawContent()
        } else Modifier
        // Both children stay in the same composition slots in every quality mode.
        Box(Modifier.matchParentSize().then(source)) {
            CompositionLocalProvider(LocalTvGlassScene provides null) { content() }
        }
        CompositionLocalProvider(LocalTvGlassScene provides scene) { overlay() }
    }
}

private val QuietGlass = Color(0xFF142039)
private val DeepGlass = Color(0xFF0D172C)
// Neutral smoke preserves the artwork's colour rather than tinting every lens navy.
private val ClearGlass = Color(0xFF15171B)

internal data class TvGlassOpacity(val edge: Float, val center: Float)

/** Keep a dark reading zone under white text, while the actual rim stays translucent. */
internal fun tvGlassFallbackOpacity(clear: Boolean, strong: Boolean, readable: Boolean = false, chrome: Boolean = false): TvGlassOpacity = when {
    !clear -> if (strong) TvGlassOpacity(.96f, .97f) else TvGlassOpacity(.84f, .86f)
    strong -> TvGlassOpacity(.38f, .74f)
    // Browsing labels have an editorial backdrop or local shadow; do not make
    // the whole pane a dark video-control safety scrim.
    chrome && readable -> TvGlassOpacity(.075f, .42f)
    chrome -> TvGlassOpacity(.065f, .18f)
    readable -> TvGlassOpacity(.10f, .64f)
    else -> TvGlassOpacity(.10f, .24f)
}

/** A real lens can shade bright patches from the shader; a blur-only device cannot. */
internal fun tvGlassVeilOpacity(clear: Boolean, strong: Boolean, adaptive: Boolean, readable: Boolean = false, chrome: Boolean = false): TvGlassOpacity = when {
    !clear -> if (strong) TvGlassOpacity(.76f, .76f) else TvGlassOpacity(.62f, .62f)
    adaptive && strong -> TvGlassOpacity(.11f, .36f)
    strong -> TvGlassOpacity(.32f, .74f)
    adaptive && chrome && readable -> TvGlassOpacity(.025f, .12f)
    adaptive && chrome -> TvGlassOpacity(.018f, .075f)
    chrome -> tvGlassFallbackOpacity(true, false, readable, chrome = true)
    adaptive && readable -> TvGlassOpacity(.035f, .18f)
    adaptive -> TvGlassOpacity(.025f, .10f)
    readable -> TvGlassOpacity(.10f, .64f)
    else -> TvGlassOpacity(.10f, .24f)
}


/**
 * The foreground stays razor sharp: labels, icons and focus hit targets never
 * enter the scratch texture. Use optical=false for media UI / separate windows;
 * they receive a deliberate contrast-safe material without pretending to refract
 * the independently decoded video surface. clear=true is genuinely translucent:
 * leave strong=false for controls and use strong=true for reading drawers.
 * readable=true adds only a narrow central contrast scrim, useful for a white
 * glyph over unpredictable bright video. On artwork use a local text scrim if
 * needed, rather than drowning the whole glass surface in a dark overlay.
 * focused=true changes reflection/rim only during a short focus transition.
 * chrome defaults to optical: browsing controls get the same refined reflection
 * whether the renderer is GPU or Economy. Nested non-sampling controls can set
 * chrome=true explicitly. The existing external video player remains unchanged.
 *
 * Drawn inside a focusable ancestor, this is strictly visual, not a focus owner.
 */
@Composable
internal fun TvGlassMaterial(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    optical: Boolean = true,
    strong: Boolean = false,
    clear: Boolean = false,
    readable: Boolean = false,
    focused: Boolean = false,
    chrome: Boolean = optical,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val shape = RoundedCornerShape(radius)
    val scene = LocalTvGlassScene.current
    val view = LocalView.current
    val live = optical && scene != null && scene.view === view &&
        scene.tier != TvOpticalTier.STATIC && Build.VERSION.SDK_INT >= 31
    val reflection = if (clear) {
        val motion by TvAppearance.motion.collectAsState()
        val target = if (focused) 1f else 0f
        if (Store.weakDevice || motion == TvAppearance.Motion.OFF) target
        else animateFloatAsState(target, tween(160), label = "tv-glass-reflection").value
    } else 0f
    val rim = remember(strong, clear, chrome, reflection) {
        if (clear && chrome && !strong) Brush.linearGradient(listOf(
            Color.White.copy(alpha = .35f + .16f * reflection),
            Color.White.copy(alpha = .065f + .035f * reflection),
            Color(0xFFE8EDF4).copy(alpha = .15f + .08f * reflection),
        )) else if (clear) Brush.linearGradient(listOf(
            Color.White.copy(alpha = if (strong) .64f else .43f + .20f * reflection),
            Color.White.copy(alpha = if (strong) .10f else .075f + .035f * reflection),
            Color(0xFFE8EDF4).copy(alpha = if (strong) .29f else .19f + .08f * reflection),
        )) else Brush.linearGradient(listOf(
            Color(0xFFE7F2FF).copy(alpha = if (strong) .56f else .43f),
            Color.White.copy(alpha = .09f),
            Color(0xFFB6D1FF).copy(alpha = .24f),
        ))
    }
    val glint = remember(strong, reflection, chrome) { clearHighlightBrush(strong, reflection, chrome) }
    Box(modifier.clip(shape).border(if (clear) 0.8.dp else 1.dp, rim, shape)) {
        if (live && scene != null) {
            TvSampledPane(scene, Modifier.matchParentSize(), radius, strong, clear, readable, chrome)
        } else {
            Box(Modifier.matchParentSize().background(fallbackBrush(strong, clear, readable, chrome)))
        }
        if (clear) Box(Modifier.matchParentSize().background(glint)
            .then(if (chrome && !strong) Modifier.chromeInnerReflection(radius, reflection) else Modifier))
        content()
    }
}

private fun contrastGradient(opacity: TvGlassOpacity, narrow: Boolean): Brush =
    if (narrow) Brush.verticalGradient(
        0f to ClearGlass.copy(alpha = opacity.edge),
        .14f to ClearGlass.copy(alpha = opacity.edge),
        .36f to ClearGlass.copy(alpha = opacity.center),
        .64f to ClearGlass.copy(alpha = opacity.center),
        .86f to ClearGlass.copy(alpha = opacity.edge),
        1f to ClearGlass.copy(alpha = opacity.edge),
    ) else Brush.verticalGradient(
        0f to ClearGlass.copy(alpha = opacity.edge),
        .15f to ClearGlass.copy(alpha = opacity.center),
        .85f to ClearGlass.copy(alpha = opacity.center),
        1f to ClearGlass.copy(alpha = opacity.edge),
    )

private fun clearHighlightBrush(strong: Boolean, focus: Float, chrome: Boolean): Brush =
    if (strong) {
        // Preserve the familiar, readable series drawer.
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = .16f),
            .075f to Color.White.copy(alpha = .025f),
            .14f to Color.Transparent,
            .92f to Color.Transparent,
            1f to Color.White.copy(alpha = .075f),
        )
    } else if (chrome) {
        // Two soft directional lobes across the same translucent surface. The
        // narrow rim remains subtle; the light travels inside the material.
        Brush.linearGradient(
            0f to Color.White.copy(alpha = .27f + .08f * focus),
            .12f to Color.White.copy(alpha = .12f + .05f * focus),
            .31f to Color.White.copy(alpha = .075f + .03f * focus),
            .58f to Color.White.copy(alpha = .025f),
            .82f to Color.White.copy(alpha = .025f),
            1f to Color.White.copy(alpha = .11f + .03f * focus),
        )
    } else {
        // A broad, soft reflection makes clear glass visible even over dark art.
        // Directional highlights suggest volume rather than an illuminated neon outline.
        Brush.linearGradient(
            0f to Color.White.copy(alpha = .25f + .10f * focus),
            .18f to Color.White.copy(alpha = .13f + .06f * focus),
            .46f to Color.White.copy(alpha = .055f + .025f * focus),
            .76f to Color.White.copy(alpha = .020f),
            1f to Color.White.copy(alpha = .10f + .04f * focus),
        )
    }

/** A slim inner bevel catches directional light on dark art without a heavy frame.
 * Pure Compose drawing: Economy and old TV boxes do not allocate another texture. */
private fun Modifier.chromeInnerReflection(radius: Dp, focus: Float) = drawWithCache {
    val inset = 1.65.dp.toPx()
    val stroke = .85.dp.toPx()
    val bevelSize = Size((size.width - 2f * inset).coerceAtLeast(0f), (size.height - 2f * inset).coerceAtLeast(0f))
    val corner = (radius.toPx() - inset).coerceIn(0f, min(bevelSize.width, bevelSize.height) * .5f)
    val light = Brush.linearGradient(
        0f to Color.White.copy(alpha = .24f + .08f * focus),
        .19f to Color.White.copy(alpha = .10f),
        .44f to Color.Transparent,
        .75f to Color.Transparent,
        1f to Color.White.copy(alpha = .13f + .05f * focus),
        start = Offset.Zero, end = Offset(size.width, size.height),
    )
    onDrawBehind {
        if (bevelSize.width > stroke && bevelSize.height > stroke) {
            drawRoundRect(light, topLeft = Offset(inset, inset), size = bevelSize,
                cornerRadius = CornerRadius(corner), style = Stroke(stroke))
        }
    }
}

private fun fallbackBrush(strong: Boolean, clear: Boolean, readable: Boolean, chrome: Boolean): Brush =
    if (clear) contrastGradient(tvGlassFallbackOpacity(true, strong, readable, chrome), narrow = readable && !strong)
    else Brush.linearGradient(listOf(
        QuietGlass.copy(alpha = if (strong) .97f else .86f),
        DeepGlass.copy(alpha = if (strong) .96f else .84f),
        Color(0xFF1E2A44).copy(alpha = if (strong) .97f else .88f),
    ))

@Composable
private fun TvSampledPane(scene: TvGlassScene, modifier: Modifier, radius: Dp, strong: Boolean, clear: Boolean, readable: Boolean, chrome: Boolean) {
    val scratch = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val corner = min(radius.toPx(), min(size.width, size.height) * .5f)
        val effect = if (Build.VERSION.SDK_INT >= 31 && size.width > 0 && size.height > 0 &&
            size.width * size.height <= MAX_OPTICAL_PANE_PIXELS) {
            TvGlassOptics.effect(size.width, size.height, corner, density, scene.tier, scene.full, strong, clear, readable, chrome)
        } else null
        val configured = try {
            scratch.renderEffect = effect?.renderEffect
            effect != null
        } catch (_: RuntimeException) { false }
        val fallback = fallbackBrush(strong, clear, readable, chrome)
        val opacity = tvGlassVeilOpacity(clear, strong, effect?.adaptiveContrast == true, readable, chrome)
        val veil = DeepGlass.copy(alpha = opacity.center)
        val veilGradient = contrastGradient(opacity, narrow = readable && !strong)
        val highlight = Brush.verticalGradient(listOf(Color.White.copy(alpha = .08f), Color.Transparent, Color.Transparent))

        onDrawBehind {
            val here = origin
            val there = scene.origin
            if (!configured || !drawContext.canvas.nativeCanvas.isHardwareAccelerated ||
                here == Offset.Unspecified || there == Offset.Unspecified) {
                drawRect(fallback)
            } else {
                val delta = there - here
                try {
                    // The scratch layer is pane-sized. The recorded artwork is reused
                    // with a translation, never transformed into another full-screen buffer.
                    scratch.record {
                        translate(delta.x, delta.y) { drawLayer(scene.layer) }
                    }
                    drawLayer(scratch)
                    if (clear) drawRect(veilGradient)
                    else {
                        drawRect(veil)
                        drawRect(highlight)
                    }
                } catch (_: RuntimeException) {
                    drawRect(fallback)
                }
            }
        }
    })
}
