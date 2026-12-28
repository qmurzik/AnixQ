package ru.qmods.anixq.mobile.ui.cinema
import ru.qmods.anixq.tv.data.Remote

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import ru.qmods.anixq.mobile.ui.Looks
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.ui.liquid.GlassBackdrop
import ru.qmods.anixq.mobile.ui.liquid.GlassSurface
import ru.qmods.anixq.mobile.ui.liquid.WithoutGlassBackdrop
import ru.qmods.anixq.mobile.ui.DockAction
import ru.qmods.anixq.mobile.ui.PlayerDockSpec
import ru.qmods.anixq.mobile.ui.rememberPlayerDock
import ru.qmods.anixq.mobile.ui.icon
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.Panel
import ru.qmods.anixq.mobile.ui.PlayerModel
import ru.qmods.anixq.mobile.ui.Scrubber
import ru.qmods.anixq.mobile.ui.fullscreenPlayerInputPadding
import ru.qmods.anixq.mobile.ui.fmt
import ru.qmods.anixq.tv.data.PlaybackLabels
import ru.qmods.anixq.tv.data.Spoilers
import ru.qmods.anixq.tv.data.Store

/* The Media3 SurfaceView and web player are external draw surfaces. Do not blur
 * the decoder, read a frame per draw, or sample the browsing layer through them.
 * Paint small, contrasting control islands instead; preserve subtitle legibility. */
private val ScreenWhite = Color(0xFFF9F7FF)
private val ScreenSoft = Color(0xFFE0DDE7)
// The overlay palette belongs to the player preset, never to the catalogue theme.
internal val playerHighlight: Color
    @Composable get() = if (Looks.playerStyle == Looks.PlayerStyle.ORBIT) Color(0xFF9CF0D2) else Color(0xFFF3CEA4)

@Composable
private fun PlayerIsland(modifier: Modifier = Modifier, radius: androidx.compose.ui.unit.Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit) {
    WithoutGlassBackdrop {
        GlassSurface(modifier = modifier, radius = radius, clear = true, dark = true, content = content)
    }
}

