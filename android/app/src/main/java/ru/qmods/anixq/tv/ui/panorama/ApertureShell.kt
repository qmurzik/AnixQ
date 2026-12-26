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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.Profiles
import ru.qmods.anixq.tv.data.Store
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
    val duration = motionMillis(480)

    DisposableEffect(Unit) { onDispose { Focus.barActive = false } }
    BackHandler(enabled = !inBar || nav.tab != Tab.HOME) {
        if (!inBar) runCatching { tabs.getValue(nav.tab).requestFocus() }
        else { nav.tab = Tab.HOME; runCatching { tabs.getValue(Tab.HOME).requestFocus() } }
    }

    TvGlassBackdrop(
        modifier = Modifier.fillMaxSize().background(P.bg).testTag("aperture-shell"),
        active = isHome && !Store.hoverPreview,
        content = {
            Crossfade(currentScene, animationSpec = tween(duration), label = "aperture-art") { frame ->
                Box(Modifier.fillMaxSize().background(P.bg)) {
                    frame.title?.let { title ->
                        if (!frame.detail?.background.isNullOrBlank()) {
                            Cover(frame.detail!!.background, Modifier.fillMaxSize())
                        } else {
                            Ambient(title.thumb, Modifier.fillMaxSize(), alpha = .40f)
                            Cover(title.poster, Modifier.align(Alignment.TopEnd).padding(end = 65.dp).height(470.dp).aspectRatio(.70f))
                        }
                    }
                    // Editorial text always has a dark field. The lens at the top and the
                    // right-hand artwork retain depth; no blur on artwork or shelf cards.
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                        0f to P.bg.copy(alpha = .99f), .22f to P.bg.copy(alpha = .86f),
                        .52f to P.bg.copy(alpha = .32f), 1f to P.bg.copy(alpha = .02f))))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to P.bg.copy(alpha = .24f), .43f to Color.Transparent,
                        .73f to P.bg.copy(alpha = .83f), 1f to P.bg)))
                }
            }
        },
        overlay = {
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
                TvGlassMaterial(Modifier.weight(1f).height(49.dp), radius = 26.dp, strong = true,
                    optical = isHome && !Store.hoverPreview, clear = true) {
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
                } else Box(Modifier.width(58.dp), contentAlignment = Alignment.CenterEnd) { PClock() }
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
                radius = 24.dp, optical = false, strong = focused, clear = true)
            if (tab == Tab.SEARCH) Icon(tab.icon, tab.label, Modifier.size(20.dp))
            else Text(tab.label, color = if (focused || selected) P.ink else P.muted,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 13.sp, maxLines = 1)
        }
    }
}
