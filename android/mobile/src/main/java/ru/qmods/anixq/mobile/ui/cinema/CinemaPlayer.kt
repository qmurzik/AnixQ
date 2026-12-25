package ru.qmods.anixq.mobile.ui.cinema

import android.os.Build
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
import androidx.compose.material3.Icon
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
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.Panel
import ru.qmods.anixq.mobile.ui.PlayerModel
import ru.qmods.anixq.mobile.ui.Scrubber
import ru.qmods.anixq.mobile.ui.fmt
import ru.qmods.anixq.tv.data.PlaybackLabels
import ru.qmods.anixq.tv.data.Spoilers
import ru.qmods.anixq.tv.data.Store

/* The Media3 SurfaceView and web player are external draw surfaces. Do not blur
 * the decoder, read a frame per draw, or sample the browsing layer through them.
 * Paint small, contrasting control islands instead; preserve subtitle legibility. */
private val ScreenWhite = Color(0xFFF9F7FF)
private val ScreenSoft = Color(0xFFE0DDE7)
private val ScreenPink = Color(0xFFFFC2D9)

@Composable
private fun PlayerIsland(modifier: Modifier = Modifier, radius: androidx.compose.ui.unit.Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit) {
    WithoutGlassBackdrop {
        Box(modifier) {
            // Clip the optical layer, not its controls: seek-preview bubbles may float above the rail.
            GlassSurface(modifier = Modifier.matchParentSize(), radius = radius, clear = true, dark = true)
            content()
        }
    }
}

@Composable
internal fun CinemaControls(
    m: PlayerModel, landscape: Boolean, onPanel: (Panel) -> Unit, onMore: () -> Unit,
    onRoom: () -> Unit, roomActive: Boolean, fill: Boolean, onFill: () -> Unit,
    onFullscreen: (Boolean) -> Unit, touched: () -> Unit, onClose: () -> Unit,
    onLock: () -> Unit, onTv: () -> Unit, onPip: () -> Unit,
) {
    var scrub by remember(m.episode?.id) { mutableStateOf<Double?>(null) }
    // An Android popup owns its own focus and dismissal. Keep the underlying HUD
    // alive while the operator is choosing an option, including with TalkBack.
    var tools by remember { mutableStateOf(false) }
    LaunchedEffect(tools) { if (tools) while (true) { touched(); kotlinx.coroutines.delay(1000) } }
    BoxWithConstraints(Modifier.fillMaxSize().then(if (landscape) Modifier.safeDrawingPadding() else Modifier)
        .padding(horizontal = if (landscape) 20.dp else 8.dp, vertical = if (landscape) 10.dp else 3.dp)) {
        val tall = landscape && maxHeight >= 300.dp
        // Title hugs the top edge; the frame itself never receives a blanket scrim.
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayerIsland { PlayerGlyph(Icons.Default.KeyboardArrowDown, "Свернуть плеер", onClose) }
            if (landscape) {
                // Local dark backing keeps titles legible on a white frame.
                PlayerIsland(Modifier.weight(1f, fill = false), radius = 18.dp) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(m.title.title, color = ScreenWhite, fontSize = 14.sp, lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        m.episode?.let { Text("Серия ${it.number}", color = ScreenSoft, fontSize = 11.sp, lineHeight = 14.sp) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            PlayerIsland {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (Store.remoteChannel.isNotEmpty()) PlayerGlyph(Icons.Default.Tv, "Продолжить на ТВ", onTv)
                    Box {
                        PlayerGlyph(Icons.Default.Tune, "Настройки воспроизведения", { tools = true; touched() })
                        androidx.compose.material3.DropdownMenu(expanded = tools, onDismissRequest = { tools = false; touched() },
                            containerColor = Color(0xFF201D28), shape = RoundedCornerShape(20.dp)) {
                            val choose: (() -> Unit) -> Unit = { action -> tools = false; touched(); action() }
                            if (!tall) {
                                ToolItem(Icons.Default.ViewList, "Серии") { choose { onPanel(Panel.EPISODES) } }
                                ToolItem(Icons.Default.GraphicEq, "Озвучка") { choose { onPanel(Panel.TEAMS) } }
                            }
                            if (m.qualities.size > 1) ToolItem(Icons.Default.HighQuality, "Качество") { choose { onPanel(Panel.QUALITY) } }
                            if (m.sourceOptions.size > 1) ToolItem(Icons.Default.GraphicEq, "Источник") { choose { onPanel(Panel.SOURCE) } }
                            if (m.balancerOptions.size > 1) ToolItem(Icons.Default.Tune, "Балансер") { choose { onPanel(Panel.BALANCER) } }
                            ToolItem(Icons.Default.Speed, "Скорость · ${m.speed}×") { choose { onPanel(Panel.SPEED) } }
                            ToolItem(Icons.Default.ClosedCaption, "Субтитры") { choose { onPanel(Panel.SUBS) } }
                            ToolItem(Icons.Default.Equalizer, "Картинка и звук") { choose { onPanel(Panel.TUNE) } }
                            ToolItem(Icons.Default.ZoomOutMap, if (fill) "Вписать видео" else "Заполнить экран") { choose(onFill) }
                            ToolItem(Icons.Default.Lock, "Заблокировать управление") { choose(onLock) }
                            if (Build.VERSION.SDK_INT >= 26) ToolItem(Icons.Default.PictureInPictureAlt, "Картинка в картинке") { choose(onPip) }
                            ToolItem(Icons.Default.Groups, if (roomActive) "Открыть комнату" else "Смотреть вместе") { choose(onRoom) }
                            ToolItem(Icons.Default.MoreHoriz, "Ещё действия") { choose(onMore) }
                        }
                    }
                }
            }
        }
        if (m.message == null && !(m.buffering && m.exo != null)) {
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(if (tall) 24.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlayerIsland { PlayerGlyph(Icons.Default.Replay10, "Назад на 10 секунд", { m.seekBy(-10.0); touched() }) }
                PlayerGlyph(if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (m.playing) "Пауза" else "Воспроизвести", { m.toggle(); touched() }, main = true)
                PlayerIsland { PlayerGlyph(Icons.Default.Forward10, "Вперёд на 10 секунд", { m.seekBy(10.0); touched() }) }
            }
        }
        PlayerIsland(Modifier.align(Alignment.BottomCenter).widthIn(max = 860.dp).fillMaxWidth(), radius = 20.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ClockLabel(fmt(scrub ?: m.pos))
                    Scrubber(m, scrub, { scrub = it; touched() },
                        { m.seekFromTimeline(it); scrub = null; touched() }, { scrub = null },
                        Modifier.weight(1f).padding(horizontal = 6.dp), ScreenPink)
                    ClockLabel(if (m.dur > 0) "−" + fmt((m.dur - (scrub ?: m.pos)).coerceAtLeast(0.0)) else "–:––")
                    PlayerGlyph(if (landscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        if (landscape) "Выйти из полноэкранного режима" else "Во весь экран", { onFullscreen(!landscape) })
                }
                if (tall) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RailLink(Icons.Default.ViewList, "Серии") { onPanel(Panel.EPISODES) }
                        RailLink(Icons.Default.GraphicEq, "Озвучка") { onPanel(Panel.TEAMS) }
                        Spacer(Modifier.weight(1f))
                        if (m.hasPrev) PlayerGlyph(Icons.Default.SkipPrevious, "Предыдущая серия", { m.prev(); touched() })
                        if (m.hasNext) RailLink(Icons.Default.SkipNext, "Следующая") { m.next(); touched() }
                    }
                }
            }
        }
        // Compact landscape (e.g. multiwindow) uses the drawer instead of two rows.
        if (!tall && landscape && maxHeight >= 195.dp) PlayerIsland(Modifier.align(Alignment.CenterEnd)) {
            Column {
                PlayerGlyph(Icons.Default.ViewList, "Серии", { onPanel(Panel.EPISODES) })
                PlayerGlyph(Icons.Default.GraphicEq, "Озвучка", { onPanel(Panel.TEAMS) })
            }
        }
    }
}

