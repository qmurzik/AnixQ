package ru.qmods.anixq.mobile.ui

import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Delete
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.SourceIds
import ru.qmods.anixq.tv.data.CatalogQuery
import ru.qmods.anixq.tv.data.CatalogSort
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Remote
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.PlaybackChoices
import ru.qmods.anixq.tv.data.TeamOption
import ru.qmods.anixq.tv.data.Title

/** What a title page loaded, so going back to it (e.g. after the player) is instant. */
object TitleCache {
    val detail = HashMap<String, Detail>()
    val episodes = HashMap<String, List<Episode>>()
    val teams = HashMap<String, List<TeamOption>>()
    val related = HashMap<String, List<Pair<Title, String>>>()
    val similar = HashMap<String, List<Title>>()
}

/** Which episode the big button starts (same rule as the TV and iPhone). */
fun nextIndex(title: Title, eps: List<Episode>): Int {
    if (eps.isEmpty()) return 0
    val last = PlaybackHistory.lastEntry(title)
    val i = last?.let { e -> eps.indexOfFirst { it.id == e.episodeId }.takeIf { it >= 0 } ?: eps.indexOfFirst { ru.qmods.anixq.tv.data.sources.YummyAnime.sameNumber(it.number, e.ep) }.takeIf { it >= 0 } }
    if (last != null && i != null) {
        val done = last.progress > 0.92 || Store.episodeProgress(title, eps[i]) > 0.92
        return if (done && i + 1 < eps.size) i + 1 else i
    }
    return eps.indexOfFirst { !Store.isWatched(title, it.number) }.takeIf { it >= 0 } ?: 0
}

