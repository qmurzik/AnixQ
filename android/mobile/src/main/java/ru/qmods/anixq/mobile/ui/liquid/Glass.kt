package ru.qmods.anixq.mobile.ui.liquid

import android.content.Context
import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.qmods.anixq.mobile.ui.Looks
import kotlin.math.min

enum class GlassQuality { AUTO, HIGH, ECONOMY, OFF }

object GlassPreferences {
    var quality by mutableStateOf(GlassQuality.AUTO)
        private set

    fun load(context: Context) {
        GlassBudget.start(context)
        val stored = context.getSharedPreferences("anixq_liquid_ui", Context.MODE_PRIVATE)
            .getString("opticalQuality", null)
        quality = GlassQuality.values().firstOrNull { it.name == stored } ?: GlassQuality.AUTO
    }

    fun set(context: Context, value: GlassQuality) {
        quality = value
        context.getSharedPreferences("anixq_liquid_ui", Context.MODE_PRIVATE)
            .edit().putString("opticalQuality", value.name).apply()
    }
}

@Stable
private class Scene(val layer: GraphicsLayer, val view: View) {
    var origin by mutableStateOf(Offset.Unspecified)
}

private val LocalScene = staticCompositionLocalOf<Scene?> { null }

/**
 * Draw [content] normally and retain its display list for the glass [overlay]. The two
 * slots are separate: this design cannot feed a glass panel back into its own source.
 * Inactive overlays suspend capture without resetting either slot.
 * Protected/external video surfaces are intentionally never captured.
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
    active: Boolean = true,
) {
    val quality = GlassBudget.effective
    val capture = active && Build.VERSION.SDK_INT >= 31 &&
        (quality == GlassQuality.AUTO || quality == GlassQuality.HIGH)
    val layer = if (capture) rememberGraphicsLayer() else null
    val view = LocalView.current
    val scene = remember(layer, view) { layer?.let { Scene(it, view) } }
    Box(modifier) {
        // The slots never move in the composition when quality changes. Changing
        // optics must not reset a list's scroll state or recreate the media route.
        val source = if (scene != null) Modifier.onGloballyPositioned {
            scene.origin = it.positionInRoot()
        }.drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                scene.layer.record { this@drawWithContent.drawContent() }
                drawLayer(scene.layer)
            } else {
                drawContent()
            }
        } else Modifier
        Box(Modifier.matchParentSize().then(source)) {
            CompositionLocalProvider(LocalScene provides null) { content() }
        }
        CompositionLocalProvider(LocalScene provides scene) { overlay() }
    }
}

/**
 * Apply the optical effect only to a bounded background; text, icons and hit targets
 * are siblings and are never sampled, blurred, or distorted. Place padding inside
 * [content]. A panel outside a source gets a deliberate high-contrast media material.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    clear: Boolean = false,
    dark: Boolean = !Looks.light,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val quality = GlassBudget.effective
    val scene = LocalScene.current
    val view = LocalView.current
    val live = scene != null && scene.view === view && view.isHardwareAccelerated &&
        Build.VERSION.SDK_INT >= 31 && (quality == GlassQuality.AUTO || quality == GlassQuality.HIGH)
    val shape = RoundedCornerShape(radius)
    val lumen = Looks.design == Looks.Design.LUMEN
    val neutral = if (dark) if (lumen) Color(0xFF1B141A) else Color(0xFF221A2A)
        else if (lumen) Color(0xFFF5F0E7) else Color(0xFFF7F4EE)
    // The decoder lives outside Compose. Only tint non-live islands, bounded so
    // white player controls remain legible even over all-white subtitles or snow.
    val art = if (!live && quality != GlassQuality.OFF && quality != GlassQuality.ECONOMY) LocalMediaTone.current else null
    val base = if (art == null) neutral else lerp(neutral, art, if (dark) .13f else .08f)
    val alpha = when {
        quality == GlassQuality.OFF -> 1f
        live -> if (clear) .25f else .54f
        else -> if (clear && art != null) .84f else if (clear) .78f else .91f
    }
    val rim = remember(dark) { Brush.linearGradient(listOf(
        Color.White.copy(alpha = if (dark) .46f else .82f),
        Color.White.copy(alpha = .07f),
        (if (dark) Color.White else Color.Black).copy(alpha = if (dark) .16f else .10f),
    )) }
    val pane = if (quality == GlassQuality.OFF) Modifier else Modifier.border(1.dp, rim, shape)
    Box(modifier.clip(shape).then(pane)) {
        if (live && scene != null) {
            SampledPane(scene, Modifier.matchParentSize(), radius, clear, quality, base, dark)
        } else {
            Box(Modifier.matchParentSize().background(base.copy(alpha = alpha)))
        }
        content()
    }
}

@Composable
private fun SampledPane(
    scene: Scene, modifier: Modifier, radius: Dp, clear: Boolean,
    quality: GlassQuality, base: Color, dark: Boolean,
) {
    val scratch = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val corner = min(radius.toPx(), min(size.width, size.height) * .5f)
        val effect = if (size.width > 0 && size.height > 0 && Build.VERSION.SDK_INT >= 31) {
            GlassOptics.effect(size.width, size.height, corner, density, clear, quality, dark)
        } else null
        scratch.renderEffect = effect
        val veil = base.copy(alpha = if (clear) .24f else if (dark) .53f else .55f)
        val solid = base.copy(alpha = if (clear) .78f else .91f)

        onDrawBehind {
            val here = origin
            val there = scene.origin
            if (effect == null || !drawContext.canvas.nativeCanvas.isHardwareAccelerated ||
                here == Offset.Unspecified || there == Offset.Unspecified) {
                drawRect(solid)
            } else {
                // Translate the source display list into this panel's local coordinates.
                // Never force a full-screen offscreen texture. Only the small scratch
                // layer has a RenderEffect; the original display list is reusable.
                val delta = there - here
                scratch.record {
                    translate(delta.x, delta.y) { drawLayer(scene.layer) }
                }
                drawLayer(scratch)
                drawRect(veil)
            }
        }
    })
}

/** Never sample a parent (e.g. browse art) through an external video or another window. */
@Composable
fun WithoutGlassBackdrop(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalScene provides null, content = content)
}
