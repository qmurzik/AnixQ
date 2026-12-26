package ru.qmods.anixq.tv.ui

import ru.qmods.anixq.tv.data.playbackSourceLabel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.CatalogQuery
import ru.qmods.anixq.tv.data.CatalogSort
import ru.qmods.anixq.tv.data.Title

private val statuses = listOf(null to "Все", 1 to "Онгоинги", 2 to "Вышедшие", 3 to "Анонсы")
private val types = listOf(null to "Любой тип", 16 to "TV", 17 to "Фильмы", 20 to "OVA", 21 to "ONA", 19 to "Спешлы", 18 to "Короткие")

/** Loaded pages, kept while the app runs so returning from a title is instant. */
internal object CatalogState {
    var query = CatalogQuery()
    val items = mutableStateListOf<Title>()
    var page = 0
    var more = true
    var genres: List<Pair<Int, String>> = emptyList()

    fun resetPages() {
        items.clear()
        page = 0
        more = true
    }

    fun useDefault(source: String) {
        query = CatalogQuery(source = source)
        resetPages()
        genres = emptyList()
        Focus.reset("catalog")
    }

    /** Open the catalog already filtered (e.g. a genre tile on the home screen). */
    fun openWith(nav: Nav, q: CatalogQuery) {
        query = q; resetPages()
        Focus.reset("catalog")
        nav.tab = Tab.CATALOG
    }
}

internal fun tvCatalogErrorMessage(error: Exception): String = when (error) {
    is ru.qmods.anixq.tv.data.sources.SourceHttp.HttpError -> when (error.status) {
        401 -> "Сервис требует входа или обновления токена"
        403 -> "Источник ограничил доступ (403)"
        429 -> "Источник временно ограничил запросы (429)"
        in 500..599 -> "Сервис временно недоступен (HTTP ${error.status})"
        else -> error.message ?: "Ошибка загрузки"
    }
    is java.net.UnknownHostException, is java.net.ConnectException -> "Нет соединения с источником"
    is java.net.SocketTimeoutException -> "Источник не ответил вовремя"
    is org.json.JSONException -> "Источник вернул неожиданный формат ответа"
    else -> error.message ?: "Ошибка загрузки"
}

@Composable
fun CatalogScreen(nav: Nav) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(CatalogState.query) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var genres by remember { mutableStateOf(CatalogState.genres) }
    var job by remember { mutableStateOf<Job?>(null) }

    var generation by remember { mutableStateOf(0) }
    fun loadMore(reset: Boolean = false) {
        if (reset) { generation++; job?.cancel(); CatalogState.resetPages(); error = null; Focus.reset("catalog") }
        if (!CatalogState.more || (loading && !reset) || error != null) return
        val requestGeneration = generation
        val requestedQuery = query
        val requestedPage = CatalogState.page + 1
        loading = true
        job = scope.launch {
            try {
                val (list, more) = Api.catalog(requestedQuery, requestedPage)
                if (requestGeneration != generation || requestedQuery != query) return@launch
                val known = CatalogState.items.map { it.id }.toHashSet()
                CatalogState.items.addAll(list.filter { known.add(it.id) })
                CatalogState.page = requestedPage
                CatalogState.more = more && list.isNotEmpty()
                error = null
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { if (requestGeneration == generation) error = tvCatalogErrorMessage(e) }
            finally { if (requestGeneration == generation) loading = false }
        }
    }

    fun apply(q: CatalogQuery) { query = q; CatalogState.query = q; loadMore(reset = true) }

    LaunchedEffect(Unit) {
        if (CatalogState.items.isEmpty()) loadMore(reset = true)
    }

    LaunchedEffect(query.source) { genres = runCatching { Api.genres(query.source) }.getOrDefault(emptyList()) }
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= grid.layoutInfo.totalItemsCount - 12) loadMore()
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(128.dp), state = grid, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 56.dp, end = 56.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "head") { ScreenTitle("Каталог") }
        item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 6.dp).horizontalScroll(rememberScrollState())) {
                Chip(playbackSourceLabel(query.source), true) {
                    apply(CatalogQuery(source = nextTvCatalog(query.source)))
                }
                CatalogSort.entries.filter { query.source != "yummy" || it != CatalogSort.UPDATED }.forEach { s ->
                    Chip(s.title, query.sort == s) { apply(query.copy(sort = s)) }
                }
                Box(Modifier.padding(horizontal = 6.dp))
                Chip(statuses.first { it.first == query.status }.second, query.status != null) { dialog = "status" }
                Chip(types.firstOrNull { it.first == query.type }?.second ?: "Тип", query.type != null) { dialog = "type" }
                Chip(genres.firstOrNull { it.first == query.genre }?.second ?: "Жанр", query.genre != null) { dialog = "genre" }
                if (query != CatalogQuery()) Chip("Сбросить", false) { apply(CatalogQuery(source = query.source)) }
            }
        }
        items(CatalogState.items, key = { it.id }) { t ->
            PosterCard(t, onClick = { nav.open(t) }, width = null, modifier = Modifier.memo("catalog", t.id.toString(), initial = t == CatalogState.items.first()))
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "foot") {
            Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                when {
                    error != null -> PillButton("$error · Повторить") { error = null; loadMore(reset = CatalogState.items.isEmpty()) }
                    loading -> Text("Загрузка…", color = C.muted, fontSize = 16.sp)
                    CatalogState.items.isEmpty() -> PillButton("Нет тайтлов · Повторить") { loadMore(reset = true) }
                }
            }
        }
    }

    when (dialog) {
        "status" -> ChoiceDialog("Статус", statuses.map { Choice(it.second, it.first == query.status) }, { dialog = null }) {
            dialog = null; apply(query.copy(status = statuses[it].first))
        }
        "type" -> ChoiceDialog("Тип", types.map { Choice(it.second, it.first == query.type) }, { dialog = null }) {
            dialog = null; apply(query.copy(type = types[it].first))
        }
        "genre" -> {
            val list = listOf<Pair<Int?, String>>(null to "Все жанры") + genres.sortedBy { it.second }
            ChoiceDialog("Жанр", list.map { Choice(it.second, it.first == query.genre) }, { dialog = null }) {
                dialog = null; apply(query.copy(genre = list[it].first))
            }
        }
    }
}