private fun teamLabel(o: TeamOption) = o.label

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TitleScreen(nav: Nav, route: TitleRoute) {
    val start = route.catalogTitle
    val context = LocalContext.current
    val version by Store.version.collectAsState()
    var detail by remember(start.slug) { mutableStateOf(TitleCache.detail[start.slug]) }
    var episodes by remember(start.slug) { mutableStateOf(TitleCache.episodes[start.slug]) }
    var teams by remember(start.slug) { mutableStateOf(TitleCache.teams[start.slug] ?: emptyList()) }
    var teamId by remember(start.slug) { mutableStateOf(PlaybackHistory.lastEntry(start)?.teamId) }
    var error by remember(start.slug) { mutableStateOf<String?>(null) }
    var related by remember(start.slug) { mutableStateOf(TitleCache.related[start.slug] ?: emptyList()) }
    var similar by remember(start.slug) { mutableStateOf(TitleCache.similar[start.slug] ?: emptyList()) }
    var expanded by remember(start.slug) { mutableStateOf(false) }
    var bookmarkMenu by remember(start.slug) { mutableStateOf(false) }
    var allEpisodes by remember(start.slug) { mutableStateOf(false) }
    var epMenu by remember(start.slug) { mutableStateOf<Episode?>(null) }
    var noteEp by remember(start.slug) { mutableStateOf<Episode?>(null) }
    var reload by remember(start.slug) { mutableStateOf(0) }
    val title = detail?.title?.let { d -> d.copy(cover = d.cover ?: start.cover, coverThumb = d.coverThumb ?: start.coverThumb) } ?: start
    var catalogDegraded by remember(start.slug) { mutableStateOf(false) }
    var playbackUnavailable by remember(start.slug) { mutableStateOf(false) }
    var alternatives by remember(start.slug, reload) { mutableStateOf<List<Title>?>(null) }
    var franchise by remember(start.slug) { mutableStateOf<List<Pair<ru.qmods.anixq.tv.data.Franchise.Node, Title>>>(emptyList()) }
    LaunchedEffect(title.shikiId) {
        val sid = title.shikiId ?: return@LaunchedEffect
        val nodes = ru.qmods.anixq.tv.data.Franchise.nodes(sid)
        val main = nodes.filter { it.isMain }
        val shown = if (main.size >= 2) main else nodes
        franchise = kotlinx.coroutines.coroutineScope {
            shown.map { n -> async { ru.qmods.anixq.tv.data.Franchise.title(n)?.let { n to it } } }.mapNotNull { it.await() }
        }
    }
    val hasTv = Store.remoteChannel.isNotEmpty()

    var sourceGenres by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(start.slug) {
        val source = SourceIds.catalogSource(start.slug)
        sourceGenres = runCatching { Api.genres(source).associate { it.second.lowercase() to it.first } }.getOrDefault(emptyMap())
    }
    LaunchedEffect(Unit) { runCatching { GenreIds.load() } }
    LaunchedEffect(start.slug, reload) {
        error = null
        catalogDegraded = false
        playbackUnavailable = false
        launch { runCatching { Api.related(start.slug) }.getOrNull()?.filter { it.first.id != start.id }?.let { related = it; TitleCache.related[start.slug] = it } }
        launch { runCatching { Api.similar(start.slug) }.getOrNull()?.let { similar = it; TitleCache.similar[start.slug] = it } }
        launch {
            try {
                val loaded = AnimeSources.detail(start)
                PlaybackHistory.remember(loaded.title, loaded.genres)
                detail = loaded
                TitleCache.detail[start.slug] = loaded
                if (PlaybackHistory.canRecord(loaded.title)) mediaPrefs(context).edit()
                    .putString("summary:"+start.slug, loaded.summary?.take(1600)).apply()
                if (start.id > 0 && loaded.sourceUrl != null) catalogDegraded = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                catalogDegraded = true
            }
        }
        try {
            val downloads = ru.qmods.anixq.mobile.data.Downloads
            val eps = AnimeSources.episodes(start).ifEmpty { downloads.episodes(start.id).orEmpty() }
            episodes = eps
            if (eps.isNotEmpty()) {
                TitleCache.episodes[start.slug] = eps
                Store.rememberEpisodeIds(title, eps)
            }
            if (eps.isEmpty()) {
                playbackUnavailable = true
                return@LaunchedEffect
            }
            if (start.id > 0 && eps.all { it.id < 0 }) catalogDegraded = true
            val target = eps[nextIndex(start, eps)]
            val sources = AnimeSources
            val base = sources.players(start, target, includeExternal = false)
            fun showTeams(players: List<ru.qmods.anixq.tv.data.Player>) {
                val options = PlaybackChoices.options(players.filter(sources::supported))
                teams = options
                playbackUnavailable = options.isEmpty() && eps.none { downloads.offlinePlayer(it.id) != null }
                TitleCache.teams[start.slug] = options
                teamId = Store.playbackOption(start, options)?.team?.id
                    ?: teamId?.takeIf { id -> options.any { it.team.id == id } }
                    ?: options.firstOrNull { option -> Store.dubs.any { PlaybackChoices.sameDub(it, option.team.name) } }?.team?.id
                    ?: options.firstOrNull()?.team?.id
            }
            showTeams(base)
            if (base.any(sources::supported) && (base.none { it.isExternalEmbed } || base.all { it.source == "shiki" })) {
                val extra = sources.additional(start, target, includeShiki = base.none { it.source == "shiki" })
                if (extra.isNotEmpty()) showTeams(base + extra)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (episodes.isNullOrEmpty()) episodes = ru.qmods.anixq.mobile.data.Downloads.episodes(start.id)
            if (episodes.isNullOrEmpty()) error = e.message ?: "Ошибка загрузки"
            playbackUnavailable = true
        }
    }

    val needsAlternative = catalogDegraded || playbackUnavailable
    LaunchedEffect(start.slug, needsAlternative, reload, title.shikiId, title.malId) {
        if (!needsAlternative) return@LaunchedEffect
        val currentSource = SourceIds.catalogSource(start.slug)
        val known = Store.catalogAliases(title).associateBy { SourceIds.catalogSource(it.slug) }
        alternatives = kotlinx.coroutines.coroutineScope {
            MobileCatalogSources.filterNot { it.first == currentSource }.map { (source, _) ->
                async { AnimeSources.catalogAlternative(title, source) ?: known[source] }
            }.mapNotNull { it.await() }
        }
    }

    val eps = episodes.orEmpty()
    val historyRevision by PlaybackHistory.revision.collectAsState()
    val idx = remember(version, historyRevision, title, episodes) { nextIndex(title, eps) }
    val bookmark = remember(version) { Store.bookmark(start.slug) }
    val team = teams.firstOrNull { it.team.id == teamId }
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 900 } }
    fun play(i: Int) { eps.getOrNull(i)?.let { ep -> nav.play(PlayerRoute(title, ep.id, teamId)) } }
    val playLabel = when {
        eps.isEmpty() -> if (error != null) "Не удалось загрузить" else if (episodes == null) "Загрузка" else "Нет серий"
        Store.resumeEpisode(title, eps[idx]) != null -> "Продолжить · серия ${eps[idx].number}"
        eps.size == 1 -> "Смотреть"
        else -> "Смотреть · серия ${eps[idx].number}"
    }

    Box(Modifier.fillMaxSize().background(Pal.bg)) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "header") {
                Box(Modifier.fillMaxWidth().height(520.dp).sharedPoster(start.id)) {
                    val bg = detail?.background
                    if (bg != null) Img(bg, Modifier.fillMaxSize())
                    else Img(title.poster, Modifier.fillMaxSize().blur(18.dp), alpha = 0.8f)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent, 0.72f to Pal.bg.copy(alpha = 0.8f), 1f to Pal.bg)))
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (bg == null) PosterImage(title.poster, Modifier.width(130.dp).shadow(16.dp, RoundedCornerShape(12.dp)))
                        Text(title.title, fontSize = 28.sp, fontWeight = FontWeight.Black, lineHeight = 32.sp, textAlign = TextAlign.Center, maxLines = 3,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            title.rating?.takeIf { it > 0 }?.let { item { MetaChip("%.1f".format(it), Icons.Default.Star, Pal.gold) } }
                            title.typeLabel?.let { item { MetaChip(it) } }
                            title.year?.let { item { MetaChip(it.toString()) } }
                            if (eps.isNotEmpty()) item { MetaChip("${eps.size} эп.", Icons.Default.Movie) }
                            if (title.isOngoing) item { MetaChip("Онгоинг", Icons.Default.Sensors, Pal.green) }
                            title.age?.let { item { MetaChip(it) } }
                        }
                        Row(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp).widthIn(max = 560.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrimaryButton(Modifier.weight(1f), enabled = eps.isNotEmpty() && team != null, onClick = { play(idx) }) {
                                if (episodes == null) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                else Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                                Text(" $playLabel", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box {
                                GlassButton(if (bookmark != null) Icons.Default.Check else Icons.Default.Add, "В закладки") { bookmarkMenu = true }
                                BookmarkMenu(title, bookmarkMenu) { bookmarkMenu = false }
                            }
                            if (hasTv) GlassButton(Icons.Default.Tv, "Смотреть на ТВ") {
                                eps.getOrNull(idx)?.let { ep ->
                                    Remote.playOnTv(title, ep.id, teamId, Store.resumeEpisode(title, ep))
                                    Toast.makeText(context, "Включаем серию ${ep.number} на телевизоре", Toast.LENGTH_SHORT).show()
                                    nav.push(RemoteRoute)
                                }
                            }
                        }
                        bookmark?.let { b ->
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(b.icon, null, Modifier.size(13.dp), tint = Pal.muted)
                                Text(" ${b.title}", fontSize = 12.sp, color = Pal.muted)
                            }
                        }
                    }
                }
            }
            val away = ru.qmods.anixq.tv.data.Recap.daysAway(title.id)
            val lastE = PlaybackHistory.lastEntry(title)
            if (away != null && lastE != null) item(key = "recap") {
                Row(Modifier.padding(horizontal = 16.dp).padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card).padding(14.dp)) {
                    Icon(Icons.Default.History, null, tint = Pal.pink)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("Давно не смотрели · $away дн.", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Вы остановились на серии ${lastE.ep}" + (lastE.epName.takeIf { it.isNotBlank() && !it.startsWith("Серия") }?.let { " «$it»" } ?: "") +
                            " на ${fmt(lastE.pos)} из ${fmt(lastE.dur)}. Продолжим на 30 секунд раньше, чтобы вспомнить.", fontSize = 13.sp, color = Pal.muted)
                    }
                }
            }
            if (!ru.qmods.anixq.tv.data.sources.YummyAccount.signedIn) item { Text("Aksor доступен без входа, если серия открыта. Для остальных озвучек — вход в YummyAnime в настройках", color = Pal.muted, fontSize = 13.sp, modifier = Modifier.padding(18.dp).clickable { nav.push(SettingsRoute) }) }
            title.episodeInfo?.let { info -> item { Text(info, color = Pal.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) } }
            detail?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                item(key = "about") {
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 18.dp)) {
                        Text(summary, fontSize = 15.sp, lineHeight = 21.sp, color = Pal.muted, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                        Text(if (expanded) "Свернуть" else "Ещё", color = Pal.pink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp).clickable { expanded = !expanded })
                    }
                }
            }
            detail?.genres?.takeIf { it.isNotEmpty() }?.let { genres ->
                item(key = "genres") {
                    LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(genres) { g ->
                            Text(g, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(Pal.cardHi)
                                .clickable {
                                    sourceGenres[g.lowercase()]?.let { id -> nav.push(CatalogRoute(g, CatalogQuery(CatalogSort.POPULAR, genre = id, source = SourceIds.catalogSource(title.slug)))) }
                                }.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
            }
            title.shikiId?.let { sid -> item(key = "shiki") { ShikiRateCard(sid, eps.size) } }
            val shikiUrl = detail?.sourceUrl
            if (shikiUrl != null) item(key = "shiki-page") {
                val online = teams.any { it.source == "shiki" }
                TextButton(onClick = { openInBrowser(context, if (online) "$shikiUrl/watch" else shikiUrl) },
                    modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(if (online) "Смотреть на Шикимори" else "Открыть на Шикимори")
                }
            }
            if (needsAlternative) item(key = "catalog-alternatives") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val found = alternatives
                    Text(when {
                        found == null -> "Ищем эту карточку в других каталогах…"
                        found.isEmpty() -> "Совпадающая карточка в других каталогах не найдена"
                        else -> "Открыть этот тайтл через другой каталог"
                    }, color = Pal.muted, fontSize = 13.sp)
                    found.orEmpty().forEach { candidate ->
                        val label = MobileCatalogSources.first { it.first == SourceIds.catalogSource(candidate.slug) }.second
                        TextButton(onClick = { route.openCatalogTitle(candidate) }) { Text("Открыть в $label") }
                    }
                }
            }
            if (teams.isNotEmpty()) item(key = "playback") {
                PlaybackSelector(teams, teamId) { option ->
                    teamId = option.team.id; Store.setPlaybackOption(title, option); Store.useDub(option.team.name)
                }
            }
            item(key = "episodes") {
                Column(Modifier.padding(top = 26.dp)) {
                    SectionHeader("Серии", if (eps.size > 6) "Все ${eps.size}" else null) { allEpisodes = true }
                    val last = PlaybackHistory.lastEntry(title)
                    if (last != null && eps.isNotEmpty() && eps.none {
                            ru.qmods.anixq.tv.data.sources.YummyAnime.sameNumber(it.number, last.ep)
                        }) {
                        Text("Позиция серии ${last.ep} сохранена. В этом каталоге серии пока нет.",
                            color = Pal.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    val downloads by ru.qmods.anixq.mobile.data.Downloads.items.collectAsState()
                    var dlMenu by remember { mutableStateOf(false) }
                    fun download(list: List<Episode>) = ru.qmods.anixq.mobile.data.Downloads.enqueue(title, eps, list, teamId) {
                        Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                    }
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (eps.isNotEmpty()) Box(Modifier.padding(start = 8.dp)) {
                        val saved = downloads.values.count { it.title.id == title.id }
                        Row(Modifier.clip(CircleShape).background(Pal.cardHi).clickable { dlMenu = true }.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Download, "Скачать", Modifier.size(16.dp))
                            if (saved > 0) Text(" $saved", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        DropdownMenu(dlMenu, { dlMenu = false }, containerColor = Pal.cardHi) {
                            DropdownMenuItem({ Text("Скачать непросмотренные") }, onClick = { dlMenu = false
                                download(eps.filter { !Store.isWatched(title, it.number) }.take(30)) })
                            DropdownMenuItem({ Text("Скачать следующие 3") }, onClick = { dlMenu = false; download(eps.drop(idx).take(3)) })
                            DropdownMenuItem({ Text("Скачать все серии") }, onClick = { dlMenu = false; download(eps) })
                            if (saved > 0) DropdownMenuItem({ Text("Удалить скачанные", color = Pal.red) }, onClick = { dlMenu = false
                                ru.qmods.anixq.mobile.data.Downloads.removeTitle(title.id) })
                        }
                    }
                    }
                    Spacer(Modifier.height(12.dp))
                    when {
                        episodes == null && error == null -> Loading(Modifier.fillMaxWidth().height(120.dp))
                        eps.isEmpty() && error != null -> ErrorState(error!!) { reload++ }
                        eps.isEmpty() -> Text("Серий пока нет", color = Pal.muted, modifier = Modifier.padding(horizontal = 16.dp))
                        else -> {
                            val row = rememberLazyListState(initialFirstVisibleItemIndex = (idx - 1).coerceAtLeast(0))
                            LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(eps, key = { _, e -> e.id }) { i, ep ->
                                    Box {
                                        EpisodeCard(ep, detail?.background ?: title.poster, Store.episodeProgress(title, ep).toFloat(), Store.isWatched(title, ep.number),
                                            downloads[ep.id]?.takeUnless { it.state == ru.qmods.anixq.mobile.data.Downloads.State.FAILED }?.let { if (it.state == ru.qmods.anixq.mobile.data.Downloads.State.DONE) 1f else it.progress.coerceAtLeast(0.01f) },
                                            Modifier.combinedClickable(onClick = { play(i) }, onLongClick = { epMenu = ep }))
                                        DropdownMenu(epMenu == ep, { epMenu = null }, containerColor = Pal.cardHi) {
                                            if (hasTv) DropdownMenuItem({ Text("Смотреть на ТВ") }, leadingIcon = { Icon(Icons.Default.Tv, null) }, onClick = {
                                                epMenu = null; Remote.playOnTv(title, ep.id, teamId, Store.resumeEpisode(title, ep)); nav.push(RemoteRoute)
                                            })
                                            if (!Store.isWatched(title, ep.number)) DropdownMenuItem({ Text("Отметить просмотренной") },
                                                leadingIcon = { Icon(Icons.Default.CheckCircle, null) }, onClick = { epMenu = null; Store.markWatched(title, ep) })
                                            DropdownMenuItem({ Text("Смотреть с начала") }, leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                                onClick = { epMenu = null; nav.play(PlayerRoute(title, ep.id, teamId, startAt = 0.0)) })
                                            val status = downloads[ep.id]?.state
                                            val downloadFailed = status == ru.qmods.anixq.mobile.data.Downloads.State.FAILED
                                            if (status == null || downloadFailed) DropdownMenuItem({ Text(if (downloadFailed) "Повторить скачивание" else "Скачать серию") }, leadingIcon = { Icon(Icons.Default.Download, null) },
                                                onClick = { epMenu = null; download(listOf(ep)) })
                                            if (status != null) DropdownMenuItem({ Text("Удалить загрузку") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                                                onClick = { epMenu = null; ru.qmods.anixq.mobile.data.Downloads.remove(ep.id) })
                                            DropdownMenuItem({ Text("Заметка к серии") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                                onClick = { epMenu = null; noteEp = ep })
                                            if (ep.id > 0) DropdownMenuItem({ Text("Обсуждение серии") }, leadingIcon = { Icon(Icons.Default.ChatBubbleOutline, null) },
                                                onClick = { epMenu = null; nav.push(CommentsRoute(ep.id, "episodes", "${title.title} · серия ${ep.number}")) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (eps.size > 1 && teams.size > 1) item(key = "dubs") {
                DubCompareSection(title, eps, teamId) { id -> teams.firstOrNull { it.team.id == id }?.let { o -> teamId = o.team.id; Store.useDub(o.team.name) } }
            }
            item(key = "notes") { NotesCard(title) }
            if (franchise.size > 1) item(key = "franchise") {
                Column(Modifier.padding(top = 26.dp)) {
                    SectionHeader("Порядок просмотра", "Карта") { title.shikiId?.let { nav.push(FranchiseMapRoute(it, title.title)) } }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(franchise, key = { _, f -> "f" + f.second.id }) { i, (node, t) ->
                            val here = t.id == title.id
                            PosterCard(t, Modifier.width(118.dp), subtitle = if (here) "▶ Вы здесь" else "${i + 1} · " + listOfNotNull(node.kind, node.year?.toString()).joinToString(" ")) {
                                if (!here) nav.open(t)
                            }
                        }
                    }
                }
            }
            if (related.isNotEmpty()) item(key = "related") {
                Column(Modifier.padding(top = 26.dp)) {
                    SectionHeader("Связанные")
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(related, key = { it.first.id }) { (t, kind) -> PosterCard(t, Modifier.width(118.dp), subtitle = kind) { nav.open(t) } }
                    }
                }
            }
            title.shikiId?.let { sid ->
                item(key = "videos") { VideosShelf(sid) }
                item(key = "people") { PeopleShelves(sid, nav) }
            }
            item(key = "similar") { Shelf("Похожие", similar) { nav.open(it) } }
            if (title.id > 0) item(key = "comments") { CommentsPreview(title, nav) }
        }

        // Floating bar: round buttons over the art; a solid bar with the name once scrolled.
        Box(Modifier.fillMaxWidth().then(if (scrolled) Modifier.background(Pal.bg.copy(alpha = 0.96f)) else Modifier).statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp)) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", Modifier.align(Alignment.CenterStart)) { nav.pop() }
            AnimatedVisibility(scrolled, Modifier.align(Alignment.Center).padding(horizontal = 52.dp), enter = fadeIn(), exit = fadeOut()) {
                Text(title.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            CircleButton(Icons.Default.Share, "Поделиться", Modifier.align(Alignment.CenterEnd)) {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "${title.title} — ${if (SourceIds.isShiki(title.slug)) "https://shikimori.io/animes/${title.shikiId}" else "https://anilib.me/ru/anime/${title.slug}"}"), null))
            }
        }
    }

    noteEp?.let { ep ->
        TextDialog("Заметка к серии ${ep.number}", ru.qmods.anixq.mobile.data.Notes.get(title.id).episodes[ep.number] ?: "", "Что запомнилось", { noteEp = null }) {
            ru.qmods.anixq.mobile.data.Notes.setEpisode(title.id, ep.number, it); noteEp = null
        }
    }

    if (allEpisodes) ModalBottomSheet({ allEpisodes = false }, containerColor = Pal.card) {
        Text("Серии", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn(Modifier.navigationBarsPadding(), rememberLazyListState((idx - 2).coerceAtLeast(0))) {
            itemsIndexed(eps, key = { _, e -> e.id }) { i, ep ->
                val p = Store.progress(ep.id)
                Row(Modifier.fillMaxWidth().clickable { allEpisodes = false; play(i) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ep.number, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp), color = if (i == idx) Pal.pink else Pal.text)
                    Column(Modifier.weight(1f)) {
                        Text(ru.qmods.anixq.tv.data.Spoilers.title(title.id, ep), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p > 0.02) ProgressLine(p.toFloat(), Modifier.padding(top = 6.dp), 3.dp)
                    }
                    if (Store.isWatched(title, ep.number)) Icon(Icons.Default.CheckCircle, null, Modifier.padding(start = 8.dp).size(20.dp), tint = Pal.muted)
                }
                HorizontalDivider(Modifier.padding(start = 64.dp), thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
            }
        }
    }
}

private fun scopeGenre(name: String): Int? = GenreIds.byName[name.lowercase()]

/** Genre names → ids (from the catalog constants), so genre chips on a title page open the catalog. */
object GenreIds {
    var byName: Map<String, Int> = emptyMap()
    suspend fun load() { if (byName.isEmpty()) byName = Api.genres().associate { it.second.lowercase() to it.first } }
}

@Composable
fun EpisodeCard(ep: Episode, image: String?, progress: Float, watched: Boolean, saved: Float? = null, modifier: Modifier = Modifier) {
    Column(Modifier.width(200.dp)) {
        Box(modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(10.dp)).background(Pal.card)) {
            Img(image, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (watched) 0.55f else 0.3f)))
            Text(ep.number, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
            if (progress > 0.02f && progress < 0.95f) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Color.White))
            }
            // Saved on the phone: a filled badge; still downloading: a progress ring.
            if (saved != null) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center) {
                if (saved >= 1f) Icon(Icons.Default.DownloadDone, "Скачано", Modifier.size(15.dp), tint = Pal.green)
                else CircularProgressIndicator(progress = { saved }, Modifier.size(16.dp), color = Pal.pink, strokeWidth = 2.dp)
            }
            if (watched) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.CheckCircle, "Просмотрено", Modifier.size(20.dp), tint = Pal.pink)
            }
        }
        Text(ru.qmods.anixq.tv.data.Spoilers.title(ep, watched), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (watched) Pal.muted else Pal.text, modifier = Modifier.padding(top = 6.dp))
    }
}
