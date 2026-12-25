package ru.qmods.anixq.mobile.ui.cinema

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import ru.qmods.anixq.mobile.ui.liquid.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.mobile.ui.*
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.SourceIds

@Composable
internal fun CinemaHome(nav: Nav) {
    val revision by PlaybackHistory.revision.collectAsState()
    val version by Store.version.collectAsState()
    val history = remember(version, revision) { PlaybackHistory.continueEntries() }
    val orbit = Looks.design == Looks.Design.ORBIT
    val source = nav.defaultCatalog
    val order = ru.qmods.anixq.mobile.ui.homeOrder()
    val rows = HomeData.rows
    val hero = HomeData.hero.firstOrNull()
    val featured = hero?.first ?: rows["ongoing"]?.firstOrNull() ?: rows["popular"]?.firstOrNull()
    val resume = history.firstOrNull()
    val scope = rememberCoroutineScope()
    LaunchedEffect(source) { HomeData.load(source) }

    LazyColumn(
        Modifier.fillMaxSize().background(Film.canvas),
        contentPadding = PaddingValues(bottom = LocalLiquidDockInset.current + 20.dp),
    ) {
        // The film still fills the masthead in Lumen. Orbit keeps its controls
        // outside the art so browsing and resuming work comfortably one-handed.
        val headline = resume?.title ?: featured
        val art = if (resume != null) resume.title.poster else hero?.second ?: featured?.poster
        if (orbit || headline == null) item("header") { BrowseMasthead(nav, overArt = false) }
        if (headline != null) item("feature") {
            if (orbit) {
                OrbitResumeRow(nav, history, headline, art)
            } else {
                LumenCover(nav, headline, art, resume)
            }
        } else item("status") {
            CinemaStatus(HomeData.error, loading = HomeData.error == null, action = HomeData.error?.let {
                { scope.launch { HomeData.load(source, force = true) }; Unit }
            })
        }
        item("airing") { AiringStrip(nav, orbit) }
        if (resume != null) item("home-download") { HomeDownloadCard(resume) }
        item("shortcuts") {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeShortcut("Расписание", "Ближайшие серии", Icons.Default.CalendarMonth,
                    Modifier.weight(1f)) { nav.push(ScheduleRoute) }
                HomeShortcut("Загрузки", "Смотреть офлайн", Icons.Default.Download,
                    Modifier.weight(1f)) { nav.push(DownloadsRoute) }
            }
        }
        item("tv") { NowOnTvCard(nav) }
        if (history.size > 1 && !orbit) {
            item("continue-heading") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 24.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CinemaHeading("В процессе", Modifier.weight(1f), 25)
                    TextButton(onClick = { nav.push(HistoryRoute) }) { Text("История", color = Film.ticket) }
                }
            }
            items(history.drop(1).take(3), key = { "continue-${it.title.slug}" }) { entry ->
                CinemaWatch(entry, onOpen = { nav.open(entry.title) },
                    onPlay = { nav.continueFrom(entry) },
                    onRemove = { Store.removeFromHistory(entry.title.id) })
            }
        }
        if (orbit && history.isNotEmpty()) item("history") {
            Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { nav.push(HistoryRoute) }) { Text("Вся история", color = Film.ticket) }
            }
        }
        item("recent-titles") { ru.qmods.anixq.mobile.ui.RecentTitles(nav) }
        for (key in order) {
            val label = ru.qmods.anixq.mobile.ui.shelfLabels.getValue(key)
            val list = rows[key].orEmpty()
            if (list.isNotEmpty()) item("shelf-$key") {
                val query = HomeData.specs.first { it.first == key }.second.copy(source = source)
                CinemaShelf(label, list, nav) { nav.push(CatalogRoute(label, query)) }
            }
        }
    }
}

@Composable
private fun HomeShortcut(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier, onClick: () -> Unit) {
    GlassSurface(modifier.heightIn(min = 90.dp).clickable(onClick = onClick), radius = 22.dp) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, modifier = Modifier.size(23.dp), tint = Film.ticket)
            Column(Modifier.weight(1f)) {
                Text(title, color = Film.paper, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                CinemaLabel(subtitle, Modifier.padding(top = 3.dp))
                Icon(Icons.Default.ArrowForward, null, Modifier.padding(top = 4.dp).size(16.dp), tint = Film.secondary)
            }
        }
    }
}

