package ru.qmods.anixq.tv.ui.panorama

import ru.qmods.anixq.tv.ui.tvContinueEntries
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.ui.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PanoramaLibrary(nav: Nav) {
    val version by Store.version.collectAsState()
    var section by rememberSaveable { mutableStateOf<Bookmark?>(null) }
    val history = remember(version) { tvContinueEntries() }
    val titles = remember(version, section) { section?.let(Store::titles).orEmpty() }
    val counts by EpisodeCounts.after.collectAsState()
    val aperture = LocalCrystal.current
    var featured by remember { mutableStateOf<Title?>(null) }
    val continueMenu = rememberContinueMenu(nav) { if (featured?.id == it.title.id) featured = null }
    var shiki by remember { mutableStateOf(Shiki.totals) }
    LaunchedEffect(Unit) { if (Store.shikiJson != null) shiki = Shiki.loadTotals() }
    val stats = remember(version, shiki) {
        Store.stats().let { (episodes, hours, completed) -> Triple(maxOf(episodes, shiki?.episodes ?: 0), maxOf(hours, ((shiki?.minutes ?: 0.0) / 60).toInt()), maxOf(completed, shiki?.completed ?: 0)) }
    }
    val sectionButtons: @Composable () -> Unit = {
        Row(Modifier.padding(top = if (aperture) 4.dp else 24.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            PButton("Продолжить", selected = section == null, modifier = Modifier.memo("panorama:library", "history", initial = true)) { section = null; featured = null }
            Bookmark.entries.forEach { b ->
                val count = Store.bookmarks.values.count { it.status == b }
                PButton("${b.title}  $count", selected = section == b) { section = b; featured = null }
            }
        }
    }
    val libraryArt = featured?.poster ?: if (section == null) history.firstOrNull()?.title?.poster else titles.firstOrNull()?.poster
    ApertureScene(libraryArt, enabled = aperture) {
    LazyVerticalGrid(columns = GridCells.Adaptive(if (section == null) (if (aperture) 300.dp else 320.dp) else (if (aperture) 210.dp else 142.dp)), modifier = Modifier.fillMaxSize().testTag("panorama-library"),
        contentPadding = PaddingValues(start = if (aperture) 48.dp else 38.dp, end = if (aperture) 48.dp else 38.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(if (aperture) 22.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "heading") {
            if (aperture) {
                val art = featured?.poster ?: if (section == null) history.firstOrNull()?.title?.poster else titles.firstOrNull()?.poster
                ApertureMasthead("Моё", "История просмотра и личная коллекция", art) {
                    ApertureStats(listOf("${stats.first}" to "Серий просмотрено", "${stats.second} ч" to "Время просмотра", "${stats.third}" to "Тайтлов завершено", "${Store.bookmarks.size}" to "В коллекции"))
                    sectionButtons()
                }
            } else Column(Modifier.padding(top = 34.dp)) {
                Eyebrow("ЛИЧНОЕ ПРОСТРАНСТВО")
                Row(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 25.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ваша коллекция", color = P.ink, fontSize = 34.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    PClock()
                }
                Row(Modifier.fillMaxWidth().background(P.panel, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(vertical = 20.dp)) {
                    listOf("${stats.first}" to "СЕРИЙ ПРОСМОТРЕНО", "${stats.second} ч" to "ВРЕМЯ ПРОСМОТРА", "${stats.third}" to "ТАЙТЛОВ ЗАВЕРШЕНО", "${Store.bookmarks.size}" to "В КОЛЛЕКЦИИ").forEach { (value, label) ->
                        Column(Modifier.weight(1f).padding(start = 22.dp)) {
                            Text(value, color = P.accent, fontSize = 28.sp, fontWeight = FontWeight.Light)
                            Text(label, color = P.muted, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                sectionButtons()
            }
        }
        if (section == null) items(history, key = { "history/${it.title.id}" }) { e ->
            val play: () -> Unit = {
                if (e.progress > .92 && counts[e.title.id] == 0) nav.open(e.title)
                else nav.play(e.title, e.episodeId, e.teamId, next = e.progress > .92, resume = true)
            }
            val keyModifier = Modifier.memo("panorama:library", "history/${e.title.id}")
            if (aperture) ApertureHistoryCard(e, counts[e.title.id], onClick = play, onLongClick = { continueMenu(e) },
                modifier = keyModifier.onFocusChanged { if (it.isFocused) featured = e.title })
            else PContinue(e, counts[e.title.id], onClick = play, onLongClick = { continueMenu(e) }, modifier = keyModifier)
        } else items(titles, key = { it.id }) { t ->
            val key = Modifier.memo("panorama:library", "title/${t.id}")
            if (aperture) AperturePoster(t, { nav.open(t) }, key, onFocus = { featured = t })
            else PPoster(t, { nav.open(t) }, key, width = null)
        }
        if ((section == null && history.isEmpty()) || (section != null && titles.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
            PMessage(if (section == null) "Всё начинается с первой серии" else "Пока ни одной истории", "Добавляйте аниме в коллекцию на странице тайтла. История и закладки используются общие для обоих интерфейсов.", "Найти аниме") { nav.tab = Tab.CATALOG }
        }
    }
    }
}

@Composable
fun PanoramaSchedule(nav: Nav) {
    var schedule by remember { mutableStateOf<List<Schedule.Item>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    var selectedDay by rememberSaveable { mutableIntStateOf(-1) }
    var retry by remember { mutableIntStateOf(0) }
    var opening by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(retry) {
        loading = true
        loadError = null
        val result = Schedule.loadResult(force = retry > 0)
        schedule = result.items
        loadError = result.error
        loading = false
    }
    val groups = remember(schedule) { schedule.orEmpty().groupBy { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(it.at)) }.toSortedMap().values.toList() }
    LaunchedEffect(groups) {
        if (groups.isNotEmpty() && selectedDay !in groups.indices) {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            selectedDay = groups.indexOfFirst { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(it.first().at)) >= today }.coerceAtLeast(0)
        }
    }
    val day = groups.getOrNull(selectedDay) ?: groups.firstOrNull().orEmpty()
    val aperture = LocalCrystal.current
    val refreshControl: @Composable () -> Unit = {
        PButton(if (loading) "Загружаем…" else "Обновить", Icons.Rounded.Refresh,
            modifier = Modifier.memo("panorama:schedule", "refresh", initial = true)) {
            if (!loading) { loading = true; retry++ }
        }
    }
    var featured by remember(selectedDay) { mutableStateOf<Title?>(null) }
    ApertureScene(featured?.poster ?: day.firstOrNull()?.asTitle()?.poster, enabled = aperture) {
    Column(Modifier.fillMaxSize().testTag("panorama-schedule")) {
        if (aperture) {
            ApertureMasthead("Расписание", "Новые серии · время вашего устройства", day.firstOrNull()?.asTitle()?.poster,
                modifier = Modifier.padding(horizontal = 48.dp)) {
                refreshControl()
            }
        } else PageHeading("На этой неделе", "Расписание новых серий · время вашего устройства") {
            refreshControl()
            Spacer(Modifier.width(18.dp))
            PClock()
        }
        if (groups.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = if (aperture) 48.dp else 38.dp, end = if (aperture) 48.dp else 38.dp, bottom = 22.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            groups.forEachIndexed { index, items ->
                val label = SimpleDateFormat("EEE, d MMM", Locale("ru")).format(Date(items.first().at)).replaceFirstChar { it.uppercase() }
                PButton(label, selected = index == selectedDay, modifier = Modifier.memo("panorama:schedule", "day/$index")) { selectedDay = index }
            }
        }
        note?.let { Text(it, color = P.accent, fontSize = 13.sp, modifier = Modifier.padding(start = if (aperture) 48.dp else 38.dp, bottom = 12.dp)) }
        if (loadError != null && groups.isNotEmpty()) Text("${loadError} · Показано сохранённое расписание", color = P.muted, fontSize = 14.sp, modifier = Modifier.padding(start = if (aperture) 48.dp else 38.dp, bottom = 10.dp))
        if (loading && groups.isEmpty()) PMessage("Загружаем расписание", "Проверяем ближайшие выпуски…")
        else if (groups.isEmpty()) PMessage(if (loadError == null) "Пока нет расписания" else "Расписание не загрузилось", loadError ?: "Сервис не вернул ближайшие выпуски.", "Обновить") { if (!loading) { loading = true; retry++ } }
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = if (aperture) 48.dp else 38.dp, end = if (aperture) 48.dp else 38.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(if (aperture) 14.dp else 10.dp)) {
            items(day.sortedWith(compareBy({ !Schedule.isMine(it.shikiId) }, { it.at })), key = { "${it.shikiId}/${it.episode}" }) { item ->
                PSurface(onClick = {
                    if (opening == null) {
                        opening = item.shikiId; note = "Ищем «${item.title}» в каталоге…"
                        scope.launch {
                            try {
                                val title = Franchise.titleFor(item.shikiId, listOfNotNull(item.russian, item.name))
                                note = if (title == null) "«${item.title}» пока не найдено на AnimeLib" else null
                                title?.let(nav::open)
                            } catch(e: CancellationException) { throw e } catch(e: Exception) { note = e.message }
                            finally { opening = null }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth().then(if (aperture) Modifier.memo("panorama:schedule", "item/${item.shikiId}/${item.episode}") else Modifier),
                    radius = if (aperture) 18.dp else 12.dp, artCard = false, optical = aperture,
                    onFocus = { if (aperture && it) featured = item.asTitle() }) {
                    Row(Modifier.fillMaxWidth().height(if (aperture) 108.dp else 94.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.at)), fontSize = if (aperture) 26.sp else 22.sp, fontWeight = if (aperture) FontWeight.SemiBold else FontWeight.Light,
                            modifier = Modifier.width(if (aperture) 118.dp else 100.dp).padding(start = 22.dp))
                        Cover(item.asTitle().poster, Modifier.width(if (aperture) 76.dp else 62.dp).fillMaxHeight())
                        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                            Text(item.title, fontSize = if (aperture) 21.sp else 18.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                            Text("Серия ${item.episode}" + if (Schedule.isMine(item.shikiId)) (if (aperture) " · В вашем списке" else "  ·  В ВАШЕМ СПИСКЕ") else "", fontSize = if (aperture) 14.sp else 11.sp, modifier = Modifier.padding(top = 7.dp))
                        }
                        Text(if (opening == item.shikiId) (if (aperture) "Ищем…" else "ИЩЕМ…") else (if (aperture) "Открыть  →" else "ОТКРЫТЬ  →"),
                            fontSize = if (aperture) 15.sp else 10.sp, letterSpacing = if (aperture) 0.sp else 1.sp, modifier = Modifier.padding(end = 24.dp))
                    }
                }
            }
        }
    }
    }
}
