package ru.qmods.anixq.mobile.ui.cinema

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.qmods.anixq.mobile.ui.*
import ru.qmods.anixq.mobile.ui.liquid.*
import ru.qmods.anixq.tv.data.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun BrowseEyebrow(text: String, color: Color = Film.ticket) {
    Text(text, color = color, fontSize = 10.sp, lineHeight = 14.sp,
        letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun BrowseMasthead(nav: Nav, overArt: Boolean) {
    val orbit = Looks.design == Looks.Design.ORBIT
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("AnixQ", color = if (overArt) Color.White else Film.paper,
                fontFamily = if (orbit) FontFamily.SansSerif else FontFamily.Serif, fontWeight = FontWeight.Medium,
                fontSize = if (orbit) 25.sp else 31.sp)
            if (!orbit) BrowseEyebrow("LUMEN CINEMA", if (overArt) Color(0xFFFFD7AB) else Film.ticket)
        }
        listOf(
            Triple(Icons.Default.SettingsRemote, "Пульт", { nav.push(RemoteRoute) }),
            Triple(Icons.Default.Settings, "Настройки", { nav.push(SettingsRoute) }),
            Triple(Icons.Default.Search, "Поиск", { nav.openSearch() }),
        ).forEach { (icon, label, action) ->
            if (overArt) GlassSurface(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action),
                radius = 24.dp, clear = true, dark = true) {
                Icon(icon, label, Modifier.align(Alignment.Center).size(21.dp), tint = Color.White)
            } else CinemaIcon(icon, label, action)
        }
    }
}

@Composable
internal fun LumenCover(nav: Nav, title: Title, art: String?, entry: WatchEntry?) {
    // A true bleed to the top edge (incl. status bar); cap the height in landscape.
    val config = LocalConfiguration.current
    val info = entry?.smartResume()
    val height = (config.screenHeightDp * .70f).coerceIn(365f, 625f).dp
    GlassBackdrop(modifier = Modifier.fillMaxWidth().height(height), content = {
        CinemaArt(art, Modifier.fillMaxSize())
        if (entry != null) LocalPreview(entry, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(
            0f to Color(0xAD100B0B), .30f to Color.Transparent, .54f to Color(0x23160D10),
            .82f to Color(0xD6181012), 1f to Color(0xFF181012)))))
    }, overlay = {
        BrowseMasthead(nav, true)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowseEyebrow(if (entry != null) "ПРОДОЛЖИТЬ ПРОСМОТР" else "ТАЙТЛ НА ОБЛОЖКЕ", Color(0xFFFFD7AB))
            Text(title.title, Modifier.clickable(role = Role.Button) { nav.open(title) }, color = Color.White,
                fontFamily = FontFamily.Serif, fontSize = if (config.screenWidthDp < 360) 32.sp else 39.sp,
                lineHeight = 41.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (info != null) SmartResumeDetails(info, Color.White.copy(alpha = .9f))
            else if (title.meta.isNotBlank()) Text(title.meta, color = Color.White.copy(alpha = .88f),
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaAction(info?.action ?: "Открыть тайтл",
                    { if (entry == null || info == null) nav.open(title) else nav.continueFrom(entry, info) },
                    Modifier.weight(1f), icon = if (entry == null) Icons.Default.Theaters else Icons.Default.PlayArrow, filled = true)
                if (entry != null) GlassSurface(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { nav.open(title) },
                    radius = 24.dp, dark = true) {
                    Icon(Icons.Default.Info, "О тайтле", Modifier.align(Alignment.Center).size(21.dp), tint = Color.White)
                }
            }
        }
    })
}

