package ru.qmods.anixq.tv.ui.panorama

import ru.qmods.anixq.tv.data.playbackSourceLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.YummyAccount
import ru.qmods.anixq.tv.ui.rememberTvTitleData
import ru.qmods.anixq.tv.ui.TvCatalogFallback
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

@Composable
fun PanoramaTitle(nav: Nav, start: Title) {
    var attempt by remember(start.slug) { mutableIntStateOf(0) }
    val data = rememberTvTitleData(start, attempt)
    PanoramaTitleContent(nav, start, data) { attempt++ }
}

/** Pure presentation entry also used by offline Compose render fixtures. Production passes the live loader above. */
@Composable
internal fun PanoramaTitleContent(nav: Nav, start: Title, data: TvTitleData, onRetry: () -> Unit = {}) {
    val version by Store.version.collectAsState()
    val aperture = LocalCrystal.current
    val detail = data.detail
    val episodes = data.episodes
    val options = data.options
    val related = data.related
    val similar = data.similar
    val loading = data.loading
    val error = data.error
    var teamId by remember(start.slug) { mutableStateOf(Store.lastEntry(start)?.teamId) }
    LaunchedEffect(start.slug, options) {
        teamId = Store.playbackOption(start, options)?.team?.id ?: teamId?.takeIf { id -> options.any { it.team.id == id } }
            ?: options.firstOrNull { option -> Store.dubs.any { PlaybackChoices.sameDub(it, option.team.name) } }?.team?.id
            ?: options.firstOrNull()?.team?.id
    }
    val title = detail?.title ?: start
    var franchise by remember(start.slug) { mutableStateOf<List<Title>>(emptyList()) }
    var picker by remember(start.slug) { mutableStateOf<String?>(null) }
    var menuEpisode by remember(start.slug) { mutableStateOf<Episode?>(null) }
    val focusScope = "panorama:title:${start.id}"
    LaunchedEffect(title.shikiId) {
        title.shikiId?.let { id ->
            try {
                val nodes = Franchise.nodes(id)
                val main = nodes.filter { it.isMain }.ifEmpty { nodes }
                franchise = coroutineScope { main.map { node -> async { Franchise.title(node) } }.mapNotNull { it.await() } }
            } catch(e: CancellationException) { throw e } catch(_: Exception) { }
        }
    }
    val plan = remember(episodes, version) { episodes?.let { resumePlan(title, it) } }
    val bookmark = remember(version) { Store.bookmark(start.slug) }
    val selected = options.firstOrNull { it.team.id == teamId } ?: options.firstOrNull()
    val sources = PlaybackChoices.sources(options)
    val balancers = PlaybackChoices.balancers(options, selected)
    val voices = PlaybackChoices.dubs(options, selected)
    fun choose(option: TeamOption) { teamId = option.team.id; Store.setPlaybackOption(title, option); Store.useDub(option.team.name) }
    val scroll = rememberLazyListState()
    ApertureScene(detail?.background ?: title.poster, enabled = aperture, titleScene = true) {
    LazyColumn(state = scroll, modifier = Modifier.fillMaxSize().then(if (aperture) Modifier else Modifier.background(P.bg)).testTag("panorama-title"), contentPadding = PaddingValues(bottom = 50.dp)) {
        item("hero") {
            if (aperture) Box(Modifier.fillMaxWidth().heightIn(min = 420.dp)) {
                    Column(Modifier.fillMaxWidth().padding(start = 52.dp, end = 52.dp, top = 28.dp, bottom = 36.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            PButton("Назад", Icons.AutoMirrored.Rounded.ArrowBack, modifier = Modifier.testTag("panorama-title-back")) { nav.pop() }
                            Text(playbackSourceLabel(ru.qmods.anixq.tv.data.sources.SourceIds.catalogSource(title.slug)), color = P.muted,
                                fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 18.dp))
                            TvGlassMaterial(radius = 22.dp, clear = true) {
                                Box(Modifier.padding(horizontal = 16.dp, vertical = 7.dp)) { PClock() }
                            }
                        }
                        Column(Modifier.fillMaxWidth(.66f).padding(top = 24.dp)) {
                            val status = when(title.statusId) { 1 -> "Онгоинг"; 2 -> "Завершено"; 3 -> "Скоро"; else -> "Аниме" }
                            Text(title.title, color = P.ink, fontSize = 47.sp, lineHeight = 52.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            (title.name ?: title.engName)?.takeIf { it.isNotBlank() && it != title.title }?.let {
                                Text(it, color = P.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                            }
                            Row(Modifier.padding(top = 15.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                title.rating?.takeIf { it > 0 }?.let { Text("★ %.1f".format(it), color = P.accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
                                Text(listOfNotNull(status, title.year?.toString(), title.typeLabel, title.episodeInfo, title.age).joinToString("  ·  "),
                                    color = P.ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            detail?.genres?.takeIf { it.isNotEmpty() }?.let {
                                Text(it.take(5).joinToString(", "), color = P.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                            }
                            detail?.summary?.replace("\n", " ")?.trim()?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = P.ink.copy(alpha = .91f), fontSize = 17.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 15.dp))
                            }
                            TvGlassMaterial(Modifier.padding(top = 20.dp), radius = 24.dp, optical = true, clear = true) {
                            Row(Modifier.padding(7.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (plan != null) ApertureAction(plan.label, Icons.Rounded.PlayArrow, primary = true,
                                    modifier = Modifier.memo(focusScope, "play", initial = true).testTag("panorama-title-play")) {
                                    nav.play(title, plan.episode.id, teamId, resume = Store.lastEntry(title) != null)
                                } else if (error != null) ApertureAction("Повторить", modifier = Modifier.memo(focusScope, "retry", initial = true), onClick = onRetry)
                                else if (loading) Text("Загружаем серии…", color = P.muted, fontSize = 16.sp)
                                else Text("Серий пока нет", color = P.muted, fontSize = 16.sp)
                                ApertureAction(bookmark?.title ?: "В коллекцию", if (bookmark == null) Icons.Rounded.Add else Icons.Rounded.Check,
                                    modifier = Modifier.memo(focusScope, "bookmark").testTag("panorama-title-bookmark")) { picker = "bookmark" }
                                if (!detail?.summary.isNullOrBlank()) ApertureAction("О тайтле", Icons.Rounded.Notes) { Focus.reset("panorama:synopsis"); picker = "synopsis" }
                            }
                            }
                            plan?.sub?.let { Text(it, color = P.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)) }
                            Recap.daysAway(start.id)?.let { days -> Text("Прошло $days дн. — начнём на 30 секунд раньше", color = P.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                        }
                    }
            } else CinemaArtwork(Modifier.fillMaxWidth().heightIn(min = if (LocalCrystal.current) 375.dp else 355.dp), art = {
                Cover(detail?.background ?: title.poster, Modifier.align(Alignment.TopEnd).width(790.dp).height(365.dp))
                Box(Modifier.fillMaxWidth().height(375.dp).background(Brush.horizontalGradient(0f to P.bg, .42f to P.bg.copy(alpha = .97f), 1f to P.bg.copy(alpha = .1f))))
                Box(Modifier.fillMaxWidth().height(375.dp).background(Brush.verticalGradient(.5f to Color.Transparent, 1f to P.bg)))
            }, overlay = {
                Column(Modifier.padding(start = 52.dp, end = 52.dp, top = 24.dp, bottom = 24.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PButton("Назад", Icons.AutoMirrored.Rounded.ArrowBack, modifier = Modifier.testTag("panorama-title-back")) { nav.pop() }
                        Eyebrow(playbackSourceLabel(ru.qmods.anixq.tv.data.sources.SourceIds.catalogSource(title.slug)), Modifier.weight(1f).padding(start = 20.dp))
                        if (LocalCrystal.current) TvGlassMaterial(radius = 22.dp) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 7.dp)) { PClock() }
                        } else PClock()
                    }
                    Column(Modifier.padding(top = 25.dp).width(700.dp)) {
                        Eyebrow(when (title.statusId) { 1 -> "В ЭФИРЕ"; 2 -> "ЗАВЕРШЕНО"; 3 -> "СКОРО"; else -> "АНИМЕ" })
                        Text(title.title, color = P.ink, fontSize = 39.sp, lineHeight = 43.sp, fontWeight = FontWeight.Medium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text((title.name ?: title.engName).orEmpty().takeIf { it != title.title }.orEmpty(), color = P.muted, fontSize = 12.sp,
                            maxLines = 1, modifier = Modifier.padding(top = 7.dp))
                        Box(Modifier.padding(top = 12.dp)) { PMeta(title) }
                        detail?.genres?.takeIf { it.isNotEmpty() }?.let { Text(it.take(5).joinToString(" / "), color = P.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)) }
                        Text(detail?.summary?.replace("\n", " ")?.trim().orEmpty(), color = P.muted, fontSize = 13.sp, lineHeight = 20.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                        Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (plan != null) PButton(plan.label, Icons.Rounded.PlayArrow, primary = true,
                                modifier = Modifier.memo(focusScope, "play", initial = true).testTag("panorama-title-play")) {
                                nav.play(title, plan.episode.id, teamId, resume = Store.lastEntry(title) != null)
                            } else if (error != null) PButton("Повторить", modifier = Modifier.memo(focusScope, "retry", initial = true)) { onRetry() }
                            else if (loading) Text("Загружаем серии…", color = P.muted, fontSize = 14.sp)
                            else Text("Серий пока нет", color = P.muted, fontSize = 14.sp)
                            PButton(bookmark?.title ?: "В коллекцию", if (bookmark == null) Icons.Rounded.Add else Icons.Rounded.Check,
                                modifier = Modifier.memo(focusScope, "bookmark").testTag("panorama-title-bookmark")) { picker = "bookmark" }
                            if (!detail?.summary.isNullOrBlank()) PButton("О тайтле", Icons.Rounded.Notes) { Focus.reset("panorama:synopsis"); picker = "synopsis" }
                        }
                        plan?.sub?.let { Text(it, color = P.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp)) }
                        Recap.daysAway(start.id)?.let { days -> Text("Прошло $days дн. — начнём на 30 секунд раньше", color = P.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)) }
                    }
                }
            })
        }
        if (options.isNotEmpty()) item("sources") {
            Column(Modifier.fillMaxWidth().padding(start = 52.dp, end = 52.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (aperture) Text("Настройки воспроизведения", color = P.ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (aperture) 14.dp else 10.dp)) {
                PChoiceField("Источник", selected?.sourceLabel.orEmpty(), Modifier.weight(1f).testTag("panorama-title-source"), sources.size > 1) { picker = "source" }
                PChoiceField("Балансер", selected?.balancerLabel.orEmpty(), Modifier.weight(1f), balancers.size > 1) { picker = "balancer" }
                PChoiceField(if (selected?.team?.isSubtitles == true) "Субтитры" else "Озвучка", selected?.dubLabel.orEmpty(), Modifier.weight(1.6f), voices.size > 1) { picker = "voice" }
                }
            }
        }
        if (data.needsAlternative) item("catalog-fallback") { TvCatalogFallback(data, focusScope, nav, Modifier.padding(horizontal = 52.dp)) }
        error?.let { message -> item("error") { PMessage("Источник сообщил об ошибке", message, "Повторить") { onRetry() } } }
        if (!YummyAccount.signedIn) item("yummy-hint") {
            Text("Aksor доступен без входа, если серия открыта. Для остальных озвучек — вход в YummyAnime в настройках", color = P.muted, fontSize = if (aperture) 14.sp else 11.sp, modifier = Modifier.padding(start = 52.dp, end = 52.dp, bottom = 16.dp))
        }
        episodes?.takeIf { it.isNotEmpty() }?.let { eps -> item("episodes") {
            PanoramaEpisodes(title, eps, plan?.episode?.id, focusScope, onPlay = { nav.play(title, it.id, teamId) }, onMenu = { menuEpisode = it })
        } }
        if (franchise.size > 1) item("franchise") { if (aperture) ApertureTitleRow("Порядок просмотра", franchise, focusScope, nav) else PTitleRow("Порядок просмотра", franchise, focusScope, nav) }
        if (related.isNotEmpty()) item("related") { if (aperture) ApertureTitleRow("Другие части", related.map { it.first }, focusScope, nav) else PTitleRow("Другие части", related.map { it.first }, focusScope, nav) }
        if (similar.isNotEmpty()) item("similar") { if (aperture) ApertureTitleRow("Останьтесь в этом настроении", similar, focusScope, nav) else PTitleRow("Останьтесь в этом настроении", similar, focusScope, nav) }
    }
    }
    when(picker) {
        "source" -> ChoiceDialog("Источник", sources.map { Choice(it.label, it.key == selected?.source) }, { picker = null }) { picker = null; PlaybackChoices.chooseSource(options, selected, sources[it].key)?.let(::choose) }
        "balancer" -> ChoiceDialog("Балансер", balancers.map { Choice(it.label, it.key == selected?.balancerKey) }, { picker = null }) { picker = null; PlaybackChoices.chooseBalancer(options, selected, balancers[it].key)?.let(::choose) }
        "voice" -> ChoiceDialog("Озвучка", voices.map { Choice(it.dubLabel, it.team.id == selected?.team?.id, if (it.team.isSubtitles) "Субтитры" else null) }, { picker = null }) { picker = null; choose(voices[it]) }
        "bookmark" -> ChoiceDialog("Ваша коллекция", Bookmark.entries.map { Choice(it.title, it == bookmark) } + if (bookmark != null) listOf(Choice("Убрать из коллекции")) else emptyList(), { picker = null }) {
            picker = null; Store.setBookmark(title, Bookmark.entries.getOrNull(it))
        }
        "synopsis" -> Dialog(onDismissRequest = { picker = null }) {
            val body: @Composable () -> Unit = {
                Column(Modifier.padding(28.dp)) {
                    Text(title.title, color = P.ink, fontSize = if (aperture) 29.sp else 25.sp, fontWeight = if (aperture) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2)
                    SynopsisBody(detail?.summary.orEmpty())
                    PButton("Закрыть", modifier = Modifier.memo("panorama:synopsis", "close")) { picker = null }
                }
            }
            if (aperture) TvGlassMaterial(Modifier.width(650.dp), radius = 30.dp, optical = false, strong = true, clear = true) { body() }
            else Box(Modifier.width(650.dp).background(P.panel, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))) { body() }
        }
    }
    menuEpisode?.let { ep ->
        val resume = Store.resume(ep.id)
        val watched = Store.isWatched(title, ep.number) || Store.episodeProgress(title, ep) > .92
        val choices = listOf("play" to Choice(if (resume != null) "Продолжить с ${fmt(resume)}" else "Смотреть")) +
            (if (resume != null || watched) listOf("restart" to Choice("Смотреть с начала")) else emptyList()) +
            (if (!watched) listOf("watched" to Choice("Отметить просмотренной")) else emptyList())
        ChoiceDialog("Серия ${ep.number}", choices.map { it.second }, { menuEpisode = null }) { index ->
            menuEpisode = null
            when(choices[index].first) {
                "restart" -> nav.push(PlayerRoute(title, ep.id, teamId, fromStart = true))
                "watched" -> Store.markWatched(title, ep)
                else -> nav.play(title, ep.id, teamId)
            }
        }
    }
}