@Composable
private fun CinemaShelf(label: String, titles: List<Title>, nav: Nav, onAll: () -> Unit) {
    Column(Modifier.padding(bottom = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CinemaHeading(label, Modifier.weight(1f), 26)
            CinemaIcon(Icons.Default.ArrowForward, "Все — $label", onAll)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = Film.edge), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(titles.take(14), key = { it.id }) { title -> CinemaPoster(title, Modifier.width(120.dp)) { nav.open(title) } }
        }
    }
}

@Composable
private fun CinemaWatch(entry: WatchEntry, onOpen: () -> Unit, onPlay: (() -> Unit)? = null, onRemove: (() -> Unit)? = null) {
    val info = entry.smartResume()
    Row(Modifier.padding(horizontal = Film.edge, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp))
        .background(Film.panel).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(70.dp, 68.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen)) {
            CinemaArt(entry.title.thumb, Modifier.matchParentSize())
            ru.qmods.anixq.mobile.ui.LocalPreview(entry, Modifier.matchParentSize())
        }
        Column(Modifier.weight(1f).clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.title.title, color = Film.paper, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SmartResumeDetails(info, Film.secondary)
            if (onPlay != null && info.action != "Продолжить") CinemaLabel(info.action, color = Film.ticket)
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(5.dp)).background(Film.rule)) {
                Box(Modifier.fillMaxWidth(entry.progress.toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f).fillMaxHeight().background(Film.ticket))
            }
        }
        if (onPlay != null) CinemaIcon(if (info.openTitle) Icons.Default.List else Icons.Default.PlayArrow, "${info.action}: ${entry.title.title}", onPlay)
        if (onRemove != null) CinemaIcon(Icons.Default.Close, "Убрать ${entry.title.title} из истории", onRemove)
    }
}

