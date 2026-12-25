package ru.qmods.anixq.mobile.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.qmods.anixq.mobile.data.AnimeNews
import ru.qmods.anixq.mobile.ui.cinema.*
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import ru.qmods.anixq.tv.data.Franchise
import ru.qmods.anixq.tv.data.Schedule
import ru.qmods.anixq.tv.data.Store
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The navigation owner survives title-route transitions: keep both results and the exact scroll anchor. */
internal class NewsScreenState {
    var filter by mutableStateOf("ALL")
    var mine by mutableStateOf(false)
    var feed by mutableStateOf<AnimeNews.Feed?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var attempt by mutableIntStateOf(0)
    val listState = LazyListState()
    private var finishedAttempt = -1
    private var loadedAt = 0L
    suspend fun loadIfNeeded(now: Long = android.os.SystemClock.elapsedRealtime(), fetch: suspend (Boolean) -> AnimeNews.Feed) {
        val request = attempt
        if (feed != null && finishedAttempt == request && now - loadedAt < 30 * 60_000L) return
        loading = true
        try {
            feed = fetch(request > finishedAttempt && request > 0)
            loadedAt = now
            finishedAttempt = request
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            feed = feed?.copy(incomplete = true, cached = true) ?: AnimeNews.Feed(emptyList(), true, false)
            loadedAt = now
            finishedAttempt = request
        } finally { loading = false }
    }
}

@Composable
internal fun NewsScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.version.collectAsState()
    val cinema = Looks.interfaceMode == Looks.Interface.CINEMA
    val orbit = cinema && Looks.design == Looks.Design.ORBIT
    val lumen = cinema && !orbit
    val bottom = if (cinema) LocalLiquidDockInset.current + 12.dp else 16.dp
    val state = nav.newsState
    val filter = state.filter
    val mine = state.mine
    val feed = state.feed
    val loading = state.loading || feed == null
    var opening by remember { mutableStateOf<String?>(null) }
    val stamp = remember { SimpleDateFormat("d MMMM", Locale("ru")) }
    LaunchedEffect(state.attempt) { state.loadIfNeeded { force -> AnimeNews.load(ctx, force) } }
    val entries = remember(feed, filter, mine, revision) {
        feed?.entries.orEmpty().filter { (filter == "ALL" || it.kind.name == filter) && (!mine || it.animeIds.any(Schedule::isMine)) }
    }
    fun openSource(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(ctx, "Не удалось открыть источник", Toast.LENGTH_SHORT).show() }
    }
    LazyColumn(
        Modifier.fillMaxSize().background(Pal.bg).statusBarsPadding().testTag("news-feed"),
        state = state.listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(if (orbit) 11.dp else 8.dp),
    ) {
        item("header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (cinema) CinemaHeading("Новости", size = 34) else Text("Новости", color = Pal.text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text("Только важное из мира аниме", color = Pal.muted, fontSize = 13.sp)
                }
                if (loading) CircularProgressIndicator(Modifier.padding(12.dp).size(23.dp), color = Pal.pink, strokeWidth = 2.dp)
                else if (cinema) CinemaIcon(Icons.Default.Refresh, "Обновить новости") { state.attempt++ }
                else IconButton(onClick = { state.attempt++ }) { Icon(Icons.Default.Refresh, "Обновить новости", tint = Pal.text) }
            }
        }
        item("filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                item { SecondaryChoice("Все", filter == "ALL") { state.filter = "ALL" } }
                items(AnimeNews.Kind.entries.toList(), key = { it.name }) {
                    SecondaryChoice(it.label, filter == it.name) { state.filter = it.name }
                }
            }
        }
        item("mine") {
            Row(Modifier.fillMaxWidth().clickable { state.mine = !mine }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Мои тайтлы", color = Pal.text, fontWeight = FontWeight.SemiBold)
                    Text("Из медиатеки и истории", color = Pal.muted, fontSize = 12.sp)
                }
                Switch(checked = mine, onCheckedChange = { state.mine = it })
            }
        }
        if (feed?.incomplete == true) item("notice") {
            Text(if (feed?.cached == true) "Часть источников недоступна. Показаны сохранённые новости."
            else "Часть источников недоступна. Можно обновить позже.", color = Pal.muted, fontSize = 12.sp)
        }
        if (entries.isEmpty() && !loading) item("empty") {
            Column(Modifier.fillMaxWidth().padding(vertical = 38.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.NewReleases, null, Modifier.size(42.dp), tint = Pal.muted)
                Text(if (feed?.incomplete == true && feed?.entries.isNullOrEmpty()) "Не удалось загрузить новости" else "Пока нет важных событий", color = Pal.text, fontWeight = FontWeight.SemiBold)
                Text(if (mine) "Попробуйте отключить фильтр «Мои тайтлы»." else "Новые анонсы и премьеры появятся здесь.", color = Pal.muted, fontSize = 13.sp)
                TextButton(onClick = { if (mine || filter != "ALL") { state.mine = false; state.filter = "ALL" } else state.attempt++ }) {
                    Text(if (mine || filter != "ALL") "Показать всё" else "Обновить")
                }
            }
        }
        items(entries, key = { it.key }) { entry ->
            val radius = if (orbit) 24.dp else 12.dp
            val shape = RoundedCornerShape(radius)
            Row(Modifier.fillMaxWidth().clip(shape).background(if (lumen) Pal.bg else Pal.card)
                .clickable { openSource(entry.source) }.padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.width(if (orbit) 88.dp else 80.dp).aspectRatio(.69f).clip(RoundedCornerShape(if (orbit) 16.dp else 6.dp))
                    .background(Pal.cardHi), contentAlignment = Alignment.Center) {
                    if (entry.image != null) Img(entry.image, Modifier.fillMaxSize())
                    else Icon(Icons.Default.NewReleases, null, Modifier.size(32.dp), tint = Pal.pink)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(entry.kind.label.uppercase(Locale("ru")), color = Pal.pink, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
                    Text(entry.headline, color = Pal.text, fontSize = if (lumen) 19.sp else 17.sp,
                        lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = if (lumen) FontFamily.Serif else FontFamily.Default)
                    entry.relatedName?.let { Text("Тайтл: $it", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    entry.detail?.let { Text(it, color = Pal.muted, fontSize = 13.sp) }
                    Text("${stamp.format(Date(entry.at))} · Шикимори", color = Pal.muted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Источник ↗", modifier = Modifier.weight(1f), color = Pal.pink, fontSize = 12.sp)
                        if (entry.title != null && entry.animeIds.isNotEmpty()) {
                            TextButton(
                                enabled = opening == null,
                                onClick = {
                                    opening = entry.key
                                    scope.launch {
                                        try {
                                            val id = entry.animeIds.first()
                                            val t = Franchise.titleFor(id, listOfNotNull(entry.title, entry.originalName))
                                            if (t != null) nav.open(t)
                                            else openSource("https://shikimori.io/animes/$id")
                                        } catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { openSource(entry.source) }
                                        finally { opening = null }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                if (opening == entry.key) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Text("Тайтл", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            if (lumen) HorizontalDivider(color = Pal.muted.copy(alpha = .17f))
        }
    }
}
