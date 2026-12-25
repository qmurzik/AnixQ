package ru.qmods.anixq.mobile.ui

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import ru.qmods.anixq.mobile.data.Downloads

private enum class DownloadTab(val label: String) {
    ALL("Все"), READY("Офлайн"), ACTIVE("В процессе"), FAILED("Ошибки");
    fun matches(state: Downloads.State) = when (this) {
        ALL -> true
        READY -> state == Downloads.State.DONE
        ACTIVE -> state == Downloads.State.RUNNING || state == Downloads.State.QUEUED
        FAILED -> state == Downloads.State.FAILED
    }
}

@Composable
internal fun LiquidDownloads(nav: Nav) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val ctx = LocalContext.current
    val entries by Downloads.items.collectAsState()
    var tab by rememberSaveable { mutableStateOf(DownloadTab.ALL) }
    var network by rememberSaveable { mutableStateOf(false) }
    var removal by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val groups = remember(entries, tab) { entries.values.filter { tab.matches(it.state) }
        .sortedWith(compareBy({ it.title.title }, { it.episode.index })).groupBy { it.title.id } }
    val ready = entries.values.count { it.state == Downloads.State.DONE }
    val size = Formatter.formatShortFileSize(ctx, entries.values.filter { it.state == Downloads.State.DONE }.sumOf { it.bytes })
    SecondaryGlassFrame("Загрузки", "Готово: $ready · $size", nav::pop, {
        IconToggleButton(checked = network, onCheckedChange = { network = it }) {
            Icon(Icons.Default.Wifi, "Настройки домашней сети", tint = if (network) Pal.pink else Pal.text)
        }
    }) { inset ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = inset, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!orbit) item("shelf") {
                Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.width(25.dp).height(2.dp).background(Pal.pink))
                    Text("ОФЛАЙН-КОЛЛЕКЦИЯ", fontSize = 11.sp, letterSpacing = 1.8.sp, color = Pal.muted)
                }
            }
            if (network) item("network") { HomeNetworkSettings() }
            item("filter") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DownloadTab.entries.toList()) { filter ->
                        SecondaryChoice(if (orbit) "${filter.label} · ${entries.values.count { filter.matches(it.state) }}" else filter.label, tab == filter) { tab = filter }
                    }
                }
            }
            if (groups.isEmpty()) item("empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (entries.isEmpty()) "Пока ничего не скачано" else when (tab) {
                        DownloadTab.FAILED -> "Загрузок с ошибками нет"
                        DownloadTab.ACTIVE -> "Сейчас ничего не загружается"
                        else -> "Нет сохранённых серий"
                    }, color = Pal.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(if (entries.isEmpty()) "На странице тайтла нажмите на стрелку рядом с «Серии». Скачанные серии можно смотреть без интернета."
                        else "Откройте «Все», чтобы увидеть остальные серии.", color = Pal.muted)
                }
            }
            groups.values.forEach { series ->
                val title = series.first().title
                item("title:${title.id}") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { nav.open(title) }.padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PosterImage(title.thumb, Modifier.width(35.dp), 6.dp)
                            Text(title.title, color = Pal.text, fontSize = if (orbit) 17.sp else 21.sp, fontFamily = if (orbit) FontFamily.Default else FontFamily.Serif, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            removal = "Все скачанные серии «${title.title}», включая скрытые фильтром, будут удалены с устройства." to { Downloads.removeTitle(title.id) }
                        }) { Icon(Icons.Default.DeleteOutline, "Удалить все серии «${title.title}»", tint = Pal.muted) }
                    }
                }
                items(series, key = { it.key }) { entry ->
                    val status = when (entry.state) {
                        Downloads.State.DONE -> Formatter.formatShortFileSize(ctx, entry.bytes)
                        Downloads.State.QUEUED -> "В очереди"
                        Downloads.State.FAILED -> "Ошибка · повторить"
                        Downloads.State.RUNNING -> "Скачивание · ${(entry.progress.coerceIn(0f,1f) * 100).toInt()}%"
                    }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (orbit) 20.dp else 5.dp)).background(if (orbit) Pal.card else Pal.bg)
                        .padding(start = if (orbit) 7.dp else 0.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable(enabled = entry.state == Downloads.State.DONE || entry.state == Downloads.State.FAILED) {
                            if (entry.state == Downloads.State.DONE) nav.play(PlayerRoute(entry.title, entry.episode.id, entry.team.id))
                            else Downloads.enqueue(entry.title, Downloads.episodes(entry.title.id) ?: listOf(entry.episode), listOf(entry.episode), entry.team.id) {
                                Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
                            }
                        }.padding(9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                                when (entry.state) {
                                    Downloads.State.DONE -> Icon(Icons.Default.PlayArrow, "Смотреть офлайн", tint = Pal.pink)
                                    Downloads.State.FAILED -> Icon(Icons.Default.Refresh, "Повторить", tint = Pal.red)
                                    Downloads.State.RUNNING -> CircularProgressIndicator(progress = { entry.progress.coerceIn(0f, 1f) }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    Downloads.State.QUEUED -> Icon(Icons.Default.Schedule, null, tint = Pal.muted)
                                }
                            }
                            Column {
                                Text("Серия ${entry.episode.number}", color = Pal.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(listOf(entry.team.name, entry.quality, status).filter(String::isNotBlank).joinToString(" · "),
                                    color = if (entry.state == Downloads.State.FAILED) Pal.red else Pal.muted, fontSize = 12.sp)
                            }
                        }
                        IconButton(onClick = { removal = "Серия ${entry.episode.number} будет удалена из загрузок. История просмотра сохранится." to { Downloads.remove(entry.key) } }) {
                            Icon(Icons.Default.Close, "Убрать серию ${entry.episode.number}", tint = Pal.muted)
                        }
                    }
                    if (!orbit) HorizontalDivider(color = Pal.muted.copy(alpha = .22f))
                }
            }
        }
    }
    removal?.let { pending ->
        AlertDialog(onDismissRequest = { removal = null }, title = { Text("Удалить с устройства?") },
            text = { Text(pending.first) },
            dismissButton = { TextButton({ removal = null }) { Text("Оставить") } },
            confirmButton = { TextButton({ removal = null; pending.second() }) { Text("Удалить", color = Pal.red) } })
    }
}