@Composable
internal fun CinemaCatalog(nav: Nav, route: CatalogRoute? = null) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val query = route?.query ?: nav.catalogQuery
    val loader = route?.loader ?: nav.catalogLoader
    var filters by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, loader) { loader.ensureLoaded(query) }
    if (filters && route == null) FilterSheet(query, { nav.catalogQuery = it }) { filters = false }

    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        if (route != null) CinemaHeader(route.title, nav::pop)
        else if (orbit) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Film.edge, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CinemaHeading("Обзор", Modifier.weight(1f), 29)
                CinemaIcon(Icons.Default.Casino, "Случайный тайтл") { nav.push(RandomRoute) }
            }
        } else {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Film.edge, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BrowseEyebrow("ANIXQ  /  LUMEN")
                    Text("Афиша", color = Film.paper, fontFamily = FontFamily.Serif,
                        fontSize = 38.sp, lineHeight = 42.sp)
                }
                CinemaIcon(Icons.Default.Casino, "Случайный тайтл") { nav.push(RandomRoute) }
                Spacer(Modifier.width(8.dp))
                CinemaIcon(Icons.Default.Search, "Поиск") { nav.openSearch() }
            }
        }
        if (route == null) {
            if (orbit) GlassSurface(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 5.dp)
                .height(54.dp).clickable { nav.openSearch() }, radius = 27.dp, clear = true) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.Search, null, tint = Film.ticket)
                    Text("Найти аниме", Modifier.weight(1f), fontSize = 16.sp, color = Film.secondary)
                    Text("Поиск", color = Film.ticket, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    CinemaAction(playbackSourceLabel(query.source), { sources = true }, Modifier.fillMaxWidth(), filled = true)
                    DropdownMenu(sources, { sources = false }, containerColor = Film.panel) {
                        MobileCatalogSources.forEach { (source, label) ->
                            DropdownMenuItem(text = { Text(label, color = Film.paper) }, onClick = {
                                sources = false
                                if (query.source != source) nav.catalogQuery = CatalogQuery(source = source)
                            })
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    CinemaAction(query.sort.title, { sorting = true }, Modifier.fillMaxWidth())
                    DropdownMenu(sorting, { sorting = false }, containerColor = Film.panel) {
                        CatalogSort.entries.filterNot { query.source == "yummy" && it == CatalogSort.UPDATED }.forEach { sort ->
                            DropdownMenuItem(text = { Text(sort.title, color = Film.paper) }, onClick = {
                                sorting = false
                                nav.catalogQuery = query.copy(sort = sort)
                            })
                        }
                    }
                }
                CinemaIcon(Icons.Default.Tune, if (query.extraFilters == 0) "Фильтры" else "Фильтры, выбрано ${query.extraFilters}") {
                    filters = true
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = Film.edge, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(1 to "Онгоинги", 2 to "Вышедшие", 3 to "Анонсы"), key = { it.first }) { (id, name) ->
                    CinemaAction(name, { nav.catalogQuery = query.copy(status = if (query.status == id) null else id) }, filled = query.status == id)
                }
                items(listOf(16 to "Сериалы", 17 to "Фильмы", 20 to "OVA", 21 to "ONA", 19 to "Спешлы"), key = { it.first }) { (id, name) ->
                    CinemaAction(name, { nav.catalogQuery = query.copy(type = if (query.type == id) null else id) }, filled = query.type == id)
                }
                if (query.status != null || query.type != null || query.extraFilters > 0) item {
                    CinemaAction("Сбросить фильтры", { nav.catalogQuery = CatalogQuery(sort = query.sort, source = query.source) })
                }
            }
        }
        if (loader.items.isEmpty()) {
            CinemaStatus(loader.error ?: if (!loader.loading && !loader.more) "В этом разделе пока пусто" else null,
                loading = loader.loading, action = loader.error?.let { { scope.launch { loader.reset(query) }; Unit } })
        } else {
            val state = loader.scroll
            val last by remember(state) { derivedStateOf { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 } }
            LaunchedEffect(last, loader.items.size) {
                if (last >= loader.items.lastIndex - 5 && loader.error == null) loader.loadMore()
            }
            LazyVerticalGrid(GridCells.Adaptive(if (orbit) 101.dp else 150.dp), Modifier.fillMaxSize(), state,
                contentPadding = PaddingValues(start = Film.edge, end = Film.edge, top = 12.dp,
                    bottom = 12.dp + LocalLiquidDockInset.current),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(loader.items, key = { it.id }) { title ->
                    if (orbit) CinemaPoster(title) { nav.open(title) }
                    else LumenPoster(title) { nav.open(title) }
                }
                if (loader.error != null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    CinemaStatus(loader.error, action = { scope.launch { loader.loadMore() } })
                }
            }
        }
    }
}