@Composable
internal fun LumenPoster(title: Title, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.84f).clip(RoundedCornerShape(9.dp))) {
            CinemaArt(title.thumb, Modifier.matchParentSize())
            title.rating?.takeIf { it > 0 }?.let {
                Text("%.1f".format(it), Modifier.align(Alignment.TopEnd).padding(5.dp)
                    .background(Color.Black.copy(alpha = .76f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(title.title, Modifier.padding(top = 6.dp), color = Film.paper, fontFamily = FontFamily.Serif,
            fontSize = 19.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        CinemaLabel(title.meta, Modifier.padding(top = 2.dp), Film.secondary)
    }
}

@Composable
internal fun OrbitResumeRow(nav: Nav, entries: List<WatchEntry>, featured: Title, art: String?) {
    if (entries.isEmpty()) {
        OrbitStill(nav, featured, art, null, Modifier.fillMaxWidth().padding(horizontal = 15.dp))
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = if (entries.size > 1) (maxWidth - 48.dp).coerceAtMost(500.dp) else maxWidth - 30.dp
            LazyRow(contentPadding = PaddingValues(horizontal = 15.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(entries.take(10), key = { it.title.slug }) { entry ->
                    OrbitStill(nav, entry.title, entry.title.poster, entry, Modifier.width(width))
                }
            }
        }
    }
}

@Composable
private fun OrbitStill(nav: Nav, title: Title, image: String?, entry: WatchEntry?, modifier: Modifier) {
    val info = entry?.smartResume()
    GlassBackdrop(modifier = modifier.heightIn(min = 166.dp, max = 245.dp).aspectRatio(1.72f).clip(RoundedCornerShape(23.dp)), content = {
        CinemaArt(image, Modifier.matchParentSize())
        if (entry != null) LocalPreview(entry, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF51C1320)))))
    }, overlay = {
        // Reading the card opens the title. The discrete play target continues the episode directly.
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().clickable(role = Role.Button) { nav.open(title) }.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(info?.action ?: "В эфире", color = Color.White.copy(alpha = .84f), fontSize = 12.sp)
                Text(title.title, color = Color.White, fontSize = 20.sp, lineHeight = 23.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                if (entry != null) {
                    if (info != null) SmartResumeDetails(info, Color.White.copy(alpha = .9f))
                    Box(Modifier.fillMaxWidth().padding(top = 2.dp).height(3.dp).background(Color.White.copy(alpha = .30f))) {
                        Box(Modifier.fillMaxWidth(entry.progress.toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Film.ticket))
                    }
                }
            }
            GlassSurface(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
                if (entry == null || info == null) nav.open(title) else nav.continueFrom(entry, info)
            }, radius = 24.dp, clear = false, dark = true) {
                Icon(if (entry == null || info?.openTitle == true) Icons.Default.ArrowForward else Icons.Default.PlayArrow,
                    info?.let { "${it.action}: ${title.title}" } ?: "Открыть тайтл",
                    Modifier.align(Alignment.Center).size(26.dp), tint = Color.White)
            }
        }
    })
}

@Composable
internal fun AiringStrip(nav: Nav, orbit: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selecting by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Schedule.Item>?>(null) }
    LaunchedEffect(Unit) { list = Schedule.load() }
    val shown = remember(list, orbit) {
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val end = (start.clone() as Calendar).apply { add(Calendar.DATE, if (orbit) 1 else 7) }
        val range = list.orEmpty().filter { it.at >= start.timeInMillis && it.at < end.timeInMillis }
        // Represent different days in the weekly cover, not four entries from a single busy evening.
        if (orbit) range.take(5) else range.distinctBy { dayLabel(it.at, start) }.take(5)
    }
    Column(Modifier.fillMaxWidth().padding(start = Film.edge, end = Film.edge, top = 15.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (orbit) "Сегодня" else "На этой неделе", Modifier.weight(1f), color = Film.paper,
                fontFamily = if (orbit) FontFamily.SansSerif else FontFamily.Serif,
                fontSize = if (orbit) 24.sp else 28.sp, fontWeight = if (orbit) FontWeight.Medium else FontWeight.Normal)
            CinemaIcon(Icons.Default.CalendarMonth, "Открыть всё расписание") { nav.push(ScheduleRoute) }
        }
        if (shown.isEmpty()) {
            CinemaLabel(when {
                list == null -> "Запрашиваем расписание…"
                list.isNullOrEmpty() -> "Расписание пока недоступно"
                orbit -> "На сегодня новых серий не заявлено"
                else -> "На ближайшую неделю новых серий не заявлено"
            }, Modifier.padding(vertical = 10.dp))
        }
        shown.forEachIndexed { index, item ->
            val dateLabel = remember(item.at, orbit) { SimpleDateFormat(if (orbit) "HH:mm" else "EE, d", Locale("ru"))
                .format(Date(item.at)) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).clickable(enabled = !selecting, role = Role.Button) {
                selecting = true
                scope.launch {
                    try {
                        val match = Franchise.titleFor(item.shikiId, listOfNotNull(item.russian, item.name))
                        if (match != null) nav.open(match) else Toast.makeText(context, "Тайтл не найден", Toast.LENGTH_SHORT).show()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { Toast.makeText(context, "Не удалось открыть тайтл", Toast.LENGTH_SHORT).show() }
                    finally { selecting = false }
                }
            }, horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (orbit) {
                    Box(Modifier.width(10.dp).height(54.dp), contentAlignment = Alignment.Center) {
                        if (shown.size > 1) Box(Modifier.align(if (index == 0) Alignment.BottomCenter else Alignment.TopCenter)
                            .width(1.dp).fillMaxHeight(if (index == 0 || index == shown.lastIndex) .5f else 1f).background(Film.rule))
                        Box(Modifier.size(if (index == 0) 8.dp else 5.dp).background(if (index == 0) Film.ticket else Film.secondary, CircleShape))
                    }
                }
                Text(dateLabel, Modifier.width(if (orbit) 42.dp else 52.dp), color = if (orbit && index == 0) Film.ticket else Film.secondary,
                    fontSize = 12.sp, maxLines = 1)
                CinemaArt(item.image, Modifier.size(if (orbit) 47.dp else 59.dp, 41.dp).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(item.title, color = Film.paper, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    if (item.episode > 0) CinemaLabel("Серия ${item.episode}")
                }
            }
        }
    }
}