@Composable
private fun ToolItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(text = { Text(label, color = ScreenWhite, fontSize = 15.sp) },
        leadingIcon = { Icon(icon, null, tint = ScreenSoft) }, onClick = onClick)
}

@Composable
private fun PlayerGlyph(icon: ImageVector, label: String, onClick: () -> Unit, main: Boolean = false) {
    Box(Modifier.size(if (main) 58.dp else 48.dp).clip(CircleShape)
        .then(if (main) Modifier.background(ScreenWhite) else Modifier)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(if (main) 30.dp else 21.dp),
            tint = if (main) Color(0xFF231C2A) else ScreenWhite)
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
        Icon(icon, null, Modifier.size(18.dp), tint = ScreenPink)
        Text(label, fontSize = 13.sp, color = ScreenWhite, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun CinemaPlayerDetails(m: PlayerModel, nav: Nav, onPanel: (Panel) -> Unit, onRoom: () -> Unit, roomActive: Boolean) {
    val version by Store.version.collectAsState()
    GlassBackdrop(modifier = Modifier.fillMaxSize(), content = {
        LazyColumn(Modifier.fillMaxSize().background(Film.canvas),
            contentPadding = PaddingValues(start = Film.edge, end = Film.edge, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("title") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) {
                nav.minimizePlayer()
                nav.open(m.title)
            }.padding(vertical = 4.dp)) {
                m.episode?.let { CinemaLabel("СЕЙЧАС СМОТРИМ  /  СЕРИЯ ${it.number}",
                    Modifier.padding(bottom = 7.dp), Film.ticket) }
                CinemaHeading(m.title.title, size = 27)
                val current = m.player
                val voice = current?.team?.name?.let(PlaybackLabels::dub)
                val summary = listOfNotNull(voice?.takeIf { it.isNotBlank() }, m.quality).joinToString("  ·  ")
                if (summary.isNotBlank()) CinemaLabel(summary, Modifier.padding(top = 6.dp))
                if (!m.native && m.player != null) {
                    CinemaLabel("В начале видео Kodik может быть реклама", Modifier.padding(top = 5.dp))
                }
            }
        }
        item("tracks") {
            val player = m.player
            val panels = buildList {
                if (m.sourceOptions.size > 1) add(Panel.SOURCE to player?.sourceLabel)
                if (m.balancerOptions.size > 1) add(Panel.BALANCER to player?.balancer?.let(PlaybackLabels::balancer))
                // Voice has a permanent one-tap control in the floating viewing dock.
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
