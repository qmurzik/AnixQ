package ru.qmods.anixq.mobile.ui

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.*
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LiquidSchedule(nav: Nav) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.version.collectAsState()
    var series by remember { mutableStateOf<List<Schedule.Item>?>(null) }
    var mine by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf("") }
    var opening by remember { mutableStateOf<Int?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val clock = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val stamp = remember { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT) }
    val compact = remember { SimpleDateFormat("EE, d MMM", Locale("ru")) }
    LaunchedEffect(attempt) {
        loading = true
        try { series = Schedule.load(force = attempt > 0) } finally { loading = false }
    }
    val groups = remember(series, mine, revision) {
        series.orEmpty().filter { !mine || Schedule.isMine(it.shikiId) }.groupBy { stamp.format(Date(it.at)) }
    }
    val selected = day.takeIf { it in groups } ?: ""
    SecondaryGlassFrame("Расписание", "Календарь серий", nav::pop, {
        IconButton(onClick = { attempt++ }, enabled = !loading) { Icon(Icons.Default.Refresh, "Обновить расписание", tint = Pal.text) }
    }) { inset ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = inset, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item("filters") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryChoice("Все серии", !mine) { mine = false; day = "" }
                    SecondaryChoice("Мои тайтлы", mine) { mine = true; day = "" }
                }
            }
            if (groups.isNotEmpty()) item("dates") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { SecondaryChoice("Все даты", selected.isEmpty()) { day = "" } }
                    items(groups.keys.toList(), key = { it }) { key ->
                        val at = groups.getValue(key).first().at
                        val label = dayLabel(at)
                        SecondaryChoice(if (label == "Сегодня" || label == "Завтра") label else compact.format(Date(at)), key == selected) { day = key }
                    }
                }
            }
            item("dubs") { ExpectedDubs(nav) }
            if (series == null && loading) item { CircularProgressIndicator(Modifier.padding(16.dp).size(26.dp), color = Pal.pink) }
            else if (groups.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (mine) "Пока нет серий ваших тайтлов" else "Не удалось загрузить расписание", fontWeight = FontWeight.Bold, color = Pal.text)
                    Text(if (mine) "Откройте все серии или добавьте тайтл в медиатеку." else "Проверьте подключение и обновите календарь.", color = Pal.muted)
                    TextButton(onClick = { if (mine) { mine = false; day = "" } else attempt++ }) { Text(if (mine) "Все серии" else "Повторить") }
                }
            }
            for ((key, episodes) in groups) {
                if (selected.isNotEmpty() && key != selected) continue
                item("date:$key") {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(dayLabel(episodes.first().at), color = Pal.text, fontSize = if (orbit) 18.sp else 23.sp,
                            fontWeight = FontWeight.SemiBold, fontFamily = if (orbit) FontFamily.Default else FontFamily.Serif)
                        if (!orbit) HorizontalDivider(Modifier.weight(1f), color = Pal.pink.copy(alpha = .45f))
                    }
                }
                items(episodes, key = { "${it.shikiId}:${it.episode}:${it.at}" }) { entry ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (orbit) 20.dp else 5.dp)).background(if (orbit) Pal.card else Pal.bg)
                        .clickable(enabled = opening == null) {
                            opening = entry.shikiId
                            scope.launch {
                                try {
                                    val result = Franchise.titleFor(entry.shikiId, listOfNotNull(entry.russian, entry.name))
                                    if (result != null) nav.open(result) else Toast.makeText(ctx, "Тайтл не найден на AnimeLib", Toast.LENGTH_SHORT).show()
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { Toast.makeText(ctx, "Не удалось открыть тайтл", Toast.LENGTH_SHORT).show() }
                                finally { opening = null }
                            }
                        }.padding(9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!orbit) {
                            Column(Modifier.widthIn(min = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(clock.format(Date(entry.at)), color = Pal.pink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Box(Modifier.width(1.dp).height(16.dp).background(Pal.muted.copy(alpha = .45f)))
                            }
                        }
                        PosterImage(entry.image, Modifier.width(if (orbit) 43.dp else 34.dp), if (orbit) 10.dp else 4.dp)
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, fontWeight = FontWeight.SemiBold, color = Pal.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val total = entry.total?.takeIf { it > 0 }?.let { " из $it" }.orEmpty()
                            Text("Серия ${entry.episode}$total" + if (Schedule.isMine(entry.shikiId)) " · В медиатеке" else "",
                                color = Pal.muted, fontSize = 12.sp)
                        }
                        if (opening == entry.shikiId) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else if (orbit) Text(clock.format(Date(entry.at)), color = Pal.pink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
