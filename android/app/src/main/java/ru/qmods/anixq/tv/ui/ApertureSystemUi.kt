package ru.qmods.anixq.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import ru.qmods.anixq.tv.ui.glass.TvGlassBackdrop

internal val LocalSettingsGlass = staticCompositionLocalOf { false }

internal val ApertureInk = Color(0xFF080B14)
internal val ApertureSilver = Color(0xFFB8CFFF)
internal val ApertureMuted = Color(0xFFBBC5D8)
internal val ApertureCanvas = Brush.linearGradient(listOf(Color(0xFF293F60), Color(0xFF18283F), Color(0xFF171D31)))

/** Cinematic color field: fixed, inexpensive and deliberately non-uniform behind optical surfaces. */
internal fun Modifier.apertureSystemAtmosphere(): Modifier = drawBehind {
    drawRect(Brush.linearGradient(listOf(Color(0xFF253E62), Color(0xFF152239), Color(0xFF101827)),
        start = Offset(0f, 0f), end = Offset(size.width, size.height)))
    drawRect(Brush.radialGradient(listOf(Color(0xFF536C98).copy(alpha = .46f), Color.Transparent),
        center = Offset(size.width * .15f, size.height * .15f), radius = size.width * .62f))
    drawRect(Brush.radialGradient(listOf(Color(0xFFB88C68).copy(alpha = .23f), Color.Transparent),
        center = Offset(size.width * .91f, size.height * .78f), radius = size.width * .52f))
}

/** A directional, translucent silver reflection. Large groups do not become uniform opaque cards. */
@Composable
internal fun ApertureSystemBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    TvGlassBackdrop(modifier = modifier, active = true,
        content = { Box(Modifier.fillMaxSize().apertureSystemAtmosphere()) },
        overlay = content)
}

private val ApertureLensWash = Brush.linearGradient(listOf(
    Color(0xFFC5DDFF).copy(alpha = .25f),
    Color(0xFF91B6EB).copy(alpha = .13f),
    Color(0xFFE7C8B2).copy(alpha = .09f),
))
private val AperturePanelWash = Brush.linearGradient(listOf(
    Color(0xFF8DAFD8).copy(alpha = .22f),
    Color(0xFF5C7FAF).copy(alpha = .10f),
    Color(0xFFC0A08C).copy(alpha = .12f),
))

@Composable
internal fun ApertureTextPanel(modifier: Modifier = Modifier, radius: Dp = 26.dp, content: @Composable ColumnScope.() -> Unit) {
    TvGlassMaterial(modifier, radius = radius, optical = true, strong = true, clear = true) {
        Column(Modifier.fillMaxWidth().background(AperturePanelWash, RoundedCornerShape(radius)), content = content)
    }
}

@Composable
internal fun apertureSystemActive(): Boolean {
    val mode by TvAppearance.mode.collectAsState()
    return mode == TvAppearance.Mode.GLASS
}

/** Interactive transitions respect both the user’s motion setting and low-powered boxes. */
@Composable
internal fun apertureMotionMillis(): Int {
    val motion by TvAppearance.motion.collectAsState()
    return if (motion == TvAppearance.Motion.OFF || Store.weakDevice) 0 else 180
}

@Composable
internal fun ApertureDialogColumn(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    padding: Dp = 32.dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!apertureSystemActive()) {
        Column(modifier.background(C.card, RoundedCornerShape(radius)).padding(padding),
            horizontalAlignment = horizontalAlignment, content = content)
        return
    }
    val duration = apertureMotionMillis()
    var entered by remember { mutableStateOf(duration == 0) }
    LaunchedEffect(Unit) { entered = true }
    val reveal by animateFloatAsState(if (entered) 1f else .92f, tween(duration), label = "systemPanelEntrance")
    TvGlassMaterial(modifier.graphicsLayer {
        alpha = reveal
        translationY = (1f - reveal) * 90.dp.toPx()
    }, radius = 28.dp, optical = false, strong = true, clear = true) {
        Column(Modifier.background(AperturePanelWash, RoundedCornerShape(28.dp)).padding(padding),
            horizontalAlignment = horizontalAlignment, content = content)
    }
}

/**
 * One focus node per control; the material itself is never focusable.
 * Focused/selected controls receive real optical sampling; idle controls retain a faint translucent material.
 */
@Composable
internal fun ApertureSystemControl(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    radius: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val duration = apertureMotionMillis()
    val shape = RoundedCornerShape(radius)
    val lensAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else if (selected) .68f else .19f,
        animationSpec = tween(duration), label = "systemFocusLens",
    )
    Surface(onClick = onClick, modifier = modifier.tick().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent,
            focusedContainerColor = Color.Transparent, pressedContainerColor = Color(0xFFB8CFFF).copy(alpha = .18f),
            contentColor = Color.White, focusedContentColor = Color.White, pressedContentColor = Color.White),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (duration == 0) 1f else 1.025f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (selected) .22f else .08f)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, ApertureSilver), shape = shape),
        )) {
        Box {
            if (LocalSettingsGlass.current) {
                // Keep the visual material stable, blending the live lens in or out without
                // holding a costly sampler for unfocused controls after the fade finishes.
                val opticalAlpha by animateFloatAsState(
                    if (focused || selected) 1f else 0f, tween(duration),
                    label = "settingsOpticalBlend",
                )
                if (opticalAlpha < 1f) TvGlassMaterial(
                    Modifier.matchParentSize().graphicsLayer { alpha = lensAlpha * (1f - opticalAlpha) },
                    radius = radius, optical = false, clear = true, chrome = true, focused = focused,
                ) { Box(Modifier.fillMaxSize().background(ApertureLensWash, shape)) }
                if (opticalAlpha > 0f) TvGlassMaterial(
                    Modifier.matchParentSize().graphicsLayer { alpha = lensAlpha * opticalAlpha },
                    radius = radius, optical = true, clear = true, chrome = true, focused = focused,
                ) { Box(Modifier.fillMaxSize().background(ApertureLensWash, shape)) }
            } else {
            TvGlassMaterial(Modifier.matchParentSize().graphicsLayer { alpha = lensAlpha },
                radius = radius, optical = focused || selected, clear = true) {
                Box(Modifier.fillMaxSize().background(ApertureLensWash, shape))
            }
            }
            content()
        }
    }
}