@Composable
internal fun CinemaControls(
    m: PlayerModel, landscape: Boolean, onPanel: (Panel) -> Unit, onMore: () -> Unit,
    onRoom: () -> Unit, roomActive: Boolean, fill: Boolean, onFill: () -> Unit,
    onFullscreen: (Boolean) -> Unit, touched: () -> Unit, onClose: () -> Unit,
    onLock: () -> Unit, onTv: () -> Unit, onPip: () -> Unit,
) {
    val orbit = Looks.playerStyle == Looks.PlayerStyle.ORBIT
    val left = orbit && Looks.playerLeftHanded
    val dock = rememberPlayerDock(orbit)
    var scrub by remember(m.episode?.id) { mutableStateOf<Double?>(null) }
    var tools by remember(m.episode?.id, orbit, landscape) { mutableStateOf(false) }
    BackHandler(enabled = tools) { tools = false; touched() }
    // Keep touch exploration and reading a chooser from timing out.
    val latestTouched by rememberUpdatedState(touched)
    LaunchedEffect(tools, scrub != null) {
        if (tools || scrub != null) while (true) { latestTouched(); kotlinx.coroutines.delay(750) }
    }
    val accent = playerHighlight
    val play: @Composable () -> Unit = {
        PlayerGlyph(if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            if (m.playing) "Пауза" else "Воспроизвести", { m.toggle(); touched() }, tint = accent)
    }
    fun available(action: DockAction): Boolean = when (action) {
        DockAction.NEXT -> m.hasNext
        DockAction.PREVIOUS -> m.hasPrev
        DockAction.QUALITY -> m.qualities.size > 1
        DockAction.SOURCE -> m.sourceOptions.size > 1
        DockAction.BALANCER -> m.balancerOptions.size > 1
        DockAction.TV -> Remote.available
        DockAction.PIP -> Build.VERSION.SDK_INT >= 26
        else -> true
    }
    fun label(action: DockAction): String = when (action) {
        DockAction.SPEED -> "Скорость · ${m.speed}×"
        DockAction.SCALE -> if (fill) "Вписать видео" else "Заполнить экран"
        DockAction.ROOM -> if (roomActive) "Открыть комнату" else action.label
        DockAction.TV -> "Продолжить на ТВ"
        else -> action.label
    }
    fun execute(action: DockAction) {
        touched()
        when (action) {
            DockAction.EPISODES -> onPanel(Panel.EPISODES)
            DockAction.VOICE -> onPanel(Panel.TEAMS)
            DockAction.QUALITY -> onPanel(Panel.QUALITY)
            DockAction.SOURCE -> onPanel(Panel.SOURCE)
            DockAction.BALANCER -> onPanel(Panel.BALANCER)
            DockAction.SPEED -> onPanel(Panel.SPEED)
            DockAction.SUBTITLES -> onPanel(Panel.SUBS)
            DockAction.AV -> onPanel(Panel.TUNE)
            DockAction.SLEEP -> onPanel(Panel.SLEEP)
            DockAction.PREVIOUS -> m.prev()
            DockAction.NEXT -> m.next()
            DockAction.BACK_10 -> m.seekBy(-10.0)
            DockAction.FORWARD_10 -> m.seekBy(10.0)
            DockAction.SCALE -> onFill()
            DockAction.LOCK -> onLock()
            DockAction.PIP -> onPip()
            DockAction.TV -> onTv()
            DockAction.ROOM -> onRoom()
        }
    }
    val slot: @Composable (DockAction) -> Unit = { action ->
        PlayerGlyph(action.icon, label(action), { execute(action) })
    }
    Box(Modifier.fillMaxSize()) {
        // Two short gradients, not a scrim over the frame. Text remains legible on snow and whites.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(74.dp).background(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = .73f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(74.dp).background(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .80f)))))
        BoxWithConstraints(Modifier.fillMaxSize().then(if (landscape) Modifier.fullscreenPlayerInputPadding() else Modifier)
            .padding(horizontal = if (landscape) 12.dp else 4.dp)) {
            val verticalPod = orbit && maxHeight >= 198.dp && maxWidth >= 300.dp
            val showsElapsed = maxWidth >= 210.dp
            val showsTimes = maxWidth >= 350.dp && (verticalPod || maxWidth >= 500.dp || dock.slots.isEmpty())
            val inlineLimit = PlayerDockSpec.inlineCount(maxWidth.value.toInt(), showsTimes)
            val limit = if (verticalPod) PlayerDockSpec.sideCount(maxHeight.value.toInt()) else inlineLimit
            val visible = dock.slots.filter(::available).take(limit)
            // The header gives the pod its entire column (including on a left-handed phone).
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = if (left && verticalPod) 56.dp else 0.dp,
                end = if (orbit && !left && verticalPod) 56.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlayerGlyph(Icons.Default.KeyboardArrowDown, "Свернуть плеер", onClose)
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    val ep = m.episode
                    if (ep != null) Text("СЕРИЯ ${ep.number}", color = accent, fontSize = 10.sp,
                        letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(m.title.title, color = ScreenWhite, fontSize = if (landscape) 18.sp else 14.sp,
                        lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontFamily = if (orbit) FontFamily.SansSerif else FontFamily.Serif)
                }
                PlayerGlyph(Icons.Default.Tune, "Действия плеера", { touched(); tools = !tools })
            }
            if (verticalPod) {
                Box(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight().padding(bottom = 54.dp), contentAlignment = Alignment.Center) {
                    PlayerIsland(radius = 24.dp) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            visible.take(1).forEach { slot(it) }
                            play()
                            visible.drop(1).forEach { slot(it) }
                        }
                    }
                }
            }
            // Lumen: one transport line, unobstructed centre. Orbit: separate timeline.
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (landscape) 6.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!verticalPod) play()
                val beforeTime = orbit || dock.leading
                if (!verticalPod && beforeTime) visible.forEach { slot(it) }
                if (showsElapsed) ClockLabel(fmt(scrub ?: m.pos))
                Scrubber(m, scrub, { scrub = it; touched() }, { m.seekFromTimeline(it); scrub = null; touched() },
                    { scrub = null }, Modifier.weight(1f).padding(horizontal = 8.dp), accent)
                if (showsTimes) ClockLabel(if (m.dur > 0) fmt(m.dur) else "–:––")
                if (!verticalPod && !beforeTime) visible.forEach { slot(it) }
                PlayerGlyph(if (landscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    if (landscape) "Свернуть полный экран" else "Во весь экран", { onFullscreen(!landscape) })
            }
            if (tools) {
                val menuHeight = minOf(maxHeight - 6.dp, 304.dp).coerceAtLeast(48.dp)
                val choose: (() -> Unit) -> Unit = { action -> tools = false; touched(); action() }
                Box(Modifier.fillMaxSize().padding(start = if (left && verticalPod) 54.dp else 0.dp,
                    end = if (!left && verticalPod) 54.dp else 0.dp, top = 3.dp)) {
                  Popup(alignment = if (left) Alignment.TopStart else Alignment.TopEnd,
                      onDismissRequest = { tools = false; touched() }, properties = PopupProperties(focusable = true)) {
                    PlayerIsland(Modifier.width(238.dp).heightIn(max = menuHeight), radius = 18.dp) {
                      Column(Modifier.padding(horizontal = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Управление", Modifier.weight(1f).padding(start = 14.dp),
                                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = ScreenWhite)
                            PlayerGlyph(Icons.Default.Close, "Закрыть действия", { tools = false; touched() })
                        }
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                        // All available actions stay reachable regardless of slot choices or phone size.
                        DockAction.entries.filter(::available).forEach { action ->
                            ToolItem(action.icon, label(action)) { choose { execute(action) } }
                        }
                        ToolItem(Icons.Default.MoreHoriz, "Ещё действия") { choose(onMore) }
                        }
                      }
                    }
                  }
                }
            }
        }
    }
}