/**
 * Inner chrome for the shared action lens. A second optical sample here
 * would refract and wash out the image twice; the focused action only adds
 * a short-lived colour highlight and a sharp edge.
 */
@Composable
private fun ApertureAction(
    label: String, icon: ImageVector? = null, primary: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val ink = P.ink
    val accent = P.accent
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.tick(),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) accent.copy(alpha = .22f) else Color.Transparent,
            focusedContainerColor = if (primary) accent.copy(alpha = .43f) else Color.White.copy(alpha = .15f),
            pressedContainerColor = Color.White.copy(alpha = .22f),
            contentColor = ink, focusedContentColor = ink, pressedContentColor = ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (motionMillis(1) > 0) 1.025f else 1f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, ink), shape = shape),
        ),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            icon?.let { Icon(it, null, Modifier.size(21.dp)) }
            Text(label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun PChoiceField(label: String, value: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val aperture = LocalCrystal.current
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (aperture) label else label.uppercase(), fontSize = if (aperture) 13.sp else 9.sp, letterSpacing = if (aperture) 0.sp else 1.sp, color = P.muted)
                Text(value, fontSize = if (aperture) 18.sp else 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            }
            if (enabled) Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(16.dp))
        }
    }
    if (enabled) PSurface(onClick, modifier, optical = aperture, content = content)
    else if (aperture) TvGlassMaterial(modifier, radius = 20.dp, optical = true, clear = true) { content() }
    else Box(modifier.background(P.panel, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))) { content() }
}

