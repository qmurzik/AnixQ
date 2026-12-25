package ru.qmods.anixq.mobile.ui.cinema

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import ru.qmods.anixq.mobile.ui.liquid.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.mobile.ui.*
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.SourceIds
import ru.qmods.anixq.tv.data.sources.YummyAnime

@Composable
internal fun CinemaTitle(nav: Nav, route: TitleRoute) {
    val start = route.catalogTitle
    val context = LocalContext.current
    val version by Store.version.collectAsState()
    val revision by PlaybackHistory.revision.collectAsState()
    val downloads by Downloads.items.collectAsState()
    var detail by remember(start.slug) { mutableStateOf(TitleCache.detail[start.slug]) }
    var episodes by remember(start.slug) { mutableStateOf(TitleCache.episodes[start.slug]) }
    var options by remember(start.slug) { mutableStateOf(TitleCache.teams[start.slug].orEmpty()) }
    var team by remember(start.slug) { mutableStateOf(PlaybackHistory.lastEntry(start)?.teamId) }
    var error by remember(start.slug) { mutableStateOf<String?>(null) }
    var degraded by remember(start.slug) { mutableStateOf(false) }
    var alternatives by remember(start.slug) { mutableStateOf<List<Title>?>(null) }
    var attempt by remember(start.slug) { mutableIntStateOf(0) }
    var showBookmark by remember(start.slug) { mutableStateOf(false) }
    var showDownload by remember(start.slug) { mutableStateOf(false) }
    var activeEpisode by remember(start.slug) { mutableStateOf<Episode?>(null) }
    var noteEpisode by remember(start.slug) { mutableStateOf<Episode?>(null) }
    var expanded by remember(start.slug) { mutableStateOf(false) }
    var related by remember(start.slug) { mutableStateOf(TitleCache.related[start.slug].orEmpty()) }
    var similar by remember(start.slug) { mutableStateOf(TitleCache.similar[start.slug].orEmpty()) }
    val title = detail?.title ?: start
    val list = episodes.orEmpty()
    val idx = remember(title, list, version, revision) { nextIndex(title, list) }
    val next = list.getOrNull(idx)
    val last = remember(title, version, revision) { PlaybackHistory.lastEntry(title) }
    val bookmark = remember(title.slug, version) { Store.bookmark(title.slug) }

    LaunchedEffect(start.slug, attempt) {
        degraded = false
        alternatives = null
        error = null
        launch {
            try {
                val loaded = AnimeSources.detail(start)
                detail = loaded
                PlaybackHistory.remember(loaded.title, loaded.genres)
                ru.qmods.anixq.mobile.ui.saveOfflineDetail(context,start.slug,loaded)
                TitleCache.detail[start.slug] = loaded
                episodes?.let { Store.rememberEpisodeIds(loaded.title, it) }
                if (start.id > 0 && loaded.sourceUrl != null) degraded = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { degraded = true }
        }
        launch { runCatching { Api.related(start.slug) }.getOrNull()?.filterNot { it.first.id == start.id }?.let {
            related = it; TitleCache.related[start.slug] = it
        } }
        launch { runCatching { Api.similar(start.slug) }.getOrNull()?.let {
            similar = it; TitleCache.similar[start.slug] = it
        } }
        try {
            val items = AnimeSources.episodes(start).ifEmpty { Downloads.episodes(start.id).orEmpty() }
            episodes = items
            if (items.isEmpty()) degraded = true
            else {
                TitleCache.episodes[start.slug] = items
                if (start.id > 0 && items.all { it.id < 0 }) degraded = true
                val current = detail?.title ?: start
                Store.rememberEpisodeIds(current, items)
                val target = items[nextIndex(current, items)]
                fun apply(players: List<Player>) {
                    val choices = PlaybackChoices.options(players.filter(AnimeSources::supported))
                    options = choices
                    TitleCache.teams[start.slug] = choices
                    team = Store.playbackOption(current, choices)?.team?.id
                        ?: team?.takeIf { id -> choices.any { it.team.id == id } }
                        ?: choices.firstOrNull()?.team?.id
                }
                val base = AnimeSources.players(current, target, includeExternal = false)
                apply(base)
                if (base.none(AnimeSources::supported) && items.none { Downloads.offlinePlayer(it.id) != null }) degraded = true
                if (base.isNotEmpty() && (base.none { it.isExternalEmbed } || base.all { it.source == "shiki" })) {
                    apply(base + AnimeSources.additional(current, target, includeShiki = base.none { it.source == "shiki" }))
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            episodes = Downloads.episodes(start.id) ?: episodes
            error = e.message ?: "Не удалось загрузить серии"
            degraded = true
        }
    }

    LaunchedEffect(start.slug, title.shikiId, title.malId, degraded, attempt) {
        if (degraded) {
            val current = SourceIds.catalogSource(start.slug)
            val known = Store.catalogAliases(title).associateBy { SourceIds.catalogSource(it.slug) }
            alternatives = coroutineScope {
                MobileCatalogSources.filterNot { it.first == current }.map { (source, _) ->
                    async { AnimeSources.catalogAlternative(title, source) ?: known[source] }
                }.awaitAll().filterNotNull()
            }
        }
    }

    fun play(ep: Episode, startAt: Double? = null) { nav.play(PlayerRoute(title, ep.id, team, startAt = startAt)) }
    fun download(items: List<Episode>) = Downloads.enqueue(title, list, items, team) {
        Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
    }
    fun share() {
        val url = detail?.sourceUrl ?: if (title.id > 0) "https://anilib.me/ru/anime/${title.slug}"
            else "anixq://title/${android.net.Uri.encode(title.slug)}"
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "${title.title} — $url"), null))
    }

    noteEpisode?.let { episode ->
        val notes = ru.qmods.anixq.mobile.data.Notes
        TextDialog("Заметка к серии ${episode.number}", notes.get(title.id).episodes[episode.number].orEmpty(),
            "Что запомнилось", { noteEpisode = null }) {
            notes.setEpisode(title.id, episode.number, it)
            noteEpisode = null
        }
    }
    if (showBookmark) AlertDialog(
        onDismissRequest = { showBookmark = false },
        title = { Text("Добавить в закладки") },
        containerColor = Film.panel,
        titleContentColor = Film.paper,
        text = {
            Column {
                Bookmark.entries.forEach { entry ->
                    TextButton({ Store.setBookmark(title, entry); showBookmark = false }) {
                        Text(entry.title, color = Film.paper)
                    }
                }
                if (bookmark != null) TextButton({ Store.setBookmark(title, null); showBookmark = false }) {
                    Text("Убрать закладку", color = Film.ticket)
                }
            }
        },
        confirmButton = { TextButton({ showBookmark = false }) { Text("Закрыть", color = Film.paper) } },
    )

    val orbit = Looks.design == Looks.Design.ORBIT
    var section by rememberSaveable(start.slug, orbit) { mutableStateOf(if (orbit) "episodes" else "about") }
    val hasDiscover = related.isNotEmpty() || similar.isNotEmpty()
    val episodesTab = section == "episodes"
    val discoverTab = orbit && section == "discover" && hasDiscover
    var audioExpanded by rememberSaveable(start.slug) { mutableStateOf(false) }
    val summaryScroll = rememberLazyListState()
    val episodeScroll = rememberLazyListState()
    val discoverScroll = rememberLazyListState()
    // Ranges below index the actual episodes; many sources don't supply season metadata.
    var indexPage by rememberSaveable(start.slug) { mutableIntStateOf(-1) }
    val showIndex = !orbit && list.size > 24
    val currentPage = (if (indexPage < 0) idx / 24 else indexPage).coerceIn(0, list.lastIndex.coerceAtLeast(0) / 24)
    val visibleEpisodes = if (showIndex) list.drop(currentPage * 24).take(24) else list
    val scroll = when { episodesTab -> episodeScroll; discoverTab -> discoverScroll; else -> summaryScroll }
    val actions: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                val resume = next?.let { Store.resumeEpisode(title, it) }
                val watchLabel = when {
                    next == null -> "К сериям"
                    resume != null -> "Продолжить"
                    else -> "Смотреть"
                }
                Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Film.ticket)
                    .clickable(role = Role.Button) { if (next != null) play(next) else section = "episodes" }
                    .heightIn(min = 48.dp).padding(horizontal = 13.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayArrow, null, tint = Film.ink)
                    Column {
                        Text(watchLabel, color = Film.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        next?.let { Text("Серия ${it.number}" + (resume?.let { pos -> " · ${fmt(pos)}" } ?: ""),
                            fontSize = 11.sp, color = Film.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                androidx.compose.material3.IconButton({ showBookmark = true }, Modifier.size(48.dp)) {
                    Icon(if (bookmark == null) Icons.Default.BookmarkBorder else Icons.Default.Bookmark,
                        if (bookmark == null) "Добавить в закладки" else "Изменить закладку", tint = Film.paper)
                }
                if (list.isNotEmpty()) Box {
                    androidx.compose.material3.IconButton({ showDownload = true }, Modifier.size(48.dp)) {
                        Icon(Icons.Default.Download, "Скачать серии", tint = Film.paper)
                    }
                    DropdownMenu(showDownload, { showDownload = false }, containerColor = Film.panel) {
                        listOf("Следующие три" to list.drop(idx).take(3), "Все серии" to list).forEach { (label, batch) ->
                            DropdownMenuItem(text = { Text(label, color = Film.paper) }, onClick = {
                                showDownload = false
                                download(batch)
                            })
                        }
                    }
                }
            }
    }
    GlassBackdrop(modifier = Modifier.fillMaxSize().background(Film.canvas), content = {
        LazyColumn(Modifier.fillMaxSize().background(Film.canvas), state = scroll,
            contentPadding = PaddingValues(bottom = (if (orbit) 24.dp else 112.dp) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            item("hero") {
                val source = playbackSourceLabel(SourceIds.catalogSource(start.slug))
                if (orbit) OrbitTitleCover(title, source) else LumenTitleCover(title, detail?.background, source)
            }
            if (orbit) item("orbit-actions") {
                Box(Modifier.padding(horizontal = Film.edge, vertical = 4.dp)
                    .clip(RoundedCornerShape(26.dp)).background(Film.panel)) { actions() }
            }
            item("tabs") {
                val episodeLabel = if (list.isEmpty()) "Серии" else "Серии · ${list.size}"
                if (orbit) {
                    val tabs = listOf("episodes" to episodeLabel, "about" to "О тайтле") +
                        if (hasDiscover) listOf("discover" to "Ещё") else emptyList()
                    EditionSegments(tabs, if (section == "discover" && !hasDiscover) "about" else section) { section = it }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaAction("Обзор", { section = "about" }, Modifier.weight(1f), filled = !episodesTab)
                        CinemaAction(episodeLabel, { section = "episodes" }, Modifier.weight(1f), filled = episodesTab)
                    }
                }
            }
            if (degraded) item("alternatives") {
                Column(Modifier.padding(horizontal = Film.edge, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CinemaLabel(when {
                        alternatives == null -> "Ищем этот тайтл в других каталогах…"
                        alternatives.isNullOrEmpty() -> "Других совпадающих карточек пока нет"
                        else -> "Доступные карточки в других каталогах"
                    })
                    alternatives.orEmpty().forEach { alternative ->
                        CinemaRow(playbackSourceLabel(SourceIds.catalogSource(alternative.slug)), alternative.title, Icons.Default.SwapHoriz,
                            { route.openCatalogTitle(alternative) })
                    }
                }
            }
            if (last != null && list.isNotEmpty() && list.none { YummyAnime.sameNumber(it.number, last.ep) }) {
                item("saved") { CinemaLabel("Позиция серии ${last.ep} сохранена. В этом каталоге серии пока нет.", Modifier.padding(Film.edge)) }
            }
            if (!ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn) item("yummy-sign-in") {
                Box(Modifier.padding(horizontal = Film.edge, vertical = 5.dp)) {
                    CinemaRow("Вход в YummyAnime", "Для озвучек, доступных после входа", Icons.Default.PersonAdd, { nav.push(AdvancedSettingsRoute) })
                }
            }
            if ((!orbit || episodesTab) && options.isNotEmpty()) item("audio") {
                val selected = options.firstOrNull { it.team.id == team } ?: options.first()
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Box(Modifier.padding(horizontal = Film.edge)) {
                        CinemaRow("Звук и источник", "${selected.dubLabel} · ${selected.sourceLabel}",
                            Icons.Default.Headphones, { audioExpanded = !audioExpanded })
                    }
                    if (audioExpanded) PlaybackSelector(options, team) { option ->
                        team = option.team.id
                        Store.setPlaybackOption(title, option)
                        Store.useDub(option.team.name)
                    }
                }
            }
            if (episodesTab) {
                item("episodes-title") { CinemaHeading("Серии", Modifier.padding(Film.edge), 27) }
                if (episodes == null || error != null || list.isEmpty()) item("episodes-status") {
                    CinemaStatus(error ?: if (episodes != null) "Серии пока недоступны" else null,
                        loading = episodes == null && error == null,
                        action = if (error != null || episodes != null && list.isEmpty()) ({ attempt++ }) else null)
                }
                if (showIndex) item("episode-index") {
                    LazyRow(contentPadding = PaddingValues(horizontal = Film.edge),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items((list.size + 23) / 24) { page ->
                            val span = "${list[page * 24].number}–${list[minOf(list.lastIndex, page * 24 + 23)].number}"
                            CinemaAction(span, { indexPage = page }, filled = page == currentPage)
                        }
                    }
                }
                items(visibleEpisodes, key = { "episode-${it.id}" }) { ep ->
                    val saved = downloads[ep.id]
                    val progress = remember(title, ep, version) { Store.episodeProgress(title, ep) }
                    Row(Modifier.padding(horizontal = Film.edge, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(if (orbit) 18.dp else 8.dp))
                        .background(if (ep.id == next?.id) Film.raised else if (orbit) Film.panel else Film.canvas)
                        .padding(horizontal = 8.dp, vertical = if (orbit) 9.dp else 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(44.dp).heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(11.dp)).background(if (orbit) Film.ticket.copy(alpha = .12f) else Color.Transparent),
                            contentAlignment = Alignment.Center) {
                            Text(ep.number, color = Film.ticket, fontSize = if (orbit) 17.sp else 19.sp, maxLines = 1)
                        }
                        Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { play(ep) }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val watched = Store.isWatched(title, ep.number)
                            Text(Spoilers.title(ep, watched), color = Film.paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            CinemaLabel(when {
                                saved?.state == Downloads.State.DONE -> "Скачано"
                                saved?.state == Downloads.State.RUNNING -> "Скачивается · ${(saved.progress * 100).toInt()}%"
                                watched -> "Просмотрено"
                                else -> Store.resumeEpisode(title, ep)?.let { "На ${fmt(it)}" }.orEmpty()
                            })
                            if (progress > .01) Box(Modifier.fillMaxWidth().height(3.dp).background(Film.rule)) {
                                Box(Modifier.fillMaxWidth(progress.toFloat()).fillMaxHeight().background(Film.ticket))
                            }
                        }
                        CinemaIcon(Icons.Default.PlayArrow, "Смотреть серию ${ep.number}", { play(ep) })
                        Box {
                            CinemaIcon(Icons.Default.MoreVert, "Действия серии ${ep.number}") { activeEpisode = ep }
                            DropdownMenu(activeEpisode?.id == ep.id, { activeEpisode = null }, containerColor = Film.panel) {
                                fun dismiss() { activeEpisode = null }
                                DropdownMenuItem({ Text("Смотреть с начала", color = Film.paper) }, { dismiss(); play(ep, 0.0) })
                                DropdownMenuItem({ Text("Отметить просмотренной", color = Film.paper) }, { dismiss(); Store.markWatched(title, ep) })
                                if (saved == null || saved.state == Downloads.State.FAILED) {
                                    DropdownMenuItem({ Text("Скачать", color = Film.paper) }, { dismiss(); download(listOf(ep)) })
                                } else DropdownMenuItem({ Text("Удалить загрузку", color = Film.paper) }, { dismiss(); Downloads.remove(ep.id) })
                                DropdownMenuItem({ Text("Заметка к серии", color = Film.paper) }, { dismiss(); noteEpisode = ep })
                                if (ep.id > 0) DropdownMenuItem({ Text("Обсуждение серии", color = Film.paper) }, {
                                    dismiss()
                                    nav.push(CommentsRoute(ep.id, "episodes", "${title.title} · серия ${ep.number}"))
                                })
                                if (Store.remoteChannel.isNotEmpty()) DropdownMenuItem({ Text("Смотреть на ТВ", color = Film.paper) }, {
                                    dismiss()
                                    Remote.playOnTv(title, ep.id, team, Store.resumeEpisode(title, ep))
                                    nav.push(RemoteRoute)
                                })
                            }
                        }
                    }
                }
            } else if (!discoverTab) {
                detail?.summary?.takeIf { it.isNotBlank() }?.let { synopsis ->
                    item("synopsis") {
                        Column(Modifier.padding(Film.edge), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CinemaHeading("О тайтле", size = 27)
                            CinemaLabel(detail?.genres.orEmpty().joinToString(" · "), color = Film.ticket)
                            Text(synopsis, color = Film.paper, maxLines = if (expanded) Int.MAX_VALUE else 5,
                                overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
                            TextButton({ expanded = !expanded }) { Text(if (expanded) "Свернуть" else "Читать полностью", color = Film.ticket) }
                        }
                    }
                }
                detail?.sourceUrl?.let { url ->
                    item("source-page") {
                        val online = options.any { it.source == "shiki" }
                        Box(Modifier.padding(horizontal = Film.edge)) {
                            CinemaAction(if (online) "Смотреть на Шикимори" else "Открыть на Шикимори",
                                { openInBrowser(context, if (online) "$url/watch" else url) })
                        }
                    }
                }
                if (list.size > 1 && options.size > 1) item("compare-dubs") {
                    DubCompareSection(title, list, team) { id ->
                        options.firstOrNull { it.team.id == id }?.let {
                            team = id
                            Store.setPlaybackOption(title, it)
                            Store.useDub(it.team.name)
                        }
                    }
                }
                item("notes") { NotesCard(title) }
                title.shikiId?.let { id ->
                    item("rating") { ShikiRateCard(id, list.size) }
                    item("franchise") {
                        Box(Modifier.padding(horizontal = Film.edge)) {
                            CinemaRow("Порядок просмотра", null, Icons.Default.AccountTree, { nav.push(FranchiseMapRoute(id, title.title)) })
                        }
                    }
                    item("videos") { VideosShelf(id) }
                    item("people") { PeopleShelves(id, nav) }
                }
                if (title.id > 0) item("comments") { CommentsPreview(title, nav) }
            }
            if (discoverTab || (!orbit && !episodesTab)) {
                for ((label, cards) in listOf("Другие части" to related.map { it.first }, "Похожие тайтлы" to similar)) {
                    if (cards.isNotEmpty()) item(label) {
                        CinemaHeading(label, Modifier.padding(Film.edge), 26)
                        LazyRow(contentPadding = PaddingValues(horizontal = Film.edge), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            items(cards, key = { it.id }) { card -> CinemaPoster(card, Modifier.width(116.dp)) { nav.open(card) } }
                        }
                    }
                }
            }
        }
    }, overlay = {
        Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            GlassSurface(radius = 24.dp) {
                androidx.compose.material3.IconButton(nav::pop, Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Film.paper)
                }
            }
            GlassSurface(radius = 24.dp) {
                androidx.compose.material3.IconButton(::share, Modifier.size(48.dp)) {
                    Icon(Icons.Default.Share, "Поделиться", tint = Film.paper)
                }
            }
        }
        if (!orbit) GlassSurface(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = 570.dp).fillMaxWidth(), radius = 28.dp) {
            actions()
        }
    })
}