@Composable
internal fun CinemaSearch(nav: Nav) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val focus = LocalFocusManager.current
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(nav.focusSearch) {
        if (nav.focusSearch) {
            nav.focusSearch = false
            fieldFocus.requestFocus()
            keyboard?.show()
        }
    }
    val query = CatalogQuery(text = nav.searchText.trim(), source = nav.searchSource)
    val cached = nav.searchResult?.takeIf { it.query == query }
    var error by remember(query) { mutableStateOf<String?>(null) }
    var retry by remember(query) { mutableIntStateOf(0) }
    LaunchedEffect(query, retry) {
        if (query.text.length < 2 || cached != null) return@LaunchedEffect
        error = null
        delay(300)
        try {
            val result = if (query.source == "animelib") {
                val primary = withTimeoutOrNull(5_000) { SmartSearch.search(query.text, useShikiCorrection = false) }
                primary?.takeIf { it.first.isNotEmpty() } ?: (Api.catalog(query.copy(source = "shiki"), 1).first to null)
            } else Api.catalog(query, 1).first to null
            nav.searchResult = SearchResult(query, result.first, result.second)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Поиск временно недоступен" }
    }

    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader(if (orbit) "Поиск" else "Поиск по афише", onBack = { focus.clearFocus(); nav.closeSearch() }) {
            CinemaIcon(Icons.Default.ImageSearch, "Поиск по кадру") { focus.clearFocus(); nav.push(TraceRoute) }
        }
        GlassSurface(Modifier.padding(horizontal = Film.edge, vertical = 4.dp).fillMaxWidth().height(56.dp),
            radius = if (orbit) 28.dp else 14.dp, clear = orbit) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, tint = Film.ticket)
            BasicTextField(nav.searchText, { nav.searchText = it }, modifier = Modifier.weight(1f).focusRequester(fieldFocus),
                singleLine = true, textStyle = TextStyle(color = Film.paper, fontSize = 16.sp), cursorBrush = SolidColor(Film.ticket),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (query.text.isNotBlank()) Store.recentSearches = (listOf(query.text) + Store.recentSearches.filterNot { it.equals(query.text, true) }).take(8)
                    focus.clearFocus()
                }), decorationBox = { field ->
                    if (nav.searchText.isEmpty()) CinemaLabel("Название тайтла")
                    field()
                })
            if (nav.searchText.isNotEmpty()) CinemaIcon(Icons.Default.Close, "Очистить") { nav.searchText = "" }
        }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = Film.edge, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(MobileCatalogSources, key = { it.first }) { (source, name) ->
                CinemaAction(name, { nav.searchSource = source }, filled = source == query.source)
            }
        }
        val scroll = remember(nav, query) { nav.searchScrollFor(query) }
        LazyColumn(state = scroll, modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = Film.edge, end = Film.edge, top = 10.dp,
                bottom = 10.dp + LocalLiquidDockInset.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.text.length < 2) {
                if (!orbit) item { BrowseEyebrow("ПУТЕВОДИТЕЛЬ") }
                if (orbit) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HomeShortcut("По кадру", "Найти тайтл", Icons.Default.ImageSearch, Modifier.weight(1f)) { nav.push(TraceRoute) }
                        HomeShortcut("Наугад", "Выбрать аниме", Icons.Default.Casino, Modifier.weight(1f)) { nav.push(RandomRoute) }
                    }
                }
                if (!orbit) item { CinemaRow("Поиск по кадру", null, Icons.Default.ImageSearch, { nav.push(TraceRoute) }) }
                if (!orbit) item { CinemaRow("Случайный тайтл", null, Icons.Default.Casino, { nav.push(RandomRoute) }) }
                item { CinemaRow("Сезоны", null, Icons.Default.CalendarMonth, { nav.push(SeasonRoute) }) }
                if (Store.recentSearches.isNotEmpty()) item { CinemaHeading("Недавние запросы", size = 24) }
                items(Store.recentSearches) { recent -> CinemaRow(recent, null, Icons.Default.History, { nav.searchText = recent }) }
            } else if (error != null) item { CinemaStatus(error, action = { retry++ }) }
            else if (cached == null) item { CinemaStatus(null, loading = true) }
            else if (cached.titles.isEmpty()) item { CinemaStatus("Ничего не найдено") }
            else {
                if (query.source == "animelib" && cached.titles.any { SourceIds.isShiki(it.slug) }) {
                    item { CinemaLabel("Результаты из Шикимори") }
                }
                if (!orbit) {
                    items(cached.titles.chunked(2), key = { it.first().id }) { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { title -> LumenPoster(title, Modifier.weight(1f)) { focus.clearFocus(); nav.open(title) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else items(cached.titles, key = { it.id }) { title ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Film.panel)
                        .clickable { focus.clearFocus(); nav.open(title) }.padding(9.dp),
                        horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        CinemaArt(title.thumb, Modifier.size(53.dp, 74.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(title.title, color = Film.paper, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            CinemaLabel(title.meta)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Film.secondary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CinemaLibrary(nav: Nav) {
    val context = LocalContext.current
    val version by Store.version.collectAsState()
    val revision by PlaybackHistory.revision.collectAsState()
    val history = remember(version, revision) { PlaybackHistory.continueEntries() }
    val downloads by Downloads.items.collectAsState()
    LazyColumn(Modifier.fillMaxSize().background(Film.canvas), contentPadding = PaddingValues(bottom = 18.dp)) {
        item { CinemaHeader("Моё") { CinemaIcon(Icons.Default.Settings, "Настройки") { nav.push(SettingsRoute) } } }
        item {
            Column(Modifier.padding(horizontal = Film.edge, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaRow("Загрузки", if (downloads.isEmpty()) null else "${downloads.size} серий",
                    Icons.Default.Download, { nav.push(DownloadsRoute) })
                CinemaRow("История", "Все просмотры", Icons.Default.History, { nav.push(HistoryRoute) })
                CinemaRow("Коллекции", null, Icons.Default.CollectionsBookmark, { nav.push(CollectionsRoute) })
            }
        }
        if (history.isNotEmpty()) item { CinemaHeading("В процессе", Modifier.padding(Film.edge), 27) }
        items(history.take(5), key = { "library-${it.title.id}" }) { entry ->
            CinemaWatch(entry, { nav.open(entry.title) }, onRemove = { Store.removeFromHistory(entry.title.id) })
        }
        item {
            Column(Modifier.padding(Film.edge), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaHeading("Закладки", size = 27)
                for (bookmark in Bookmark.entries) {
                    val count = remember(version, bookmark) { Store.titles(bookmark).size }
                    val locked = bookmark in AppLock.lockedFolders(context)
                    CinemaRow(bookmark.title, count.takeIf { it > 0 && !locked }?.let { "$it тайтлов" },
                        if (locked) Icons.Default.Lock else Icons.Default.BookmarkBorder) {
                        AppLock.openFolder(context as android.app.Activity, bookmark) { nav.push(FolderRoute(bookmark)) }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = Film.edge), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Store.libToken == null) CinemaRow("Войти в AnimeLib", null, Icons.Default.PersonAdd, { nav.push(LibLoginRoute) })
                CinemaRow("Для вас", null, Icons.Default.AutoAwesome, { nav.push(ForYouRoute) })
                CinemaRow("Достижения", null, Icons.Default.EmojiEvents, { nav.push(AchievementsRoute) })
                CinemaRow("Статистика", null, Icons.Default.BarChart, { nav.push(StatsRoute) })
                CinemaRow("Друзья", null, Icons.Default.Group, { nav.push(FriendsRoute) })
                CinemaRow("Синхронизация", null, Icons.Default.CloudSync, { nav.push(SyncRoute) })
            }
        }
    }
}

@Composable
internal fun CinemaDownloads(nav: Nav) {
    val context = LocalContext.current
    val items by Downloads.items.collectAsState()
    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader("Загрузки", nav::pop)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Film.edge, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { HomeNetworkSettings() }
            if (items.isEmpty()) item { CinemaStatus("Скачанные серии появятся здесь") }
            items(items.values.sortedWith(compareBy({ it.title.title }, { it.episode.index })), key = { it.key }) { item ->
                val label = when (item.state) {
                    Downloads.State.QUEUED -> "В очереди"
                    Downloads.State.RUNNING -> "Загрузка · ${(item.progress * 100).toInt()}%"
                    Downloads.State.DONE -> "${item.bytes / 1_000_000} МБ"
                    Downloads.State.FAILED -> "Ошибка · нажмите для повтора"
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Film.panel)
                    .clickable(enabled = item.state in setOf(Downloads.State.DONE, Downloads.State.FAILED)) {
                        if (item.state == Downloads.State.DONE) nav.play(PlayerRoute(item.title, item.episode.id, item.team.id))
                        else Downloads.enqueue(item.title, Downloads.episodes(item.title.id) ?: listOf(item.episode),
                            listOf(item.episode), item.team.id) { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    }.padding(9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CinemaArt(item.title.thumb, Modifier.size(49.dp, 68.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title.title, color = Film.paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CinemaLabel("Серия ${item.episode.number} · ${item.quality}")
                        CinemaLabel(label, color = Film.ticket)
                    }
                    CinemaIcon(Icons.Default.DeleteOutline, "Удалить загрузку ${item.episode.number}") { Downloads.remove(item.key) }
                }
            }
        }
    }
}

@Composable
internal fun CinemaSettings(nav: Nav) {
    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader("Настройки", nav::pop)
        LazyColumn(contentPadding = PaddingValues(Film.edge), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item { CinemaHeading("Интерфейс", size = 27) }
            item { CinemaRow("Классический", "Вернуть прежнее оформление", Icons.Default.ViewAgenda, { Looks.setInterface(Looks.Interface.CLASSIC) }) }
            item { CinemaHeading("AnixQ", Modifier.padding(top = 14.dp), 27) }
            item { CinemaRow("Все настройки", "Каталоги, аккаунты, плеер, оформление", Icons.Default.Tune, { nav.push(AdvancedSettingsRoute) }) }
            item { CinemaRow("Проверка связи", null, Icons.Default.NetworkCheck, { nav.push(DiagnosticsRoute) }) }
            item { CinemaRow("Телевизор", null, Icons.Default.SettingsRemote, { nav.push(RemoteRoute) }) }
        }
    }
}

@Composable
internal fun CinemaHistory(nav: Nav) {
    val version by Store.version.collectAsState()
    val revision by PlaybackHistory.revision.collectAsState()
    val entries = remember(version, revision) { PlaybackHistory.entries() }
    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader("История", nav::pop)
        LazyColumn(contentPadding = PaddingValues(bottom = Film.edge)) {
            if (entries.isEmpty()) item { CinemaStatus("История просмотра пока пуста") }
            items(entries, key = { it.title.id }) { entry ->
                CinemaWatch(entry, { nav.open(entry.title) }, onRemove = { Store.removeFromHistory(entry.title.id) })
            }
        }
    }
}

@Composable
internal fun CinemaFolder(nav: Nav, bookmark: Bookmark) {
    val version by Store.version.collectAsState()
    val titles = remember(version, bookmark) { Store.titles(bookmark) }
    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader(bookmark.title, nav::pop)
        if (titles.isEmpty()) CinemaStatus("Добавляйте тайтлы в эту папку с их страниц")
        LazyVerticalGrid(GridCells.Adaptive(112.dp), contentPadding = PaddingValues(Film.edge),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
            items(titles, key = { it.id }) { title -> CinemaPoster(title) { nav.open(title) } }
        }
    }
}

@Composable
internal fun CinemaSchedule(nav: Nav) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val version by Store.version.collectAsState()
    var items by remember { mutableStateOf<List<Schedule.Item>?>(null) }
    var mine by rememberSaveable { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { items = null; items = Schedule.load() }
    val days = remember(items, mine, version) {
        items?.filter { !mine || Schedule.isMine(it.shikiId) }?.groupBy { dayLabel(it.at) }
    }
    Column(Modifier.fillMaxSize().background(Film.canvas)) {
        CinemaHeader("Расписание", nav::pop)
        ru.qmods.anixq.mobile.ui.ExpectedDubs(nav)
        Row(Modifier.padding(horizontal = Film.edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CinemaAction("Все серии", { mine = false }, filled = !mine)
            CinemaAction("Мои онгоинги", { mine = true }, filled = mine)
        }
        when {
            days == null -> CinemaStatus("Загружаем расписание", loading = true)
            days.isEmpty() && mine -> CinemaStatus("В расписании нет ваших онгоингов")
            days.isEmpty() -> CinemaStatus("Расписание недоступно", action = { attempt++ })
            else -> LazyColumn(contentPadding = PaddingValues(Film.edge), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                for ((day, episodes) in days) {
                    item { CinemaHeading(day, size = 25) }
                    items(episodes, key = { "${it.shikiId}-${it.episode}-${it.at}" }) { episode ->
                        val time = remember(episode.at) {
                            java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(episode.at))
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Film.panel)
                            .clickable(enabled = !opening) {
                                opening = true
                                scope.launch {
                                    try {
                                        val title = Franchise.titleFor(episode.shikiId, listOfNotNull(episode.russian, episode.name))
                                        if (title != null) nav.open(title)
                                        else Toast.makeText(context, "Этого тайтла нет на AnimeLib", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        opening = false
                                    }
                                }
                            }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CinemaArt(episode.image, Modifier.size(44.dp, 59.dp).clip(RoundedCornerShape(6.dp)))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(episode.title, color = Film.paper, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                CinemaLabel("Серия ${episode.episode}")
                            }
                            CinemaLabel(time, color = Film.ticket)
                        }
                    }
                }
            }
        }
    }
}
