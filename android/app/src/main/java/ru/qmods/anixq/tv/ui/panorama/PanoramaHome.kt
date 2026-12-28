package ru.qmods.anixq.tv.ui.panorama

import ru.qmods.anixq.tv.ui.tvContinueEntries
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

@Composable
internal fun PanoramaHome(nav: Nav, onApertureScene: ((ApertureScene) -> Unit)? = null) {
    val version by Store.version.collectAsState()
    val rows by HomeData.rows.collectAsState()
    val error by HomeData.error.collectAsState()
    val counts by EpisodeCounts.after.collectAsState()
    val recommendations by ForYou.rows.collectAsState()
    val genres by GenreTiles.list.collectAsState()
    val history = remember(version) { tvContinueEntries() }
    val watching = remember(version) { Store.titles(Bookmark.WATCHING).filter { t -> history.none { it.title.id == t.id } } }
    val planned = remember(version) { Store.titles(Bookmark.PLANNED) }
    var featured by remember { mutableStateOf<Title?>(null) }
    val continueMenu = rememberContinueMenu(nav) { if (featured?.id == it.title.id) featured = null }
    var slot by remember { mutableIntStateOf(0) }
    val candidates = remember(rows, history) { (rows.firstOrNull()?.second.orEmpty().take(6) + history.map { it.title }).distinctBy { it.id } }
    val scope = rememberCoroutineScope()
    val catalog by HomeData.visibleSource.collectAsState()
    LaunchedEffect(nav.defaultCatalog) { HomeData.load(catalog = nav.defaultCatalog) }
    LaunchedEffect(catalog) { runCatching { GenreTiles.load(catalog) } }
    LaunchedEffect(history.map { it.title.id to it.episodeId }) {
        runCatching { EpisodeCounts.refresh(history) }
        runCatching { ForYou.refresh(history) }
    }
    LaunchedEffect(rows) {
        if (Store.hoverPreview && !Store.weakDevice) {
            delay(2500)
            PreviewClips.prefetch((history.map { it.title } + rows.firstOrNull()?.second.orEmpty().take(6)).distinctBy { it.id })
        }
    }
    val homeScope = if (onApertureScene == null) "panorama:home" else "aperture:home"
    val target = featured ?: candidates.getOrNull(slot % candidates.size.coerceAtLeast(1))
    // The pinned editorial scene follows the cursor while shelves scroll independently.
    // Publish one debounced pair of title/metadata, independently of hero composition.
    val apertureScene = if (onApertureScene != null) {
        val frame by rememberApertureScene(target)
        val publish by rememberUpdatedState(onApertureScene)
        LaunchedEffect(frame) { publish?.invoke(frame) }
        frame
    } else null
    val list = rememberLazyListState()
    val shelves: @Composable (Modifier) -> Unit = { layout ->
      LazyColumn(state = list, modifier = layout.testTag(if (onApertureScene == null) "panorama-home" else "aperture-home"), contentPadding = PaddingValues(bottom = 50.dp)) {
        if (apertureScene == null) item("hero") {
            PanoramaHero(target, nav, scope = "panorama:home",
                hasMore = candidates.size > 1, onNext = { featured = null; slot++ })
        }
        if (Updater.available != null) item("update") { Box(Modifier.padding(horizontal = 38.dp, vertical = 8.dp)) { UpdateBanner() } }
        if (history.isNotEmpty()) item("continue") {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(Modifier.padding(start = 38.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Вернуться в историю", color = P.ink, fontSize = 21.sp, fontWeight = FontWeight.Medium)
                    Text("УДЕРЖИВАЙТЕ OK · МЕНЮ", color = P.muted, letterSpacing = 1.sp, fontSize = 9.sp)
                }
                Pivot { LazyRow(contentPadding = PaddingValues(horizontal = 38.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(history, key = { it.title.id }) { e ->
                        PContinue(e, counts[e.title.id], onClick = {
                            if (e.progress > .92 && counts[e.title.id] == 0) nav.open(e.title)
                            else nav.play(e.title, e.episodeId, e.teamId, next = e.progress > .92, resume = true)
                        }, onLongClick = { continueMenu(e) }, modifier = Modifier.memo(homeScope, "continue/${e.title.id}").then(
                            if (onApertureScene != null) Modifier.onFocusChanged { if (it.isFocused) featured = e.title }
                            else Modifier))
                    }
                } }
            }
        }
        if (watching.isNotEmpty()) item("watching") {
            if (onApertureScene != null) ApertureShelf("Сейчас в вашем списке", watching, homeScope, nav, onFocus = { featured = it })
            else PTitleRow("Сейчас в вашем списке", watching, homeScope, nav, onFocus = { featured = it })
        }
        rows.forEachIndexed { i, (name, titles) ->
            item("catalog/$name") { if (onApertureScene != null) ApertureShelf(name, titles, homeScope, nav, ranked = i == 2, onFocus = { featured = it }) else if (i < 2) CinemaRow(name, titles, homeScope, nav, onFocus = { featured = it }) else PTitleRow(name, titles, homeScope, nav, ranked = i == 2, onFocus = { featured = it }) }
            if (i == 1 && genres.isNotEmpty()) item("genres") {
                Column(Modifier.padding(bottom = 26.dp)) {
                    Text("Какое сегодня настроение?", color = P.ink, fontSize = 21.sp, modifier = Modifier.padding(start = 38.dp, bottom = 14.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 38.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { PButton("Режим «фон»", Icons.Rounded.MusicNote) { nav.push(RadioRoute) } }
                        item { PButton("Мне повезёт", Icons.Rounded.Shuffle) {
                            scope.launch { runCatching { Api.catalog(CatalogQuery(sort = CatalogSort.RATING, source = catalog), (1..5).random()).first.randomOrNull() }.getOrNull()?.let(nav::open) }
                        } }
                        items(genres, key = { it.first }) { (id, name) -> PButton(name) { CatalogState.openWith(nav, CatalogQuery(genre = id, source = catalog)) } }
                    }
                }
            }
        }
        recommendations.forEach { (name, titles) -> item("for-you/$name") {
            if (onApertureScene != null) ApertureShelf(name, titles, homeScope, nav, onFocus = { featured = it })
            else PTitleRow(name, titles, homeScope, nav, onFocus = { featured = it })
        } }
        if (planned.isNotEmpty()) item("planned") {
            if (onApertureScene != null) ApertureShelf("На другой вечер", planned, homeScope, nav, onFocus = { featured = it })
            else PTitleRow("На другой вечер", planned, homeScope, nav, onFocus = { featured = it })
        }
        if (rows.isEmpty()) item("empty") {
            if (error != null) PMessage("Не удалось обновить каталог", error!!, "Повторить") { scope.launch { HomeData.load(force = true, catalog = nav.defaultCatalog) } }
            else PMessage("Подбираем аниме", "Каталог появится здесь после загрузки.")
        }
        if (Store.libToken == null) item("login") {
            Row(Modifier.padding(38.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                PButton("Войти в AnimeLib", Icons.Rounded.Login) { nav.push(LoginRoute) }
                Text("Ваши закладки и доступные источники воспроизведения", color = P.muted, fontSize = 12.sp)
            }
        }
      }
    }
    if (apertureScene != null) ApertureHomeLayout(
        hero = { primary -> ApertureHero(apertureScene, nav, primary,
            hasMore = candidates.size > 1, onNext = { featured = null; slot++ }) },
        shelves = shelves
    ) else shelves(Modifier.fillMaxSize())
}

/** Keep the editorial copy and its actions on screen while the remote browses lower shelves. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ApertureHomeLayout(hero: @Composable (FocusRequester) -> Unit, shelves: @Composable (Modifier) -> Unit) {
    val primary = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        hero(primary)
        shelves(Modifier.weight(1f).fillMaxWidth()
            .focusProperties { exit = { direction -> if (direction == FocusDirection.Up) primary else FocusRequester.Default } }
            .focusGroup())
    }
}

private data class HeroFrame(val title: Title?, val detail: Detail?)

@Composable
internal fun PanoramaHero(target: Title?, nav: Nav, scope: String, hasMore: Boolean = false, onNext: () -> Unit = {}) {
    val displayed by produceState(target, target?.slug) { delay(if (value == null) 0 else 260); value = target }
    val title = displayed
    val detail by produceState<Detail?>(null, title?.slug) {
        val slug = title?.slug ?: run { value = null; return@produceState }
        value = TitleCache.detail[slug] ?: Spotlight.cached(slug)
        if (value == null) { delay(240); value = Spotlight.get(slug) }
    }
    val currentDetail = detail?.takeIf { it.title.id == title?.id }
    val duration = motionMillis(750)
    val depth = remember(title?.slug) { androidx.compose.animation.core.Animatable(if (duration == 0) 1f else 1.055f) }
    LaunchedEffect(title?.slug) { depth.animateTo(1f, tween(duration * 2)) }
    val crystal = LocalCrystal.current
    // HoverVideo is drawn in the overlay, never in the captured artwork layer.
    CinemaArtwork(Modifier.fillMaxWidth().height(442.dp).clipToBounds(), optical = !Store.hoverPreview, art = {
        Crossfade(HeroFrame(title, currentDetail), animationSpec = tween(duration), label = "cinema-scene") { frame ->
            val art = frame.title
            if (art != null) Box(Modifier.fillMaxSize()) {
                if (frame.detail?.background != null) {
                    Cover(frame.detail.background, Modifier.align(Alignment.TopEnd).fillMaxWidth(.91f).fillMaxHeight()
                        .graphicsLayer { scaleX = depth.value; scaleY = depth.value })
                } else {
                    // Preserve portrait composition when the service has no wide art.
                    Cover(art.poster, Modifier.align(Alignment.CenterEnd).padding(end = 100.dp).height(400.dp).aspectRatio(.69f)
                        .graphicsLayer { rotationZ = -3f; shadowElevation = 24.dp.toPx() }.clip(RoundedCornerShape(12.dp)))
                    Ambient(art.thumb, Modifier.fillMaxSize(), alpha = .17f)
                }
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to P.bg, .24f to P.bg.copy(alpha=.97f), .55f to P.bg.copy(alpha=.55f), 1f to P.bg.copy(alpha=.08f))))
            }
        }
    }, overlay = {
        if (title != null && Store.hoverPreview) HoverVideo(title,Modifier.align(Alignment.TopEnd).fillMaxWidth(.82f).fillMaxHeight(),waitMs=2200)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to P.bg, .33f to P.bg.copy(alpha=.95f), .73f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to P.bg.copy(alpha=.18f), .62f to Color.Transparent, 1f to P.bg)))
        Row(Modifier.fillMaxWidth().padding(horizontal=42.dp,vertical=28.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(22.dp).height(2.dp).background(P.accent))
                Eyebrow("ВАША СЛЕДУЮЩАЯ ИСТОРИЯ")
            }
            if (crystal) TvGlassMaterial(radius = 22.dp, optical = !Store.hoverPreview) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 7.dp)) { PClock() }
            } else PClock()
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start=42.dp,bottom=38.dp).width(660.dp)) {
            if(title!=null) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(if(title.isOngoing) "НОВЫЕ СЕРИИ" else "В ЦЕНТРЕ ВНИМАНИЯ",color=P.accent,letterSpacing=2.sp,fontSize=9.sp,fontWeight=FontWeight.Bold)
                    Box(Modifier.width(34.dp).height(1.dp).background(P.accent.copy(alpha=.45f)))
                    Text(title.typeLabel.orEmpty(),color=P.muted,fontSize=10.sp)
                }
                Text(title.title,color=P.ink,fontSize=49.sp,lineHeight=54.sp,fontWeight=FontWeight.SemiBold,
                    maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=12.dp))
                Box(Modifier.padding(top=15.dp)) { PMeta(title) }
                Text(detail?.takeIf { it.title.id==title.id }?.summary?.replace("\n"," ")?.trim().orEmpty(),color=P.muted,
                    fontSize=13.sp,lineHeight=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis,
                    modifier=Modifier.padding(top=14.dp).width(540.dp).height(40.dp))
            } else {
                Text("Здесь начинается\nваш кинозал.",color=P.ink,fontSize=49.sp,lineHeight=56.sp,fontWeight=FontWeight.Medium)
            }
            // Keep one focus target alive while the initial catalogue/scene loads.
            Row(Modifier.padding(top=24.dp),horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                val last=title?.let { Store.lastEntry(it) }
                val label=if(title==null) "Выбрать аниме" else if(last!=null&&last.progress<=.92) "Продолжить просмотр" else "Открыть тайтл"
                PButton(label,Icons.Rounded.PlayArrow,primary=true,
                    modifier=Modifier.memo(scope,"hero-primary",initial=true).testTag("panorama-hero-primary")) {
                    if(title==null)nav.tab=Tab.CATALOG
                    else if(last!=null&&last.progress<=.92)nav.play(title,last.episodeId,last.teamId,resume=true)
                    else nav.open(title)
                }
                if(hasMore&&title!=null)PButton("Следующая история",Icons.Rounded.ArrowForward,onClick=onNext)
            }
        }
        Text(if (crystal) "ANIXQ / LIQUID GLASS" else "ANIXQ / CINEMA",color=P.muted.copy(alpha=.5f),fontSize=9.sp,letterSpacing=2.sp,
            modifier=Modifier.align(Alignment.BottomEnd).padding(end=42.dp,bottom=36.dp))
    })
}

/** Resolve only after the remote settles. Cached art is displayed before a slow metadata request. */
@Composable
private fun rememberApertureScene(target: Title?): State<ApertureScene> =
    produceState(ApertureScene(target), target?.slug) {
        if (value.title != null && value.title?.slug != target?.slug) delay(150)
        val t = target ?: run {
            value = ApertureScene()
            return@produceState
        }
        val slug = t.slug
        val cached = TitleCache.detail[slug] ?: Spotlight.cached(slug)
        value = ApertureScene(t, cached?.takeIf { it.title.id == t.id })
        if (cached == null) {
            // Cancellation on the next focus key keeps remote sweeps from flooding requests.
            delay(if (Store.weakDevice) 650 else 380)
            val detail = Spotlight.get(slug)
            if (detail?.title?.id == t.id) value = ApertureScene(t, detail)
        }
    }

/** A short hero leaves an actual horizontal shelf visible in the television's first viewport. */
@Composable
internal fun ApertureHero(
    scene: ApertureScene, nav: Nav, primaryRequester: FocusRequester, hasMore: Boolean, onNext: () -> Unit
) {
    val title = scene.title
    val duration = motionMillis(360)
    Box(Modifier.fillMaxWidth().heightIn(min = 261.dp).clipToBounds().testTag("aperture-hero")) {
        // Video must not determine the size of the editorial panel.
        if (title != null && Store.hoverPreview && !Store.weakDevice) Box(Modifier.matchParentSize()) {
            HoverVideo(title, Modifier.align(Alignment.TopEnd).fillMaxWidth(.65f).fillMaxHeight(), waitMs = 2200)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to Color.Transparent, .32f to P.bg.copy(alpha = .80f), .68f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                .5f to Color.Transparent, 1f to P.bg.copy(alpha = .82f))))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 38.dp, end = 30.dp, top = 10.dp, bottom = 23.dp)
            .fillMaxWidth(.58f)) {
            Crossfade(scene, animationSpec = tween(duration), label = "aperture-editorial") { frame ->
                Column {
                    val t = frame.title
                    if (t != null) {
                        Eyebrow(if (t.isOngoing) "НОВЫЕ СЕРИИ" else "В ЦЕНТРЕ ВНИМАНИЯ")
                        Text(t.title, color = P.ink, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Box(Modifier.padding(top = 10.dp)) { PMeta(t) }
                        val summary = frame.detail?.summary?.replace("\n", " ")?.trim().orEmpty()
                        if (summary.isNotBlank()) Text(summary, color = P.ink.copy(alpha = .82f), fontSize = 13.sp,
                            lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 10.dp))
                    } else {
                        Eyebrow("ANIXQ")
                        Text("Время для хорошей\nистории.", color = P.ink, fontSize = 42.sp,
                            lineHeight = 46.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(Modifier.padding(top = 17.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val last = title?.let { Store.lastEntry(it) }
                val resume = last != null && last.progress <= .92
                // One stable primary focus target; artwork changes cannot steal DPAD focus.
                PButton(if (title == null) "Выбрать аниме" else if (resume) "Продолжить" else "Смотреть",
                    Icons.Rounded.PlayArrow, primary = true,
                    modifier = Modifier.focusRequester(primaryRequester).memo("aperture:home","hero-primary",initial = true).testTag("aperture-hero-primary")) {
                    if (title == null) nav.tab = Tab.CATALOG
                    else if (resume && last != null) nav.play(title,last.episodeId,last.teamId,resume = true)
                    else nav.open(title)
                }
                if (title != null && resume) PButton("О тайтле", Icons.Rounded.Info) { nav.open(title) }
                if (title != null && hasMore) PButton("Далее", Icons.Rounded.ArrowForward, onClick = onNext)
            }
        }
        if (hasMore && title != null) Row(Modifier.align(Alignment.BottomEnd).padding(end = 42.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ПОДБОРКА", color = P.muted, fontSize = 10.sp, letterSpacing = 1.sp)
            Box(Modifier.width(20.dp).height(3.dp).background(P.accent, RoundedCornerShape(3.dp)))
        }
    }
}

/** Artwork-led low landscape cards: focused frame, small title, metadata, no synthetic blur. */
@Composable
private fun ApertureShelf(label: String, titles: List<Title>, scope: String, nav: Nav, ranked: Boolean = false, onFocus: (Title) -> Unit) {
    if (titles.isEmpty()) return
    Column(Modifier.padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 38.dp, end = 38.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = P.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("%02d".format(titles.size), color = P.muted, fontSize = 11.sp)
        }
        Pivot {
            LazyRow(contentPadding = PaddingValues(horizontal = 38.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(titles, key = { _, title -> title.id }) { index, title ->
                    var focus by remember { mutableStateOf(false) }
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        if (focus) 1f else 0f, tween(motionMillis(220)), label = "aperture-card-focus")
                    Column(Modifier.width(210.dp)) {
                        PSurface({ nav.open(title) },
                            Modifier.fillMaxWidth().height(122.dp).memo(scope, "$label/${title.id}").testTag("panorama-title-${title.id}"),
                            radius = 11.dp, artCard = true,
                            onFocus = { focus = it; if (it) onFocus(title) }) {
                            Box(Modifier.fillMaxSize().clipToBounds().background(P.panel)) {
                                val art = ambientArtworkChoice(title, TitleCache.detail[title.slug] ?: Spotlight.cached(title.slug))
                                Cover(art.wide ?: art.poster,
                                    Modifier.fillMaxSize().graphicsLayer { scaleX = 1f + .035f*lift; scaleY = scaleX })
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                     .58f to Color.Transparent, 1f to P.bg.copy(alpha = .76f))))
                                if (ranked) Text("%02d".format(index + 1), color = P.ink, fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                                title.rating?.takeIf { it > 0 }?.let {
                                    Text("★ %.1f".format(it), color = P.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
                                }
                            }
                        }
                        Text(title.title, color = P.ink, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp).height(35.dp))
                        Text(listOfNotNull(title.year?.toString(), title.typeLabel).joinToString(" · "),
                            fontSize = 11.sp, color = P.muted, maxLines = 1)
                    }
                }
            }
        }
    }
}