@Composable
private fun PanoramaEpisodes(title: Title, episodes: List<Episode>, current: Int?, scope: String, onPlay: (Episode) -> Unit, onMenu: (Episode) -> Unit) {
    val aperture = LocalCrystal.current
    val version by Store.version.collectAsState()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (episodes.indexOfFirst { it.id == current } - 1).coerceAtLeast(0))
    val coroutine = rememberCoroutineScope()
    Column(Modifier.padding(bottom = 30.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 52.dp, end = 52.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Серии", color = P.ink, fontSize = if (aperture) 27.sp else 23.sp, fontWeight = FontWeight.Medium)
            Text("  /  ${episodes.size}", color = P.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (episodes.size > 30) Row(Modifier.widthIn(max = 700.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                episodes.indices.chunked(if (episodes.size > 400) 100 else 25).forEach { range -> PButton("${episodes[range.first()].number}–${episodes[range.last()].number}") {
                    coroutine.launch { list.animateScrollToItem(range.first()) }
                } }
            }
        }
        Pivot { LazyRow(state = list, contentPadding = PaddingValues(horizontal = 52.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(episodes, key = { it.id }) { ep ->
                val progress = remember(version) { Store.episodeProgress(title, ep) }
                val watched = remember(version) { Store.isWatched(title, ep.number) || progress > .92 }
                PSurface({ onPlay(ep) }, Modifier.width(if (aperture) 224.dp else 198.dp).height(if (aperture) 132.dp else 111.dp).memo(scope, "episode/${ep.id}").testTag("panorama-episode-${ep.id}"),
                    selected = ep.id == current, onLongClick = { onMenu(ep) }, radius = if (aperture) 15.dp else 12.dp, artCard = aperture) {
                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(ep.number, fontSize = if (aperture) 33.sp else 28.sp, fontWeight = if (aperture) FontWeight.SemiBold else FontWeight.Light, modifier = Modifier.weight(1f))
                            if (watched) Icon(Icons.Rounded.CheckCircle, "Просмотрено", Modifier.size(17.dp))
                            else if (ep.id == current) Text(if (aperture) "Далее" else "ДАЛЕЕ", fontSize = if (aperture) 13.sp else 8.sp, letterSpacing = if (aperture) 0.sp else 1.sp)
                        }
                        Text(Spoilers.title(ep, watched), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (aperture) 14.sp else 11.sp, modifier = Modifier.padding(top = 9.dp))
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.fillMaxWidth().height(if (aperture) 4.dp else 2.dp).background(P.muted.copy(alpha = .25f))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(if (watched) 1f else progress.toFloat().coerceIn(0f, 1f)).background(P.accent))
                        }
                    }
                }
            }
        } }
    }
}


/** D-pad scrolls long descriptions, then can leave the body for the Close button. */
@Composable
internal fun SynopsisBody(text: String) {
    val synopsis = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    LazyColumn(state = synopsis, modifier = Modifier.heightIn(max = 300.dp).padding(vertical = 20.dp)
        .testTag("panorama-synopsis")
        .border(1.dp, if (focused) P.accent.copy(alpha=.6f) else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
        .memo("panorama:synopsis", "text", initial = true)
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            val down = event.key == Key.DirectionDown && synopsis.canScrollForward
            val up = event.key == Key.DirectionUp && synopsis.canScrollBackward
            if (event.type == KeyEventType.KeyDown && (down || up)) {
                scope.launch { synopsis.animateScrollBy(if (down) 150f else -150f) }
                true
            } else false
        }.focusable()) {
        item { Text(text, color = P.muted, fontSize = 16.sp, lineHeight = 25.sp, modifier = Modifier.padding(10.dp)) }
    }
}