@Composable
private fun ToolItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = playerHighlight)
        Text(label, color = ScreenWhite, fontSize = 14.sp)
    }
}

@Composable
private fun PlayerGlyph(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = ScreenWhite) {
    Box(Modifier.size(48.dp).clip(CircleShape)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp), tint = tint)
    }
}

@Composable
private fun ClockLabel(text: String) {
    Text(text, color = ScreenWhite, fontSize = 12.sp, maxLines = 1,
        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
}

@Composable
private fun RailLink(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = playerHighlight)
        Text(label, fontSize = 13.sp, color = ScreenWhite, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun CinemaPlayerDetails(m: PlayerModel, nav: Nav, onPanel: (Panel) -> Unit, onRoom: () -> Unit, roomActive: Boolean) {
    val version by Store.version.collectAsState()
    val orbit = Looks.playerStyle == Looks.PlayerStyle.ORBIT
    GlassBackdrop(modifier = Modifier.fillMaxSize(), content = {
        LazyColumn(Modifier.fillMaxSize().background(Film.canvas),
            contentPadding = PaddingValues(start = Film.edge, end = Film.edge, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("title") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) {
                nav.minimizePlayer()
                nav.open(m.title)
            }.padding(vertical = 4.dp)) {
                m.episode?.let { CinemaLabel(if (orbit) "В ЭФИРЕ   •   СЕРИЯ ${it.number}" else "СЕЙЧАС СМОТРИМ   /   СЕРИЯ ${it.number}",
                    Modifier.padding(bottom = 7.dp), Film.ticket) }
                Text(m.title.title, color = Film.paper, fontSize = if (orbit) 25.sp else 29.sp,
                    lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
                    fontFamily = if (orbit) FontFamily.SansSerif else FontFamily.Serif)
                val current = m.player
                val voice = current?.team?.name?.let(PlaybackLabels::dub)
                val summary = listOfNotNull(voice?.takeIf { it.isNotBlank() }, m.quality).joinToString("  ·  ")
                if (summary.isNotBlank()) CinemaLabel(summary, Modifier.padding(top = 6.dp))
                if (!m.native && m.player != null) {
                    CinemaLabel("В начале видео Kodik может быть реклама", Modifier.padding(top = 5.dp))
                }
            }
        }
        if (orbit && m.episodes.size > 1) item("episode-orbit") {
            // Immediate neighbours stay within thumb's reach instead of making users scroll
            // to episode 90 in a long season. The full chooser below is still available.
            val start = (m.index - 2).coerceAtLeast(0)
            val visible = m.episodes.drop(start).take(6)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(visible, key = { _, ep -> ep.id }) { i, ep ->
                    val selected = start + i == m.index
                    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(CircleShape)
                        .background(if (selected) Film.ticket else Film.raised)
                        .clickable(role = Role.Button, onClickLabel = "Серия ${ep.number}") { if (!selected) m.load(start + i) }
                        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text(ep.number, color = if (selected) Film.ink else Film.paper, fontSize = 14.sp)
                    }
                }
            }
        }
        item("tracks") {
            val player = m.player
            val panels = buildList {
                if (m.sourceOptions.size > 1) add(Panel.SOURCE to player?.sourceLabel)
                if (m.balancerOptions.size > 1) add(Panel.BALANCER to player?.balancer?.let(PlaybackLabels::balancer))
                // The floating detail rail and the overflow always retain voice selection.
                if (m.qualities.size > 1) add(Panel.QUALITY to m.quality)
                if (m.native) {
                    add(Panel.SPEED to "${m.speed}×")
                    add(Panel.SUBS to if (m.subtitlesOn && player?.subtitles?.isNotEmpty() == true) "Вкл" else "Выкл")
                    add(Panel.TUNE to null)
                }
                add(Panel.SLEEP to m.sleepLabel)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(panels.size) { i ->
                    val (panel, value) = panels[i]
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Film.raised)
                        .clickable(role = Role.Button) { onPanel(panel) }.padding(horizontal = 13.dp, vertical = 10.dp)) {
                        Text(panel.title, color = Film.paper, fontSize = 14.sp)
                        if (value != null) CinemaLabel(value, color = Film.ticket)
                    }
                }
            }
        }
        if (m.native) item("room") {
            CinemaAction(if (roomActive) "Открыть комнату" else "Смотреть вместе", onRoom,
                icon = Icons.Default.Groups)
        }
        if (m.episodes.isNotEmpty()) item("heading") { CinemaHeading("Серии", Modifier.padding(top = 7.dp), 25) }
        itemsIndexed(m.episodes, key = { _, episode -> episode.id }) { i, episode ->
            val current = i == m.index
            val watched = remember(version, episode) { Store.isWatched(m.title.id, episode.number) }
            val progress = remember(version, episode) { Store.progress(episode.id).toFloat().coerceIn(0f, 1f) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (current) Film.raised else Film.panel).clickable(role = Role.Button) { if (!current) m.load(i) }
                .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(39.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (current) Film.ticket else Film.canvas), contentAlignment = Alignment.Center) {
                    Text(episode.number, color = if (current) Film.ink else Film.paper, fontSize = 14.sp)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(if (current) episode.displayTitle else Spoilers.title(episode, watched),
                        color = Film.paper, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    when {
                        current -> CinemaLabel("Сейчас", color = Film.ticket)
                        watched -> CinemaLabel("Просмотрено")
                        progress > 0f -> Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).background(Film.rule)) {
                            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Film.ticket))
                        }
                    }
                }
                Icon(if (watched) Icons.Default.Check else Icons.Default.PlayArrow, null, Modifier.size(19.dp), tint = Film.secondary)
            }
        }
        }
    }, overlay = {
        // This controller samples the episode list, never the video. It is usable one-handed
        // even half way down a very long season, without jumping the list back to the top.
        GlassSurface(modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp)
            .widthIn(max = 520.dp).fillMaxWidth(), radius = 25.dp, dark = true) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RailLink(Icons.Default.ViewList, "Серии") { onPanel(Panel.EPISODES) }
                RailLink(Icons.Default.GraphicEq, "Озвучка") { onPanel(Panel.TEAMS) }
                if (m.hasNext) PlayerGlyph(Icons.Default.SkipNext, "Следующая серия", { m.next() })
            }
        }
    })
}
