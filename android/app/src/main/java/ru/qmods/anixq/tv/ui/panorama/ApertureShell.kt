package ru.qmods.anixq.tv.ui.panorama

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.LocalTextStyle
import kotlinx.coroutines.delay
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.Profiles
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.glass.TvGlassBackdrop
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

internal data class ApertureScene(val title: ru.qmods.anixq.tv.data.Title? = null, val detail: Detail? = null)

/**
 * The fourth appearance has a persistent ceiling-level navigation lens rather than the
 * Panorama rail. Static artwork lives behind the entire screen; interactive content,
 * lazy shelves and any decoder remain outside the backdrop capture.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ApertureShell(nav: Nav, holder: SaveableStateHolder) {
    val content = remember { FocusRequester() }
    val tabs = remember { Tab.entries.associateWith { FocusRequester() } }
    val orderedTabs = remember { listOf(Tab.HOME, Tab.CATALOG, Tab.LIBRARY, Tab.SCHEDULE, Tab.SETTINGS, Tab.SEARCH) }
    var inBar by remember { mutableStateOf(false) }
    var scene by remember { mutableStateOf(ApertureScene()) }
    val isHome = nav.tab == Tab.HOME
    val currentScene = if (isHome) scene else ApertureScene()
    val duration = motionMillis(360)

    DisposableEffect(Unit) { onDispose { Focus.barActive = false } }
    BackHandler(enabled = !inBar || nav.tab != Tab.HOME) {
        if (!inBar) runCatching { tabs.getValue(nav.tab).requestFocus() }
        else { nav.tab = Tab.HOME; runCatching { tabs.getValue(Tab.HOME).requestFocus() } }
    }

    TvGlassBackdrop(
        modifier = Modifier.fillMaxSize().background(P.bg).testTag("aperture-shell"),
        active = isHome,
        content = {
            Crossfade(currentScene, animationSpec = tween(duration), label = "aperture-art") { frame ->
                Box(Modifier.fillMaxSize().background(P.bg)) {
                    frame.title?.let { title ->
                        if (!frame.detail?.background.isNullOrBlank()) {
                            Cover(frame.detail!!.background, Modifier.fillMaxSize())
                        } else {
                            // A wide thumb is the immediate scene; a portrait-only asset gets
                            // a deliberate right-aligned composition instead of being stretched.
                            if (!title.thumb.isNullOrBlank() && title.thumb != title.poster)
                                Cover(title.thumb, Modifier.fillMaxSize())
                            else {
                                Ambient(title.poster, Modifier.fillMaxSize(), alpha = .66f)
                                Cover(title.poster, Modifier.align(Alignment.TopEnd).padding(end = 65.dp).height(520.dp).aspectRatio(.70f))
                            }
                        }
                    }
                    // No contrast veil here. Material samples only actual static art.
                }
            }
        },
        overlay = {
            if (isHome) {
                // One full-root contrast field, AFTER backdrop capture. A gradient that begins
                // at the content inset creates a visible horizontal step over bright artwork;
                // this field has no clipped top or bottom edge at the navigation/hero boundary.
                val shade = P.bg
                Box(Modifier.matchParentSize().testTag("aperture-contrast").drawWithCache {
                    val w = size.width.coerceAtLeast(1f)
                    val h = size.height.coerceAtLeast(1f)
                    // An elliptical editorial vignette in normalized coordinates: its top
                    // shoulder is light under the nav and deepens gradually around the title.
                    // Canvas transform only; no offscreen compositing layer or bitmap mask.
                    val sx = w * .82f
                    val sy = h * .54f
                    val topShadow = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .29f),
                        .16f to Color.Transparent, 1f to Color.Transparent,
                        startY = 0f, endY = h)
                    val editorial = Brush.radialGradient(
                        0f to shade.copy(alpha = .97f),
                        .30f to shade.copy(alpha = .90f),
                        .54f to shade.copy(alpha = .59f),
                        .78f to shade.copy(alpha = .18f),
                        1f to Color.Transparent,
                        center = Offset(.03f, .76f), radius = 1f)
                    val floor = Brush.verticalGradient(
                        0f to Color.Transparent, .43f to Color.Transparent,
                        .73f to shade.copy(alpha = .81f), 1f to shade,
                        startY = 0f, endY = h)
                    val normalizedSize = Size(w / sx, h / sy)
                    onDrawBehind {
                        drawRect(topShadow)
                        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
                            drawRect(editorial, size = normalizedSize)
                        }
                        drawRect(floor)
                    }
                })
            }
            Box(Modifier.fillMaxSize().padding(top = 76.dp)
                .cinemaEntrance(nav.tab).focusRequester(content)
                .focusProperties { exit = { if (it == FocusDirection.Up) tabs.getValue(nav.tab) else FocusRequester.Default } }
                .focusRestorer().focusGroup()) {
                // Independent scroll state: switching modes cannot mutate the old Panorama state.
                holder.SaveableStateProvider("aperture:${nav.tab}") {
                    when (nav.tab) {
                        Tab.HOME -> PanoramaHome(nav, onApertureScene = { scene = it })
                        Tab.CATALOG -> PanoramaCatalog(nav)
                        Tab.SEARCH -> PanoramaSearch(nav)
                        Tab.LIBRARY -> PanoramaLibrary(nav)
                        Tab.SCHEDULE -> PanoramaSchedule(nav)
                        Tab.SETTINGS -> CompositionLocalProvider(LocalTopInset provides 8.dp) { SettingsScreen(nav) }
                    }
                }
            }
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 38.dp, vertical = 13.dp)
                    .onFocusChanged { inBar = it.hasFocus; Focus.barActive = it.hasFocus }
                    .focusProperties { enter = { tabs.getValue(nav.tab) } }
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                            Focus.barActive = false
                            runCatching { content.requestFocus() }.isSuccess
                        } else false
                    }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("A", color = P.accent, fontWeight = FontWeight.Black, fontSize = 28.sp)
                    Text("nixQ", color = P.ink, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
                }
                TvGlassMaterial(Modifier.weight(1f).height(51.dp), radius = 27.dp, strong = false,
                    optical = isHome, clear = true, focused = inBar, readable = true) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        orderedTabs.forEach { tab ->
                            ApertureNavItem(tab, nav.tab == tab, Modifier.weight(if (tab == Tab.SEARCH) .55f else 1f)
                                .focusRequester(tabs.getValue(tab)).testTag("aperture-nav-${tab.name}")) {
                                nav.tab = tab
                            }
                        }
                    }
                }
                val profiles by Profiles.list.collectAsState()
                if (profiles.size > 1) {
                    val current by Profiles.current.collectAsState()
                    // Profile control remains on the same line, with explicit return to content.
                    Surface(onClick = { nav.picking = true }, modifier = Modifier.size(44.dp)
                        .testTag("aperture-profile"),
                        shape = ClickableSurfaceDefaults.shape(CircleShape),
                        colors = ClickableSurfaceDefaults.colors(containerColor = P.panel, contentColor = P.ink,
                            focusedContainerColor = P.ink, focusedContentColor = P.bg),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = if (motionMillis(1) > 0) 1.04f else 1f)) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(current?.name?.take(1)?.uppercase() ?: "Я", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                ApertureClock(optical = isHome)
            }
        }
    )
}

@Composable
private fun ApertureNavItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val lens by animateFloatAsState(if (focused) 1f else if (selected) .72f else 0f,
        animationSpec = tween(motionMillis(190)), label = "aperture-focus-lens")
    Surface(
        onClick = onClick, modifier = modifier.height(40.dp).tick().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, focusedContainerColor = Color.Transparent, pressedContainerColor = Color.Transparent,
            contentColor = P.ink, focusedContentColor = P.ink, pressedContentColor = P.ink
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (motionMillis(1) > 0) 1.035f else 1f)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (lens > 0f) TvGlassMaterial(Modifier.matchParentSize().graphicsLayer { alpha = lens },
                radius = 24.dp, optical = false, strong = false, clear = true, focused = focused)
            if (tab == Tab.SEARCH) Icon(tab.icon, tab.label, Modifier.size(20.dp))
            else Text(tab.label, color = if (focused || selected) P.ink else Color.White.copy(alpha = .89f),
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 13.sp, maxLines = 1,
                style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = .9f), Offset(0f, 1f), 5f)))
        }
    }
}

/** A glanceable clock and day/date, also present when a separate profile control is visible. */
@Composable
private fun ApertureClock(optical: Boolean) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); now = System.currentTimeMillis() }
    }
    val locale = remember { java.util.Locale("ru", "RU") }
    val time = remember(locale) { java.text.SimpleDateFormat("HH:mm", locale) }
    val date = remember(locale) { java.text.SimpleDateFormat("EEE, d MMM", locale) }
    TvGlassMaterial(Modifier.width(86.dp).height(51.dp).testTag("aperture-clock"), radius = 23.dp,
        optical = optical, strong = false, clear = true, readable = true) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val shadow = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = .9f), Offset(0f,1f), 5f))
            Text(time.format(java.util.Date(now)), color = Color.White, fontSize = 20.sp,
                lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = shadow)
            Text(date.format(java.util.Date(now)).replace(".", ""), color = Color.White.copy(alpha = .87f),
                fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, style = shadow)
        }
    }
}
