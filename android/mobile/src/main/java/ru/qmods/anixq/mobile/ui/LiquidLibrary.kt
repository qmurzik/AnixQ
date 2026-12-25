package ru.qmods.anixq.mobile.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.data.Collections
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.mobile.ui.cinema.*
import ru.qmods.anixq.tv.data.*

/** Reading, watching and offline: three different jobs, not one long menu of identical controls. */
@Composable
internal fun LiquidLibrary(nav: Nav) {
    val context = LocalContext.current
    val version by Store.version.collectAsState()
    val revision by PlaybackHistory.revision.collectAsState()
    val entries = remember(version, revision) { PlaybackHistory.entries() }
    val active = remember(entries) { entries.take(5) }
    val downloads by Downloads.items.collectAsState()
    val lists by Collections.all.collectAsState()
    val sync by Sync.status.collectAsState()
    val online by Remote.online.collectAsState()
    val finished = downloads.values.count { it.state == Downloads.State.DONE }
    val pending = downloads.values.count { it.state == Downloads.State.RUNNING || it.state == Downloads.State.QUEUED }
    val failed = downloads.values.count { it.state == Downloads.State.FAILED }
    val locked = remember(version) { AppLock.lockedFolders(context) }
    val folders = remember(version, locked) { Bookmark.entries.filterNot { it in locked }.associateWith { Store.titles(it).size } }
    val downloadLabel = when {
        pending > 0 -> "В очереди: $pending"
        failed > 0 -> "С ошибкой: $failed"
        finished > 0 -> "$finished " + plural(finished, "серия", "серии", "серий") + " офлайн"
        else -> "Для просмотра в дороге"
    }
    val orbit = Looks.design == Looks.Design.ORBIT
    var shelf by rememberSaveable(orbit) { mutableStateOf("recent") }
    val dailyScroll = rememberLazyListState()
    val savedScroll = rememberLazyListState()
    val toolsScroll = rememberLazyListState()
    val recents = if (orbit) active.drop(1) else active
    val daily = !orbit || shelf == "recent"
    val saved = !orbit || shelf == "saved"
    val tools = !orbit || shelf == "tools"
    val libraryScroll = when (shelf) { "tools" -> toolsScroll; "saved" -> savedScroll; else -> dailyScroll }
    LazyColumn(Modifier.fillMaxSize().background(Film.canvas), state = libraryScroll,
        contentPadding = PaddingValues(bottom = LocalLiquidDockInset.current + 24.dp)) {
        item("header") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Film.edge, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    CinemaLabel(if (orbit) "МОЁ ПРОСТРАНСТВО" else "ЛИЧНАЯ ПОЛКА", color = Film.ticket)
                    if (orbit) CinemaHeading("Медиатека", size = 30)
                    else Text("Медиатека", color = Film.paper, fontSize = 36.sp,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium)
                }
                CinemaIcon(Icons.Default.Settings, "Настройки") { nav.push(SettingsRoute) }
            }
        }
        if (orbit) item("sections") {
            EditionSegments(listOf("recent" to "Смотрю", "saved" to "Сохранено", "tools" to "Сервисы"), shelf) { shelf = it }
        }
        if (orbit && daily && active.isNotEmpty()) item("featured") {
            val latest = active.first()
            val info = latest.smartResume()
            Box(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp)).background(Film.raised)) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.continueFrom(latest, info) }
                    .padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(70.dp, 90.dp).clip(RoundedCornerShape(10.dp))) {
                        CinemaArt(latest.title.thumb, Modifier.matchParentSize())
                        LocalPreview(latest, Modifier.matchParentSize())
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        CinemaLabel(info.action, color = Film.ticket)
                        Text(latest.title.title, color = Film.paper, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
                        SmartResumeDetails(info, Film.secondary)
                        ProgressLine(latest.progress.toFloat(), height = 3.dp)
                    }
                    var more by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ more = true }) { Icon(Icons.Default.MoreVert, "Действия с тайтлом", tint = Film.paper) }
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }, containerColor = Film.panel) {
                            DropdownMenuItem(text = { Text("Открыть тайтл", color = Film.paper) }, onClick = { more = false; nav.open(latest.title) })
                            DropdownMenuItem(text = { Text("Убрать из истории", color = Film.paper) }, onClick = {
                                more = false; Store.removeFromHistory(latest.title.id)
                            })
                        }
                    }
                }
            }
        }
        if (orbit && daily && active.isEmpty()) item("empty-progress") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Film.edge).clip(RoundedCornerShape(20.dp))
                .background(Film.panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                CinemaHeading("Что посмотрим?", size = 21)
                CinemaLabel("После первой серии здесь появится кнопка продолжения.")
                CinemaAction("Открыть каталог", { nav.tab = Tab.CATALOG }, filled = true)
            }
        }
        if (daily) item("offline") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Film.edge).clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Film.ticket.copy(alpha = .14f), Film.panel)))
                .clickable(role = Role.Button) { nav.push(DownloadsRoute) }.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Download, null, Modifier.size(23.dp), tint = Film.ticket)
                    Spacer(Modifier.width(9.dp))
                    Text("Загрузки", color = Film.paper, fontWeight = FontWeight.SemiBold, fontSize = 20.sp,
                        modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ChevronRight, null, tint = Film.secondary)
                }
                CinemaLabel(downloadLabel, Modifier.padding(top = 7.dp))
                if (pending > 0 && finished > 0) CinemaLabel("Доступно без сети: $finished", Modifier.padding(top = 4.dp))
            }
        }
        if (daily || saved) item("quick-links") {
            Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShelfShortcut("История", Icons.Default.History, Modifier.weight(1f)) { nav.push(HistoryRoute) }
                ShelfShortcut(if (lists.isEmpty()) "Подборки" else "Подборки · ${lists.size}", Icons.Default.CollectionsBookmark, Modifier.weight(1f)) { nav.push(CollectionsRoute) }
            }
        }
        if (daily && recents.isNotEmpty()) {
            item("recent-heading") { ShelfHeading("Недавние просмотры") }
            items(recents, key = { "rec-${it.title.slug}" }) { e ->
                val info = e.smartResume()
                Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 3.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Film.panel).padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { nav.open(e.title) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(54.dp, 66.dp).clip(RoundedCornerShape(9.dp))) {
                            CinemaArt(e.title.thumb, Modifier.matchParentSize())
                            LocalPreview(e, Modifier.matchParentSize())
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                            Text(e.title.title, color = Film.paper, fontWeight = FontWeight.Medium, fontSize = 14.sp,
                                lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            SmartResumeDetails(info, Film.secondary)
                            if (info.action != "Продолжить") CinemaLabel(info.action, color = Film.ticket)
                            ProgressLine(e.progress.toFloat(), Modifier.padding(top = 5.dp), 3.dp)
                        }
                    }
                    IconButton({ nav.continueFrom(e, info) }) {
                        Icon(if (info.openTitle) Icons.Default.List else Icons.Default.PlayArrow, "${info.action}: ${e.title.title}", tint = Film.ticket)
                    }
                    IconButton({ Store.removeFromHistory(e.title.id) }) {
                        Icon(Icons.Default.Close, "Убрать ${e.title.title} из истории", tint = Film.secondary)
                    }
                }
            }
        }
        if (saved) item("folders") {
            ShelfHeading("Закладки")
            Column(Modifier.padding(horizontal = Film.edge), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val folderView: @Composable (Bookmark, Modifier) -> Unit = { folder, mod ->
                    val count = folders[folder] ?: 0
                    val secure = folder in locked
                    val caption = if (secure) "Закрытая папка" else "$count " + plural(count, "тайтл", "тайтла", "тайтлов")
                    val glyph = if (secure) Icons.Default.Lock else folder.icon
                    val open: () -> Unit = { AppLock.openFolder(context as Activity, folder) { nav.push(FolderRoute(folder)) } }
                    if (orbit) Column(mod.heightIn(min = 94.dp).clip(RoundedCornerShape(17.dp))
                        .background(Film.panel).clickable(role = Role.Button, onClick = open).padding(11.dp)) {
                        Icon(glyph, null, Modifier.size(20.dp), tint = Film.ticket)
                        Text(folder.title, Modifier.padding(top = 7.dp), color = Film.paper, fontWeight = FontWeight.Bold)
                        CinemaLabel(caption)
                    } else CinemaRow(folder.title, caption, glyph, open)
                }
                if (orbit) Bookmark.entries.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        pair.forEach { folder -> folderView(folder, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                } else Bookmark.entries.forEach { folderView(it, Modifier.fillMaxWidth()) }
            }
        }
        if (tools) item("queue") {
            ShelfHeading("Открыть ещё")
            Column(Modifier.padding(horizontal = Film.edge), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CinemaRow("Расписание", "Новые серии по дням", Icons.Default.CalendarMonth) { nav.push(ScheduleRoute) }
                CinemaRow("Для вас", "Рекомендации по вашим оценкам", Icons.Default.AutoAwesome) { nav.push(ForYouRoute) }
                CinemaRow("Статистика", null, Icons.Default.BarChart) { nav.push(StatsRoute) }
                CinemaRow("Достижения", null, Icons.Default.EmojiEvents) { nav.push(AchievementsRoute) }
                CinemaRow("Друзья", "Активность в Shikimori", Icons.Default.Group) { nav.push(FriendsRoute) }
            }
        }
        if (tools) item("connections") {
            ShelfHeading("На других устройствах")
            Column(Modifier.padding(horizontal = Film.edge), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CinemaRow("Синхронизация", if (Sync.isOn) sync else "Общий прогресс и закладки", Icons.Default.CloudSync) {
                    nav.push(if (Sync.isOn) AdvancedSettingsRoute else SyncRoute)
                }
                CinemaRow("Пульт ТВ", when { Store.remoteChannel.isEmpty() -> "Настроить синхронизацию"; online -> "На связи"; else -> "Подключаемся…" },
                    Icons.Default.SettingsRemote) { nav.push(if (Store.remoteChannel.isEmpty()) SyncRoute else RemoteRoute) }
                if (Store.libToken == null) CinemaRow("Войти в AnimeLib", "Озвучки и отметки на сайте", Icons.Default.PersonAdd) { nav.push(LibLoginRoute) }
            }
        }
    }
}

@Composable private fun ShelfHeading(text: String) {
    CinemaHeading(text, Modifier.padding(start = Film.edge, end = Film.edge, top = 22.dp, bottom = 10.dp), 22)
}

@Composable private fun ShelfShortcut(label: String, icon: ImageVector, modifier: Modifier, action: () -> Unit) {
    Row(modifier.heightIn(min = 58.dp).clip(RoundedCornerShape(16.dp)).background(Film.panel)
        .clickable(role = Role.Button, onClick = action).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = Film.ticket)
        Text(label, color = Film.paper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
