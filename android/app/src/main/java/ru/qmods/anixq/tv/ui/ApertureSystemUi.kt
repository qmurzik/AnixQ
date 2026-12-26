package ru.qmods.anixq.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

internal val ApertureInk = Color(0xFF080B14)
internal val ApertureSilver = Color(0xFFB8CFFF)
internal val ApertureMuted = Color(0xFFBBC5D8)
internal val ApertureCanvas = Brush.radialGradient(listOf(Color(0xFF203450), ApertureInk), radius = 1500f)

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
        Column(Modifier.padding(padding), horizontalAlignment = horizontalAlignment, content = content)
    }
}

/**
 * One focus node per control; the material itself is never focusable.
 * Only the selected/focused control receives a clear glass lens, while idle items
 * stay open so long settings pages don't become walls of translucent boxes.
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
        targetValue = if (focused || selected) 1f else 0f,
        animationSpec = tween(duration), label = "systemFocusLens",
    )
    Surface(onClick = onClick, modifier = modifier.tick().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0xFF142039).copy(alpha = .26f),
            focusedContainerColor = Color.Transparent, pressedContainerColor = Color(0xFFB8CFFF).copy(alpha = .18f),
            contentColor = Color.White, focusedContentColor = Color.White, pressedContentColor = Color.White),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (duration == 0) 1f else 1.025f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (selected) .22f else .08f)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, ApertureSilver), shape = shape),
        )) {
        Box {
            if (lensAlpha > 0f) TvGlassMaterial(Modifier.matchParentSize().graphicsLayer { alpha = lensAlpha },
                radius = radius, optical = false, clear = true)
            content()
        }
    }
}
