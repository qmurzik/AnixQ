package ru.qmods.anixq.tv.ui.glass

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.view.View
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

/**
 * The foreground stays razor sharp: labels, icons and focus hit targets never
 * enter the scratch texture. Use optical=false for media UI / separate windows;
 * they receive a deliberate contrast-safe material without pretending to refract
 * the independently decoded video surface.
 *
 * Drawn inside a focusable ancestor, this is strictly visual, not a focus owner.
 */
@Composable
internal fun TvGlassMaterial(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    optical: Boolean = true,
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val shape = RoundedCornerShape(radius)
    val scene = LocalTvGlassScene.current
    val view = LocalView.current
    val live = optical && scene != null && scene.view === view &&
        scene.tier != TvOpticalTier.STATIC && Build.VERSION.SDK_INT >= 31
    val rim = remember(strong) { Brush.linearGradient(listOf(
        Color(0xFFE7F2FF).copy(alpha = if (strong) .56f else .43f),
        Color.White.copy(alpha = .09f),
        Color(0xFFB6D1FF).copy(alpha = .24f),
    )) }
    Box(modifier.clip(shape).border(1.dp, rim, shape)) {
        if (live && scene != null) {
            TvSampledPane(scene, Modifier.matchParentSize(), radius, strong)
        } else {
            Box(Modifier.matchParentSize().background(fallbackBrush(strong)))
        }
        content()
    }
}

private fun fallbackBrush(strong: Boolean) = Brush.linearGradient(listOf(
    QuietGlass.copy(alpha = if (strong) .97f else .86f),
    DeepGlass.copy(alpha = if (strong) .96f else .84f),
    Color(0xFF1E2A44).copy(alpha = if (strong) .97f else .88f),
))

@Composable
private fun TvSampledPane(scene: TvGlassScene, modifier: Modifier, radius: Dp, strong: Boolean) {
    val scratch = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val corner = min(radius.toPx(), min(size.width, size.height) * .5f)
        val effect = if (Build.VERSION.SDK_INT >= 31 && size.width > 0 && size.height > 0 &&
            size.width * size.height <= MAX_OPTICAL_PANE_PIXELS) {
            TvGlassOptics.effect(size.width, size.height, corner, density, scene.tier, scene.full, strong)
        } else null
        val configured = try {
            scratch.renderEffect = effect
            effect != null
        } catch (_: RuntimeException) { false }
        val fallback = fallbackBrush(strong)
        val veil = DeepGlass.copy(alpha = if (strong) .76f else .62f)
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
                    drawRect(veil)
                    drawRect(highlight)
                } catch (_: RuntimeException) {
                    drawRect(fallback)
                }
            }
        }
    })
}
