package ru.qmods.anixq.tv.ui

import kotlin.math.abs

import android.content.Context
import android.view.KeyEvent as AKey
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.qualityHeight
import ru.qmods.anixq.tv.data.PlaybackLabels
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Player
import ru.qmods.anixq.tv.data.Segment
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Sync
import ru.qmods.anixq.tv.data.Title

/** Everything the player screen knows; Compose reads the `by mutableStateOf` fields. */
class PlayerModel(private val context: Context, private val scope: CoroutineScope, val title: Title, private val route: PlayerRoute) :
    ru.qmods.anixq.tv.data.RemoteTarget, ru.qmods.anixq.tv.data.RoomPlayer {
    var currentUrl: String? = null

    override fun roomState(): org.json.JSONObject = org.json.JSONObject()
        .put("slug", title.slug).put("titleName", title.title).put("episodeId", episode?.id ?: 0)
        .put("catalogSource", ru.qmods.anixq.tv.data.sources.SourceIds.catalogSource(title.slug))
        .put("playbackSource", player?.source ?: "animelib").put("balancer", player?.balancer ?: "").put("dubbing", player?.team?.name ?: "")
        .put("episodeNumber", episode?.number ?: "").put("teamId", player?.team?.id ?: 0).put("team", player?.team?.name ?: "")
        .put("playing", playing).put("position", pos).put("rate", speed.toDouble())
        .apply {
            // Browser viewers: the direct stream, plus the same dub's Kodik link to fall back to
            // (AnimeLib's video servers often refuse browsers).
            if (native && player?.isLibria != true && player?.isExternalEmbed != true) currentUrl?.let { put("stream", it) }
            val k = if (player?.isExternalEmbed == true) null else if (!native) currentUrl else players.firstOrNull { it.team.id == player?.team?.id && it.isKodik }?.kodikSrc?.let { Api.kodikUrl(it) }
                ?: players.firstOrNull { it.isKodik }?.kodikSrc?.let { Api.kodikUrl(it) }
            k?.let { put("kodik", it) }
        }

    override fun roomApply(m: org.json.JSONObject) {
        if (m.optString("slug") != title.slug) { say("В комнате смотрят «${m.optString("titleName")}»"); return }
        val eid = m.optInt("episodeId"); val tid = m.optInt("teamId")
        if (eid != episode?.id) {
            val i = episodes.indexOfFirst { it.id == eid }.takeIf { it >= 0 } ?: episodes.indexOfFirst { it.number == m.optString("episodeNumber") }
            if (i >= 0) load(i, teamId = tid.takeIf { it != 0 }, keepPos = m.optDouble("position", 0.0))
            return
        }
        if (!loading && m.has("playbackSource")) {
            val choice = players.firstOrNull { it.source == m.optString("playbackSource") && it.team.name == m.optString("dubbing") && it.balancer.orEmpty() == m.optString("balancer") }
            if (choice != null && (choice.source != player?.source || choice.team.id != player?.team?.id)) {
                load(index, choice.team.id, keepPos = m.optDouble("position", pos)); return
            }
        }
        val remotePlaying = m.optBoolean("playing")
        var target = m.optDouble("position", pos)
        if (remotePlaying) target += (System.currentTimeMillis() / 1000.0 + ru.qmods.anixq.tv.data.Sync.serverClockOffset - m.optDouble("sentAt", 0.0))
            .coerceIn(0.0, 10.0) * m.optDouble("rate", 1.0)
        if (kotlin.math.abs(target - pos) > 2) { engine?.seek(target); pos = target }
        if (remotePlaying != playing) toggle()
    }

    /** Set by the screen: leave the player (phone "Стоп"). */
    var onExit: () -> Unit = {}
    private var lastStatePush = 0L
    private var lastPlaying = false

    override fun remoteCommand(cmd: org.json.JSONObject) {
        when (cmd.optString("cmd")) {
            "toggle" -> toggle()
            "pause" -> if (playing) toggle()
            "resume" -> if (!playing) toggle()
            "seek" -> seekBy(cmd.optDouble("by", 10.0))
            "seekTo" -> { val t = cmd.optDouble("to", pos); seekBy(t - pos) }
            "next" -> next()
            "prev" -> prev()
            "skip" -> if (inOpening) skipOpening() else if (hasNext) next() else seekBy(85.0)
            "speed" -> if (native) applySpeed(cmd.optDouble("value", 1.0).toFloat())
            "stop" -> onExit()
        }
        ru.qmods.anixq.tv.data.Remote.publishState()
    }

    override fun remoteState(): org.json.JSONObject = org.json.JSONObject()
        .put("state", if (message != null && failed) "error" else if (playing) "playing" else "paused")
        .put("title", title.title).put("slug", title.slug).put("titleId", title.id).put("cover", title.thumb ?: "")
        .put("ep", episode?.number ?: "").put("epName", episode?.displayTitle ?: "").put("episodeId", episode?.id ?: 0)
        .put("team", player?.team?.name ?: "").put("pos", pos).put("dur", dur).put("hasNext", hasNext).put("hasPrev", hasPrev)
        .put("inOpening", inOpening).put("speed", speed.toDouble())
    var episodes by mutableStateOf<List<Episode>>(emptyList())
    var index by mutableIntStateOf(0)
    var players by mutableStateOf<List<Player>>(emptyList())
    var player by mutableStateOf<Player?>(null)
    var quality by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>("Загрузка…")
    var failed by mutableStateOf(false)
    var exo by mutableStateOf<ExoEngine?>(null)
    var kodik by mutableStateOf<KodikEngine?>(null)
    var native by mutableStateOf(true)

    // Polled from the engine
    var pos by mutableDoubleStateOf(0.0)
    var dur by mutableDoubleStateOf(0.0)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var ended by mutableStateOf(false)

    var speed by mutableStateOf(1f)
    var subtitlesOn by mutableStateOf(Store.subtitles)
    var upscale by mutableIntStateOf(Store.upscale)
    var compare by mutableStateOf(false)
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun setUpscaleMode(mode: Int) {
        upscale = mode; Store.upscale = mode
        exo?.allowVideoEffects()
        Anime4K.supported = null
        compare = false; Upscaler.split = 0f; announced = ""; Upscaler.lastInfo = ""
        // A new effect chain needs the pipeline rebuilt: reload at the same moment.
        if (native && exo != null) load(index, keepPos = pos, qualityKey = quality)
        say(if (mode == 0) "Апскейлер выключен" else "Апскейлер: ${upscaleMode(mode).name}")
    }
    /** The upscaler broke playback on this box: turn it off and restart from the same moment. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun upscaleFailed(why: String) {
        android.util.Log.w("AnixQ", "upscaler off: $why")
        upscale = 0; Store.upscale = 0; compare = false; Upscaler.split = 0f
        say("Апскейлер не заработал на этой приставке и выключен ($why)")
        load(index, keepPos = exo?.videoSafePosition ?: pos, qualityKey = quality)
    }

    fun restorePicture() {
        val e = exo ?: return
        if (!native || loading) return
        pos = e.videoSafePosition
        if (e.recoverPicture(manual = true)) {
            upscale = 0; compare = false; Upscaler.split = 0f
            failed = false; message = null
            say("Восстанавливаем изображение без видеоэффектов")
        }
    }

    private var announced = ""

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun toggleCompare() { compare = !compare; Upscaler.split = if (compare) 0.5f else 0f; say(if (compare) "Слева — без обработки, справа — с апскейлером" else "Сравнение выключено") }
    fun toggleSubtitles() { subtitlesOn = !subtitlesOn; Store.subtitles = subtitlesOn; exo?.setSubtitles(subtitlesOn); say(if (subtitlesOn) "Субтитры включены" else "Субтитры выключены") }
    /** Sleep timer: pause at this wall-clock time (0 = off), or when the episode ends. */
    var sleepAt by mutableLongStateOf(0L)
    var sleepAfterEpisode by mutableStateOf(false)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun setPicture(p: Picture) {
        exo?.allowVideoEffects()
        ColorTuning.set(p)
        // Neutral ↔ tuned needs the GPU pipeline rebuilt: reload at the same moment; otherwise it's live.
        if (native && exo?.colorNeedsReload() == true) load(index, keepPos = pos, qualityKey = quality)
        say(if (p.isNeutral) "Цвет как в оригинале" else "Цвет изменён")
    }

    fun setSound(s: SoundMode) { SoundMode.set(s); say("Звук: ${s.title}") }

    fun applySpeed(f: Float) { speed = f; exo?.exo?.setPlaybackSpeed(f); say(if (f == 1f) "Обычная скорость" else "Скорость ${speedLabel(f)}") }

    var kodikStuck by mutableStateOf(false)
    fun kodikInteractive() { kodikStuck = false; kodik?.interactive(); say("Управление в плеере Kodik: стрелки и OK") }

    var openingSkipped by mutableStateOf(false)
    var nextDismissed by mutableStateOf(false)
    var toast by mutableStateOf<String?>(null)
    var toastAt by mutableLongStateOf(0L)

    val unsupportedBalancers get() = players.filter { !AnimeSources.supported(it) }.mapNotNull { it.balancer }.distinct()
    val sourceOptions get() = players.filter(AnimeSources::supported).map { it.source }.distinct()
    val balancerOptions get() = players.filter { it.source == player?.source && AnimeSources.supported(it) }.mapNotNull { it.balancer }.distinct()
    val dubOptions get() = players.filter { it.source == player?.source && it.balancer == player?.balancer && AnimeSources.supported(it) }
        .groupBy { PlaybackLabels.dubKey(it.team) }.values.map { ps -> ps.firstOrNull { it.team.id == player?.team?.id } ?: ps.firstOrNull { it.isNative } ?: ps.first() }
    fun selectSource(source: String) {
        val p = AnimeSources.chooseSource(players, player, source) ?: return
        load(index, p.team.id, keepPos = engine?.position ?: pos, selected=p)
    }
    fun selectBalancer(name: String) {
        val choices = players.filter { it.source == player?.source && it.balancer == name && AnimeSources.supported(it) }
        val p = choices.firstOrNull { player?.team?.let { old -> PlaybackLabels.dubKey(it.team) == PlaybackLabels.dubKey(old) } == true } ?: choices.firstOrNull() ?: return
        load(index, p.team.id, keepPos = engine?.position ?: pos, selected=p)
    }
    private var servers: List<String> = emptyList()
    private var networkKey="tv"
    private fun network():String {
        val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
        return "tv-"+(cm?.activeNetwork?.toString() ?: "offline")
    }
    private var serverIdx = 0
    private var lastSaved = 0L
    private var lastRemote = 0L
    private var viewedSent = false
    private var prefetched = false
    private var nextLooked = false
    /** Next episode's players, looked up early so switching doesn't wait for AnimeLib. */
    private val playersCache = HashMap<Int, List<Player>>()
    private var startedOnce = false
    private var optionsJob: Job? = null
    private var loadJob: Job? = null
    private var loadGeneration = 0
    var loading by mutableStateOf(true)
        private set
    private var autoAdvancedEpisode: Int? = null
    private val recovery = StallRecovery()

    val engine: Engine? get() = if (native) exo else kodik
    val episode: Episode? get() = episodes.getOrNull(index)
    val hasNext get() = index + 1 < episodes.size
    val hasPrev get() = index > 0
    /** AnimeLib's own timings, or AniSkip's when AnimeLib has none. */
    var extraSegments by mutableStateOf<List<Segment>>(emptyList())
    private var aniSkipAsked = -1
    val segments: List<Segment> get() = player?.segments.orEmpty() + extraSegments
    val opening: Segment? get() = segments.firstOrNull { it.isOpening }
    val ending: Segment? get() = segments.firstOrNull { it.isEnding }
    val inOpening get() = opening?.let { pos >= it.from - 0.5 && pos < it.to - 2 } == true
    /** "Previously on…" (AniSkip), skippable like the opening. */
    var recap by mutableStateOf<Segment?>(null)
    private var recapAsked = -1
    var recapSkipped by mutableStateOf(false)
    val inRecap get() = recap?.let { pos >= it.from - 0.5 && pos < it.to - 2 } == true
    fun skipRecap(auto: Boolean = false) {
        val r = recap ?: return
        engine?.seek(r.to); pos = r.to
        recapSkipped = true
        say(if (auto) "Пересказ пропущен" else "Пропущено")
    }
    val inEnding get() = ending?.let { pos >= it.from } == true
    val remaining get() = if (dur > 0) dur - pos else Double.MAX_VALUE
    /** "Next episode" card: from the ending (or the last 90 s when we don't know where it starts). */
    val showNext get() = !loading && !failed && hasNext && !nextDismissed && dur > 0 &&
        (ended || inEnding || (ending == null && remaining <= 90) || remaining <= 15)
    /** The card counts down by itself only when we're sure it's the end. */
    val countdown get() = !loading && !failed && (Store.autoNext || Store.marathon) && !sleepAfterEpisode && !breakPrompt && (ended || inEnding || remaining <= 12)
    /** Marathon: a break is suggested instead of the next episode every few in a row. */
    var breakPrompt by mutableStateOf(false)
    /** "Как вам?" at the end of the last episode of a finished title (like Kinopoisk after a film). */
    var ratePrompt by mutableStateOf(false)
    private var marathonRun = 0
    private var endingSkipped = false

    /** The next episode without the viewer asking (countdown / marathon). */
    fun autoAdvance() {
        if (loading || failed || !hasNext) return
        val id = episode?.id ?: return
        if (autoAdvancedEpisode == id) return
        autoAdvancedEpisode = id
        marathonRun += 1
        if (Store.marathon && marathonRun >= ru.qmods.anixq.tv.data.Marathon.BREAK_AFTER) {
            marathonRun = 0
            engine?.pause(); playing = false; saveProgress(force = true)
            breakPrompt = true
            return
        }
        next()
    }

    fun say(s: String) { toast = s; toastAt = System.currentTimeMillis() }

    fun start() {
        scope.launch {
            try {
                // Fresh progress from the phone first, so we resume exactly where it stopped.
                val sync = async { Sync.pullFresh() }
                val eps = AnimeSources.episodes(title)
                if (eps.isEmpty()) { message = "Серий нет"; failed = true; return@launch }
                episodes = eps
                Store.rememberEpisodeIds(title, eps)
                if (route.resume) kotlinx.coroutines.withTimeoutOrNull(3_000) { sync.await() }
                // "Continue" re-reads the newest entry: the phone may have moved on since the card was drawn.
                val latest = if (route.resume) Store.lastEntry(title) else null
                val epId = latest?.episodeId ?: route.episodeId
                val next = if (latest != null) latest.progress > 0.92 else route.next
                val number = latest?.ep ?: Store.lastEntry(title)?.takeIf { it.episodeId == epId }?.ep
                    ?: TitleCache.episodes[title.slug]?.firstOrNull { it.id == epId }?.number
                val matched = epId?.let { id -> eps.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
                    ?: number?.let { saved -> eps.indexOfFirst { ru.qmods.anixq.tv.data.sources.YummyAnime.sameNumber(it.number, saved) }.takeIf { it >= 0 } }
                if (epId != null && matched == null) {
                    message = number?.let { "Серия $it недоступна в этом каталоге. Позиция сохранена." }
                        ?: "Выбранная серия недоступна. Откройте карточку и выберите серию."
                    failed = true
                    return@launch
                }
                var i = matched ?: 0
                if (next && i + 1 < eps.size) i += 1
                load(i, teamId = latest?.teamId ?: route.teamId)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "Ошибка"; failed = true }
        }
    }

    /** Switch episode / team / quality. [keepPos] keeps the moment when only the source changes. */
    fun load(i: Int, teamId: Int? = player?.team?.id, keepPos: Double? = null, preferKodik: Boolean = false, qualityKey: String? = null, selected:Player?=null) {
        if (i !in episodes.indices) return
        saveProgress(force = true)
        loadJob?.cancel()
        val generation = ++loadGeneration
        val sameEpisode = i == index && episodes.isNotEmpty() && keepPos != null
        loading = true
        if (!sameEpisode) autoAdvancedEpisode = null
        engine?.pause()
        playing = false
        ended = false
        recovery.reset(android.os.SystemClock.elapsedRealtime(), clearHistory = !sameEpisode)
        if (keepPos != null) pos = keepPos
        index = i
        val ep = episodes[i]
        val previousChoice = player
        if (!sameEpisode) { optionsJob?.cancel(); players=emptyList(); player = null }
        if (!sameEpisode) { avoidLibria = false; recap = null; recapSkipped = false; endingSkipped = false; extraSegments = emptyList(); openingSkipped = false; nextDismissed = false; viewedSent = false; prefetched = false; nextLooked = false; pos = 0.0; dur = 0.0; ended = false }
        message = if (sameEpisode) "Переключаем…" else "Серия ${ep.number}"
        failed = false
        buffering = true
        loadJob = scope.launch {
            try {
                val list = if (sameEpisode && players.isNotEmpty()) players else {
                    optionsJob?.cancel()
                    val owner=Job(scope.coroutineContext[Job])
                    optionsJob=owner
                    val cached=playersCache.remove(ep.id)
                    val targetTeam=teamId ?: Store.lastEntry(title)?.teamId
                    AnimeSources.tvPlayers(CoroutineScope(scope.coroutineContext+owner),title,ep,targetTeam,cached) { all ->
                        if(optionsJob===owner && episode?.id==ep.id) players=all
                    }
                }
                players = list
                if (list.isEmpty()) { message = "Для этой серии нет видео"; failed = true; return@launch }
                val forTeam = { id: Int? -> list.filter { it.team.id == id }.ifEmpty { list.filter { previousChoice != null && it.source == previousChoice.source && it.balancer == previousChoice.balancer && PlaybackLabels.dubKey(it.team) == PlaybackLabels.dubKey(previousChoice.team) } } }
                val preferredChoice = Store.playbackChoice(title, list)
                val favourite = list.firstOrNull { p -> Store.dubs.any { it.equals(p.team.name, true) } }?.team?.id
                val candidates = forTeam(teamId).ifEmpty { preferredChoice?.let { listOf(it) }.orEmpty() }.ifEmpty { forTeam(favourite) }.ifEmpty { list.filter { it.isNative }.ifEmpty { list } }
                var chosen = selected ?: previousChoice?.takeIf { sameEpisode && !preferKodik && it.team.id==teamId }?.let { old ->
                    list.firstOrNull { it.source==old.source && it.balancer==old.balancer && it.team.id==old.team.id && it.isKodik==old.isKodik }
                } ?: (if (preferKodik) candidates.firstOrNull { it.isKodik } else null)
                    ?: candidates.firstOrNull { it.isNative || (it.canResolve && AnimeSources.supported(it)) } ?: candidates.firstOrNull { it.isKodik }
                    ?: list.firstOrNull { it.isNative || (it.canResolve && AnimeSources.supported(it)) } ?: list.firstOrNull { it.isKodik || it.isNative } ?: error("Нет поддерживаемого потока. Alloha требует прямой поток; выберите другой балансер")
                player = chosen
                chosen = AnimeSources.resolve(chosen, title, ep, cached = previousChoice.takeIf { sameEpisode && qualityKey != null })
                // AniLibria dub: their own servers when they have the episode (no ads, often faster than AnimeLib).
                if (!preferKodik && !avoidLibria && !chosen.isExternalEmbed && !Store.hasPlaybackChoice(title) && Store.libriaDirect && ru.qmods.anixq.tv.data.Libria.isLibria(chosen.team.name)) {
                    ru.qmods.anixq.tv.data.Libria.race(title, ep.number, chosen, probeAt = keepPos ?: Store.resumeEpisode(title, ep) ?: 0.0)?.let { chosen = it; if (!sameEpisode) say("AniLibria: видео с их сервера") }
                }
                currentCoroutineContext().ensureActive()
                if (generation != loadGeneration) return@launch
                player = chosen
                Store.setPlaybackChoice(title, chosen)
                val local = Store.resumeEpisode(title, ep)
                val remote = chosen.serverTimecode?.takeIf { it > 5 && (route.episodeId != ep.id || local == null) }
                var startAt = keepPos ?: (if (!startedOnce) route.startAt ?: (if (route.fromStart) 0.0 else null) else null) ?: local ?: remote ?: 0.0
                var recapNote: String? = null
                if (keepPos == null && route.startAt == null) ru.qmods.anixq.tv.data.Recap.adjust(title.id, ep.id, startAt).let { (a, n) -> startAt = a; recapNote = n }
                startedOnce = true
                if (chosen.isNative) startNative(chosen, startAt, qualityKey) else startKodik(chosen, startAt)
                if (recapNote != null) say(recapNote!!) else if (startAt > 5 && keepPos == null) say("Продолжаем с ${fmt(startAt)}")
                currentCoroutineContext().ensureActive()
                if (generation == loadGeneration) message = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == loadGeneration) { message = e.message ?: "Не удалось загрузить серию"; failed = true }
            } finally {
                if (generation == loadGeneration) loading = false
            }
        }
    }

    private suspend fun startNative(p: Player, startAt: Double, qualityKey: String?) {
        val keys = p.hrefs.keys.sortedByDescending { qualityHeight(it) }
        // Keeps the quality of the previous episode (so the file queued in advance is the one played).
        val q = qualityKey?.takeIf { it in keys } ?: quality?.takeIf { it in keys }
            ?: keys.firstOrNull { (qualityHeight(it)) <= Store.preferredQuality } ?: keys.last()
        quality = q
        val href = p.hrefs.getValue(q)
        // A full link (AniLibria) is played as is, no AnimeLib mirrors.
        val direct = href.startsWith("http")
        networkKey=network()
        servers = if (direct) listOf("") else Api.rankServers(href,networkKey)
        serverIdx = 0
        kodik?.release(); kodik = null
        native = true
        val e = exo ?: ExoEngine(context) { err -> onNativeError(err) }.also { exo = it }
        currentUrl = if (direct) href else Api.videoUrl(servers[0], href)
        e.load(currentUrl!!, startAt, p.subtitles, upscale, p.headers, p.mimeTypes[q])
        ru.qmods.anixq.tv.data.Room.sendState()
        e.setAutomaticQuality(q.equals("auto", true) || Store.automaticQuality)
        e.setSubtitles(subtitlesOn)
        if (speed != 1f) e.exo.setPlaybackSpeed(speed)
    }

    private fun startKodik(p: Player, startAt: Double) {
        exo?.pause()
        native = false
        quality = null
        val k = kodik ?: KodikEngine(context).also { kodik = it }
        currentUrl = Api.kodikUrl(p.kodikSrc!!)
        k.load(currentUrl!!, startAt)
        ru.qmods.anixq.tv.data.Room.sendState()
    }

    /** AniLibria's server failed for this episode: AnimeLib's copy of the same dub from here on. */
    private val refreshAttempts = HashMap<String, Int>()
    private var avoidLibria = false
    private var startWatchdog = 0L

    private fun onNativeError(err: String) {
        val p = player ?: return
        if (exo?.effectsActive == true && exo?.effectFailure == true) { upscaleFailed("ошибка обработки видео: $err"); return }
        if (p.isExternalEmbed) {
            val at = exo?.videoSafePosition ?: pos
            pos = at
            val key = "${episode?.id}:${p.team.id}"
            val count = refreshAttempts[key] ?: 0
            if (count < 1) {
                refreshAttempts[key] = count + 1
                load(index, teamId = p.team.id, keepPos = at)
            } else { message = "${p.balancer ?: "Источник"}: $err. Выберите другой источник или озвучку"; failed = true }
            return
        }
        if (p.isLibria) {
            avoidLibria = true
            ru.qmods.anixq.tv.data.Libria.markFailed()
            say("AniLibria не отвечает — берём видео с AnimeLib")
            load(index, teamId = players.firstOrNull { it.source == "animelib" && it.team.name == p.team.name }?.team?.id, keepPos = exo?.videoSafePosition ?: pos)
            return
        }
        val href = quality?.let { p.hrefs[it] } ?: return
        val at = exo?.videoSafePosition ?: pos
        if (servers.size>1) Api.failedMirror(networkKey,servers[serverIdx])
        if (serverIdx + 1 < servers.size) {
            serverIdx += 1
            say("Зеркало ${serverIdx + 1}…")
            reloadMirror(p,href,at)
            return
        }
        val k = players.firstOrNull { it.team.id == p.team.id && it.isKodik } ?: players.firstOrNull { it.isKodik }
        if (k != null) { say("Видео не грузится — включаем Kodik"); player = k; startKodik(k, at); return }
        message = "Видео не загружается ($err)"; failed = true
    }

    /** Called every 250 ms from the screen. */
    fun tick() {
        if (loading || failed) return
        val e = engine ?: return
        pos = e.position; dur = e.duration; playing = e.isPlaying; buffering = e.isBuffering; ended = e.ended
        // Source race, second half: no picture 9 s after the start — the next source takes over (other mirror,
        // AnimeLib instead of AniLibria, Kodik last) instead of a spinner forever.
        exo?.let { x ->
            if (native && !x.firstFrame && x.loadedAt > 0 && x.loadedAt != startWatchdog && x.exo.playWhenReady && System.currentTimeMillis() - x.loadedAt > 9_000) {
                startWatchdog = x.loadedAt
                pos = x.videoSafePosition
                if (x.recoverPicture()) {
                    upscale = 0; compare = false; Upscaler.split = 0f
                    say("Восстанавливаем изображение без видеоэффектов")
                    return
                }
                onNativeError("нет картинки 9 с")
                return
            }
        }
        // A ticking audio clock is not proof of video playback: don't auto-skip or mark unseen frames watched.
        if (native && exo?.firstFrame != true) {
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) { sleepAt = 0; e.pause(); playing = false; say("Таймер сна: пауза") }
            return
        }
        // Once we know the length, look up community opening/ending times if AnimeLib has none.
        val ep0 = episode
        // Opening / ending from every provider (AniLibria, AniSkip…) when the source's own marks miss one of them.
        val own = player?.segments.orEmpty()
        if (ep0 != null && (dur > 60 || (dur <= 0 && pos > 15)) && aniSkipAsked != ep0.id && (own.none { it.isOpening } || own.none { it.isEnding })) {
            aniSkipAsked = ep0.id
            scope.launch { val g = loadGeneration; val segments = ru.qmods.anixq.tv.data.SkipTimes.find(title, ep0.number, dur, own); if (g == loadGeneration && episode?.id == ep0.id) extraSegments = segments }
        }
        if (toast != null && System.currentTimeMillis() - toastAt > 2500) toast = null
        if (!native && kodik?.stuck == true && !kodikStuck) kodikStuck = true
        // Proof it works: the GPU pipeline reports the real sizes once it processes frames.
        if (native && upscale > 0) {
            val info = Upscaler.lastInfo
            if (info.isNotEmpty() && info != announced && exo?.firstFrame == true) { announced = info; say("Апскейлер работает: $info") }
        }
        if (upscaleMode(upscale).chain.any { it != "lanczos" && it != "rcas" && it != "easu" && it != "sgsr" } && Anime4K.supported == false) {
            say("Нейросеть не поддерживается этой приставкой — включён FSR 1")
            setUpscaleMode(16)
        }
        // The box can't keep up with the upscaler: switch it off rather than stutter.
        if (native && upscale > 0 && playing && (exo?.recentDrops ?: 0) > 45) {
            val neural = upscaleMode(upscale).chain.any { it != "lanczos" && it != "rcas" && it != "easu" && it != "sgsr" }
            if (neural) {
                setUpscaleMode(16)
                say("Нейросеть не успевает обрабатывать кадры — включён более лёгкий FSR 1")
            } else if (upscale == 16 || upscale == 2) {
                setUpscaleMode(17)
                say("FSR не успевает — включён самый лёгкий SGSR")
            } else {
                setUpscaleMode(0)
                say("Апскейлер выключен: приставке не хватает мощности (пропуск кадров)")
            }
        }
        if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) { sleepAt = 0; e.pause(); playing = false; saveProgress(force = true); say("Таймер сна: пауза") }
        if (sleepAfterEpisode && ended) { sleepAfterEpisode = false; saveProgress(force = true); say("Таймер сна: серия закончилась") }
        // Auto-skip the opening once per episode.
        if (ep0 != null && dur > 60 && recapAsked != ep0.id) {
            recapAsked = ep0.id
            (title.malId ?: title.shikiId)?.let { mal -> scope.launch { val g = loadGeneration; val segment = ru.qmods.anixq.tv.data.AniSkip.recap(mal, ep0.number, dur); if (g == loadGeneration && episode?.id == ep0.id) recap = segment } }
        }
        if ((Store.autoSkipOpening || Store.marathon) && !recapSkipped && inRecap) skipRecap(auto = true)
        val op = opening
        if ((Store.autoSkipOpening || Store.marathon) && op != null && !openingSkipped && pos >= op.from && pos < op.to - 3) skipOpening(auto = true)
        // Marathon: straight on once the ending (and preview) begins.
        val ed = ending
        if (!hasNext && !ratePrompt && dur > 300 && (ended || inEnding || dur - pos <= 45) && title.statusId == 2
            && Store.rating(title.id) == null && !Store.ratePrompted(title.id)) {
            Store.markRatePrompted(title.id)
            ratePrompt = true
        }
        if (Store.marathon && hasNext && ed != null && !endingSkipped && !breakPrompt && !sleepAfterEpisode && pos >= ed.from + 1 && pos < ed.to) {
            endingSkipped = true
            if (!viewedSent) episode?.let { ep -> viewedSent = true; Store.markWatched(title, ep); scope.launch { if (player?.isExternalEmbed != true) Api.markViewed(ep.id, player?.playerId) } }
            autoAdvance()
            return
        }
        // Watched at 90 %.
        if (!viewedSent && dur > 60 && pos / dur >= 0.9) {
            viewedSent = true
            episode?.let { ep ->
                Store.markWatched(title, ep)
                scope.launch { if (player?.isExternalEmbed != true) Api.markViewed(ep.id, player?.playerId) }
                ru.qmods.anixq.tv.data.Shiki.markEpisode(title.shikiId, ep.number)
            }
        }
        // Keep the phone remote up to date (every 5 s, and right away on play/pause).
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastStatePush > 5_000 || playing != lastPlaying) {
            lastStatePush = nowMs; lastPlaying = playing
            ru.qmods.anixq.tv.data.Remote.publishState()
        }
        // Next episode: where it is (right after this one starts), then its video queued 3 minutes before the end.
        if (hasNext && player?.isExternalEmbed != true && !nextLooked && native && pos > 15) {
            nextLooked = true
            val next = episodes[index + 1]
            scope.launch { runCatching { Api.players(next.id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { playersCache[next.id] = it } }
        }
        if (hasNext && player?.isExternalEmbed != true && !prefetched && native && dur > 0 && dur - pos < 180) {
            prefetched = true
            val next = episodes[index + 1]
            val generation = loadGeneration
            val sourceEngine = exo
            scope.launch {
                runCatching {
                    val ps = playersCache[next.id] ?: AnimeSources.players(title, next, includeExternal = false).also { playersCache[next.id] = it }
                    var p = ps.firstOrNull { it.team.id == player?.team?.id && it.isNative }
                    // AniLibria now: queue their file of the next episode (the one the player will pick).
                    if (player?.isLibria == true) {
                        val base = p ?: ps.firstOrNull { it.team.id == player?.team?.id } ?: return@runCatching
                        p = ru.qmods.anixq.tv.data.Libria.player(title, next.number, base)
                    }
                    if (p == null) return@runCatching
                    val keys = p.hrefs.keys.sortedByDescending { qualityHeight(it) }
                    // The same quality the player will pick, so the queued file is exactly the one played next.
                    val q = quality?.takeIf { it in keys }
                        ?: keys.firstOrNull { (qualityHeight(it)) <= Store.preferredQuality } ?: keys.last()
                    val href = p.hrefs.getValue(q)
                    if (generation != loadGeneration || loading || sourceEngine !== exo) return@runCatching
                    if (href.startsWith("http")) { sourceEngine?.queueNext(href, p.subtitles, p.headers, p.mimeTypes[q]); return@runCatching }
                    val server = Api.rankServers(href,network()).firstOrNull() ?: return@runCatching
                    if (generation == loadGeneration && !loading && sourceEngine === exo)
                        sourceEngine?.queueNext(Api.videoUrl(server, href), p.subtitles, p.headers, p.mimeTypes[q])
                }
            }
        }
        watchStalls()
        saveProgress()
    }

    // Only sustained buffering counts; quality changes are opt-in and share a conservative cooldown.
    private fun watchStalls() {
        if (!native || loading || message != null) return
        exo?.setAutomaticQuality(quality.equals("auto", true) || Store.automaticQuality)
        val action = recovery.update(android.os.SystemClock.elapsedRealtime(),
            buffering && exo?.exo?.playWhenReady == true && pos > 2, Store.automaticQuality)
        if (action == StallRecovery.Action.NONE) return
        val p = player ?: return
        val keys = p.hrefs.keys.sortedByDescending { qualityHeight(it) }
        val i = keys.indexOf(quality)
        val href = quality?.let { p.hrefs[it] } ?: return
        if (href.startsWith("file:")) return
        if (action == StallRecovery.Action.LOWER_QUALITY && i >= 0 && i + 1 < keys.size) {
            say("Сеть долго нестабильна — включаем ${keys[i + 1]}")
            load(index, keepPos = pos, qualityKey = keys[i + 1])
            return
        }
        if (p.isLibria || p.isExternalEmbed) { onNativeError("stall"); return }
        if (servers.size < 2) return
        Api.failedMirror(networkKey,servers[serverIdx])
        serverIdx = (serverIdx + 1) % servers.size
        say("Видео подвисло — пробуем другой сервер в том же качестве")
        reloadMirror(p,href,pos)
    }

    private fun reloadMirror(p:Player,href:String,at:Double) {
        val url=Api.videoUrl(servers[serverIdx],href)
        currentUrl=url
        exo?.let { engine ->
            engine.load(url,at,p.subtitles,upscale,p.headers,quality?.let { p.mimeTypes[it] })
            engine.setSubtitles(subtitlesOn)
            engine.exo.setPlaybackSpeed(speed)
        }
    }

    fun saveProgress(force: Boolean = false) {
        if (native && exo?.firstFrame != true) return
        if (loading) return
        val ep = episode ?: return
        val p = player ?: return
        if (dur <= 0 || pos < 3) return
        val now = System.currentTimeMillis()
        if (force || (playing && now - lastSaved > 10_000)) {
            lastSaved = now
            Store.updateProgress(title, ep, p.team, pos, dur, p)
            ru.qmods.anixq.tv.data.WatchNext.update(title, ep, p.team.id, pos, dur, hasNext, force)
        }
        if (force || (playing && now - lastRemote > 30_000)) {
            lastRemote = now
            val at = pos
            scope.launch { if (!p.isExternalEmbed) Api.saveTimecode(ep.id, p.playerId, at) }
        }
    }

    fun toggle() {
        if (loading) return
        val e = engine ?: return
        if (playing) { e.pause(); playing = false; saveProgress(force = true) } else { e.play(); playing = true }
        ru.qmods.anixq.tv.data.Room.sendState()
    }

    fun seekBy(d: Double) {
        val e = engine ?: return
        val target = (pos + d).coerceIn(0.0, if (dur > 0) dur - 1 else Double.MAX_VALUE)
        e.seek(target); pos = target
        if (d < 0) nextDismissed = false
        ru.qmods.anixq.tv.data.Room.sendState()
    }

    fun skipOpening(auto: Boolean = false) {
        val op = opening ?: return
        engine?.seek(op.to); pos = op.to
        openingSkipped = true
        say(if (auto) "Опенинг пропущен" else "Пропущено")
    }

    fun next() { if (hasNext) load(index + 1) }
    fun prev() { if (hasPrev) load(index - 1) }

    fun release() {
        optionsJob?.cancel()
        saveProgress(force = true)
        ++loadGeneration
        loadJob?.cancel()
        Sync.flush()
        exo?.release(); kodik?.release()
        exo = null; kodik = null
    }
}

private enum class Panel { NONE, EPISODES }

@Composable
fun PlayerScreen(nav: Nav, route: PlayerRoute) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val m = remember(route) { PlayerModel(context, scope, route.title, route) }
    val frameTranslation = remember(m) {
        FrameTranslationController(context.applicationContext,scope,ru.qmods.anixq.tv.data.ocr.BundledTvFrameOcrRecognizer(),m::say)
    }
    val translationState by frameTranslation.state.collectAsState()
    DisposableEffect(frameTranslation) { onDispose { frameTranslation.dispose() } }
    val glass = tvPlayerGlass()
    var controls by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var lastInput by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seekAcc by remember { mutableDoubleStateOf(0.0) }
    var seekAt by remember { mutableLongStateOf(0L) }
    val root = remember { FocusRequester() }
    var swallowUp by remember { mutableStateOf<Key?>(null) }
    val playBtn = remember { FocusRequester() }
    val skipBtn = remember { FocusRequester() }
    val glassUtilityFocus = remember { GlassPlayerUtility.entries.associateWith { FocusRequester() } }
    val glassEpisodesBtn = glassUtilityFocus.getValue(GlassPlayerUtility.EPISODES)
    var restoreUtility by remember { mutableStateOf<GlassPlayerUtility?>(null) }

    // Booleans derived from the playback position: the screen redraws when they flip, not 4× a second.
    val showNext by remember(m) { derivedStateOf { m.showNext } }
    val inOpening by remember(m) { derivedStateOf { m.inOpening && !m.openingSkipped } }
    val inRecap by remember(m) { derivedStateOf { m.inRecap && !m.recapSkipped } }
    val countdown by remember(m) { derivedStateOf { m.countdown } }

    LaunchedEffect(m) { m.start() }
    // TV switched off / Home pressed mid-episode: pause and send the exact position right away
    // (otherwise the phone could be up to one 10-second save behind).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val translationMenuOpen by rememberUpdatedState(dialog != null || panel != Panel.NONE || m.breakPrompt || m.ratePrompt || seekAcc != 0.0)
    LaunchedEffect(m, frameTranslation, lifecycle) {
        while (true) {
            frameTranslation.tick(m.exo, m.native && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),
                !m.loading && !m.buffering && !m.failed && !m.ended, m.playing, translationMenuOpen)
            delay(250)
        }
    }
    DisposableEffect(lifecycle, m) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) frameTranslation.suspendCapture()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (m.playing) m.toggle() else m.saveProgress(force = true)
                ru.qmods.anixq.tv.data.Sync.flush()
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    DisposableEffect(m) {
        ru.qmods.anixq.tv.data.Remote.target = m
        ru.qmods.anixq.tv.data.Room.player = m
        onDispose {
            if (ru.qmods.anixq.tv.data.Room.player === m) { ru.qmods.anixq.tv.data.Room.player = null; ru.qmods.anixq.tv.data.Room.leave() }
            m.release()
            if (ru.qmods.anixq.tv.data.Remote.target === m) ru.qmods.anixq.tv.data.Remote.target = null
            ru.qmods.anixq.tv.data.Remote.publishState()
        }
    }
    LaunchedEffect(m) {
        while (true) {
            m.tick()
            if (seekAcc != 0.0 && System.currentTimeMillis() - seekAt > 1200) seekAcc = 0.0
            if (controls && panel == Panel.NONE && dialog == null && m.playing && System.currentTimeMillis() - lastInput > 5000) controls = false
            // Paused and untouched: fold the panel into the calm pause screen.
            if (controls && panel == Panel.NONE && dialog == null && !m.playing && m.message == null && System.currentTimeMillis() - lastInput > 9000) controls = false
            delay(250)
        }
    }
    // Countdown to the next episode.
    var count by remember { mutableIntStateOf(10) }
    val counting = showNext && countdown && dialog == null && panel == Panel.NONE
    LaunchedEffect(counting, m.episode?.id) {
        val episodeId = m.episode?.id
        count = if (m.ended || Store.marathon) 3 else 10
        while (counting && count > 0) { delay(1000); count -= 1 }
        if (count == 0 && m.showNext && m.countdown && m.episode?.id == episodeId) m.autoAdvance()
    }
    LaunchedEffect(controls, panel, dialog) {
        delay(60)
        if (dialog != null || panel != Panel.NONE) return@LaunchedEffect
        if (glass && controls && restoreUtility != null) {
            val target = restoreUtility?.let { glassUtilityFocus[it] }
            val restored = target != null && runCatching { target.requestFocus(); true }.getOrDefault(false)
            if (!restored) runCatching { playBtn.requestFocus() }
            restoreUtility = null
        } else runCatching { if (controls) (if (inOpening) skipBtn else playBtn).requestFocus() else root.requestFocus() }
    }

    fun closeEpisodes() {
        panel = Panel.NONE
        if (glass) {
            controls = true
            lastInput = System.currentTimeMillis()
        }
    }

    fun closeOptions() {
        dialog = null
        if (glass) {
            controls = true
            lastInput = System.currentTimeMillis()
        }
    }

    fun openGlassOption(key: String, utility: GlassPlayerUtility) {
        restoreUtility = utility
        dialog = key
    }

    val optionMenu = playerOptionMenu(m, dialog, glass, frameTranslation, translationState) { next ->
        if (next == null) closeOptions() else dialog = next
    }

    fun show() { controls = true; lastInput = System.currentTimeMillis() }
    fun exit() { m.release(); nav.pop() }
    m.onExit = { exit() }

    fun handlePlayerBack() {
        when {
            dialog != null -> closeOptions()
            panel != Panel.NONE -> closeEpisodes()
            controls -> controls = false
            showNext && !m.nextDismissed -> m.nextDismissed = true
            else -> exit()
        }
    }
    BackHandler { handlePlayerBack() }
    // TV buttons and embedded views may consume the first Back before Compose's dispatcher.
    // Intercept only player chrome; real modal windows and hidden playback keep their usual Back behavior.
    val remoteBack by rememberUpdatedState<() -> Boolean>({
        if (m.breakPrompt || m.ratePrompt || (dialog != null && (!glass || dialog == "room" || dialog == "constructor")) ||
            (dialog == null && panel == Panel.NONE && !controls && !(showNext && !m.nextDismissed))) false
        else { handlePlayerBack(); true }
    })
    val activity = remember(context) {
        generateSequence<Context>(context) { current -> (current as? android.content.ContextWrapper)?.baseContext?.takeIf { it !== current } }
            .filterIsInstance<ru.qmods.anixq.tv.MainActivity>().firstOrNull()
    }
    DisposableEffect(activity) {
        val handler: () -> Boolean = { remoteBack() }
        activity?.playerBackHandler = handler
        onDispose { if (activity?.playerBackHandler === handler) activity?.playerBackHandler = null }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { ev ->
                lastInput = System.currentTimeMillis()
                // The release of a press we already handled must not reach the button that just got focus
                // (OK = pause + show panel; its key-up would "click" Play and resume at once).
                if (ev.type == KeyEventType.KeyUp && swallowUp != null && ev.key == swallowUp) { swallowUp = null; return@onPreviewKeyEvent true }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key.nativeKeyCode) {
                    AKey.KEYCODE_MEDIA_PLAY_PAUSE, AKey.KEYCODE_MEDIA_PLAY, AKey.KEYCODE_MEDIA_PAUSE -> { m.toggle(); true }
                    AKey.KEYCODE_MEDIA_FAST_FORWARD -> { m.seekBy(30.0); true }
                    AKey.KEYCODE_MEDIA_REWIND -> { m.seekBy(-30.0); true }
                    AKey.KEYCODE_MEDIA_NEXT, AKey.KEYCODE_CHANNEL_UP -> { m.next(); true }
                    AKey.KEYCODE_MEDIA_PREVIOUS, AKey.KEYCODE_CHANNEL_DOWN -> { m.prev(); true }
                    else -> false
                }
            }
            .focusRequester(root)
            .onKeyEvent { ev ->
                if (controls || panel != Panel.NONE || (glass && dialog != null) || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (ev.nativeKeyEvent.repeatCount == 0 && (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)) swallowUp = ev.key
                val repeat = ev.nativeKeyEvent.repeatCount
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        when {
                            m.kodikStuck -> m.kodikInteractive()
                            m.failed -> m.load(m.index)
                            showNext -> m.next()
                            inRecap -> m.skipRecap()
                            inOpening -> m.skipOpening()
                            else -> { m.toggle(); if (!m.playing) show() }
                        }
                        true
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val step = if (repeat > 8) 30.0 else 10.0
                        val d = if (ev.key == Key.DirectionRight) step else -step
                        m.seekBy(d); seekAcc += d; seekAt = System.currentTimeMillis()
                        true
                    }
                    Key.DirectionUp -> { show(); true }
                    Key.DirectionDown -> { restoreUtility = null; panel = Panel.EPISODES; true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        // Video
        m.exo?.let { e -> if (m.native) AndroidView(factory = { e.view }, modifier = Modifier.fillMaxSize()) }
        m.kodik?.let { k -> if (!m.native) AndroidView(factory = { k.view }, modifier = Modifier.fillMaxSize()) }

        if (m.kodikStuck) {
            Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(18.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Плеер Kodik не запустился сам", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Нажмите OK — пульт перейдёт в Kodik, там нажмите «Play».\nБез рекламы и без этого шага — войдите в AnimeLib.",
                    fontSize = 16.sp, color = Color.White.copy(alpha = 0.8f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }

        // Loading / error
        if (m.message != null || (m.buffering && m.native && m.exo != null)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Spacer(Modifier.height(14.dp))
                m.message?.let { Text(it, fontSize = 18.sp, color = Color.White) }
                if (m.failed) {
                    Spacer(Modifier.height(10.dp))
                    Text("OK — попробовать снова · Назад — выйти", fontSize = 14.sp, color = C.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.sourceOptions.isNotEmpty()) PillButton("Источник") { dialog = "source" }
                        if (m.balancerOptions.size > 1) PillButton("Балансер") { dialog = "balancer" }
                        if (m.dubOptions.size > 1) PillButton("Озвучка") { dialog = "dub" }
                    }
                }
            }
        }

        // Seek feedback without the full panel: slim bar + time at the bottom, like a TV box player.
        if (seekAcc != 0.0 && !controls && (!glass || (panel == Panel.NONE && dialog == null)))
            SeekPreview(m, seekAcc, Modifier.align(Alignment.BottomCenter))

        // Toast
        m.toast?.let {
            if (glass) TvGlassMaterial(Modifier.align(Alignment.TopCenter).padding(top = 28.dp),
                radius = 24.dp, optical = false, strong = true, clear = true) {
                Text(it, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            } else Text(it, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50)).padding(horizontal = 20.dp, vertical = 10.dp))
        }

        // Pause screen: what you're watching, calmly, until you press OK.
        AnimatedVisibility(!controls && !m.playing && m.message == null && !showNext && panel == Panel.NONE &&
            !translationState.hasResult && !translationState.working && translationState.displayStatus==null &&
            (!glass || dialog == null) && seekAcc == 0.0 && m.dur > 0,
            enter = fadeIn(tween(500)), exit = fadeOut(tween(150)), modifier = Modifier.fillMaxSize()) { PauseScreen(m) }

        // Skip opening — big and obvious, OK does it
        if (!controls && panel == Panel.NONE && (!glass || dialog == null) && inRecap && !Store.autoSkipOpening && !Store.marathon && seekAcc == 0.0) {
            ActionCard("Пропустить пересказ", "нажмите OK", Modifier.align(Alignment.BottomEnd).padding(48.dp))
        }
        if (!controls && panel == Panel.NONE && (!glass || dialog == null) && inOpening && !Store.autoSkipOpening && seekAcc == 0.0) {
            ActionCard("Пропустить опенинг", "нажмите OK", Modifier.align(Alignment.BottomEnd).padding(48.dp))
        }

        // Next episode
        if (!controls && panel == Panel.NONE && (!glass || dialog == null) && showNext && seekAcc == 0.0) {
            val ep = m.episodes.getOrNull(m.index + 1)
            ActionCard("Серия ${ep?.number ?: ""}" + (ep?.let { ru.qmods.anixq.tv.data.Spoilers.title(m.title.id, it) }?.takeIf { !it.startsWith("Серия") }?.let { " · $it" } ?: ""),
                if (countdown) "через $count с  ·  OK — сейчас" else "OK — смотреть следующую",
                Modifier.align(Alignment.BottomEnd).padding(48.dp), progress = if (countdown) count / if (m.ended || Store.marathon) 3f else 10f else null)
        }

        // Watch-together: friends' chat, reactions and polls over the picture.
        RoomOverlay(Modifier.fillMaxSize())

        // Glass owns one continuous overlay layout. Its panel and rail use one animated width,
        // so opening Episodes never replaces or jumps the timeline to another composition.
        if (glass) {
            GlassPlayerChrome(m, controls, panel == Panel.EPISODES, playBtn, skipBtn, glassEpisodesBtn,
                onAny = { lastInput = System.currentTimeMillis() },
                onEpisodes = { restoreUtility = GlassPlayerUtility.EPISODES; panel = Panel.EPISODES },
                onPickEpisode = { i -> restoreUtility = null; panel = Panel.NONE; controls = false; m.load(i) },
                onCloseEpisodes = { closeEpisodes() },
                onDub = { openGlassOption("dub", GlassPlayerUtility.DUB) },
                onQuality = { openGlassOption("quality", GlassPlayerUtility.QUALITY) },
                onHide = { controls = false },
                onMore = { openGlassOption("more", GlassPlayerUtility.MORE) },
                onSource = { openGlassOption("source", GlassPlayerUtility.SOURCE) },
                onBalancer = { openGlassOption("balancer", GlassPlayerUtility.BALANCER) },
                onQuickOption = { action, key -> openGlassOption(key, action) },
                optionDrawer = optionMenu, onCloseOptions = { closeOptions() }, optionFocus = glassUtilityFocus)
        } else {
            // Existing controls and bottom episode shelf for Classic, Panorama and Neon.
            AnimatedVisibility(controls && panel == Panel.NONE, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Controls(m, playBtn, skipBtn, onAny = { lastInput = System.currentTimeMillis() },
                    onEpisodes = { panel = Panel.EPISODES }, onDub = { dialog = "dub" }, onQuality = { dialog = "quality" },
                    onHide = { controls = false }, onMore = { dialog = "more" }, onSource = { dialog = "source" }, onBalancer = { dialog = "balancer" })
            }
            AnimatedVisibility(panel == Panel.EPISODES, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)) {
                EpisodesPanel(m) { i -> panel = Panel.NONE; controls = false; m.load(i) }
            }
        }
        // Real Compose result, painted last above both the native surface and controls.
        if (m.native && dialog == null && panel == Panel.NONE) {
            val result=translationState.resultText
            if(result!=null) {
                FrameTranslationOverlay(translationState,Modifier.fillMaxSize().zIndex(20f))
            } else translationState.displayStatus?.let { status ->
                Column(Modifier.align(Alignment.Center).zIndex(19f).widthIn(max=560.dp).background(Color.Black.copy(alpha=.86f),
                    RoundedCornerShape(18.dp)).padding(horizontal=22.dp,vertical=15.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    if(translationState.working || translationState.modelPreparing) { Spinner(); Spacer(Modifier.height(8.dp)) }
                    Text(status,fontSize=19.sp,color=Color.White,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }

    // Marathon: a break instead of the next episode every few in a row.
    if (m.breakPrompt) ChoiceDialog("Уже ${ru.qmods.anixq.tv.data.Marathon.BREAK_AFTER} серии подряд — может, перерыв?",
        listOf(Choice("Ещё одну", hint = "следующая серия"), Choice("Перерыв", hint = "пауза, продолжите когда захотите")),
        { m.breakPrompt = false }) { i -> m.breakPrompt = false; if (i == 0) m.next() }

    if (m.ratePrompt) RateDialog(m.title, { m.ratePrompt = false }) { score ->
        m.ratePrompt = false
        Store.setRating(m.title.id, score)
        if (Store.shikiJson != null && m.title.shikiId != null) {
            ru.qmods.anixq.tv.data.Shiki.setScore(m.title.shikiId, score) { ok -> m.say(if (ok) "Оценка $score — в профиле Shikimori" else "Оценка $score сохранена") }
        } else m.say("Оценка $score сохранена")
    }


    if (dialog == "room") RoomDialog(onClose = { closeOptions() })
    else if (glass && dialog == "constructor") PlayerConstructorDialog(onClose = { closeOptions() })
    else if (!glass) optionMenu?.let { menu ->
        ChoiceDialog(menu.title, menu.choices, { closeOptions() }, menu.onPick)
    }
}

/** Shared list model. Classic/Neon/Panorama retain ChoiceDialog presentation and these callbacks. */
internal data class GlassPlayerOptionDrawer(
    val key: String, val title: String, val choices: List<Choice>, val onPick: (Int) -> Unit,
)

internal fun glassPlayerInitialChoice(choices: List<Choice>): Int =
    if (choices.isEmpty()) -1 else choices.indexOfFirst { it.selected }.coerceAtLeast(0)

private fun playerOptionMenu(m: PlayerModel, key: String?, glass: Boolean, frameTranslation: FrameTranslationController, translationState: FrameTranslationState, setDialog: (String?) -> Unit): GlassPlayerOptionDrawer? {
    val kind = key ?: return null
    fun menu(title: String, choices: List<Choice>, pick: (Int) -> Unit) =
        GlassPlayerOptionDrawer(kind, title, choices) { index -> if (index in choices.indices) pick(index) }
    return when (kind) {
        "source" -> {
            val sources = m.sourceOptions.toList()
            menu("Источник", sources.map { source -> Choice(ru.qmods.anixq.tv.data.playbackSourceLabel(source), source == m.player?.source) }) { i ->
                setDialog(null); m.selectSource(sources[i])
            }
        }
        "balancer" -> {
            val balancers = m.balancerOptions.toList()
            menu("Балансер", balancers.map { Choice(PlaybackLabels.balancer(it), it == m.player?.balancer) }) { i ->
                setDialog(null); m.selectBalancer(balancers[i])
            }
        }
        "dub" -> {
            val teams = m.dubOptions.groupBy { it.team.id }.values.map { ps -> ps.first().team to ps }
            menu("Озвучка", teams.map { (t, _) ->
                Choice(PlaybackLabels.dub(t.name), t.id == m.player?.team?.id, if (t.isSubtitles) "Субтитры" else null)
            }) { i ->
                setDialog(null)
                val t = teams[i].first
                Store.setDubs(listOf(t.name) + Store.dubs.filter { !it.equals(t.name, true) })
                m.load(m.index, teamId = t.id, keepPos = m.pos, selected = teams[i].second.first())
            }
        }
        "more" -> {
            // Keep each displayed row next to its action key, so live source updates cannot
            // shift the selected row to a different operation.
            val opts = buildList<Pair<String, Choice>> {
                if (m.sourceOptions.size > 1) add("source" to Choice("Источник", hint = m.player?.sourceLabel))
                if (m.balancerOptions.size > 1) add("balancer" to Choice("Балансер", hint = m.player?.balancer))
                // All hidden quick actions remain reachable from the mandatory More menu.
                if (glass) {
                    if (m.players.map { it.team.id }.distinct().size > 1)
                        add("dub" to Choice("Озвучка", hint = m.player?.team?.name?.let(PlaybackLabels::dub)))
                    add("quality" to Choice("Качество", hint = m.quality ?: "Kodik"))
                    if (m.opening == null) add("skip85" to Choice("Пропустить 85 секунд"))
                    if (m.pos > 60) add("restart" to Choice("Начать серию сначала"))
                }
                if (m.native) add("restorePicture" to Choice("Восстановить изображение", hint = "Перезапустить видео без эффектов"))
                if (m.native) add("speed" to Choice("Скорость", hint = speedLabel(m.speed)))
                if (m.native && m.player?.subtitles?.isNotEmpty() == true)
                    add("subs" to Choice("Субтитры", hint = if (m.subtitlesOn) "включены" else "выключены"))
                if (m.native) add("upscale" to Choice("Апскейлер", hint = upscaleMode(m.upscale).name +
                    (Upscaler.lastInfo.takeIf { m.upscale > 0 && it.isNotEmpty() }?.let { " · $it" } ?: "")))
                if (m.native) add("color" to Choice("Цвет картинки", hint = Picture.presets.firstOrNull { it.second == ColorTuning.value }?.first ?: "свой"))
                if (m.native) add("sound" to Choice("Звук", hint = SoundMode.current.title))
                add("marathon" to Choice("Режим марафона", hint = if (Store.marathon) "включён: без опенингов и эндингов, серии подряд" else "выключен"))
                add("room" to Choice("Смотреть вместе", hint = if (ru.qmods.anixq.tv.data.Room.roomId.value != null) "комната открыта" else "друзья с телефона или браузера"))
                add("sleep" to Choice("Таймер сна", hint = when {
                    m.sleepAfterEpisode -> "после этой серии"
                    m.sleepAt > 0 -> "через ${((m.sleepAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)} мин"
                    else -> "выключен"
                }))
                if (m.native) {
                    add("frameTranslate" to Choice("Перевод надписей", hint = if (translationState.automatic) "авто" else "выключен"))
                    add("frame" to Choice("Кадр в заставку", hint = "этот момент появится в заставке ТВ"))
                }
                if (glass) add("constructor" to Choice("Конструктор плеера", hint = "Порядок и видимость быстрых действий"))
            }
            menu("Ещё", opts.map { it.second }) { i ->
                when (val k = opts[i].first) {
                    "restorePicture" -> { setDialog(null); m.restorePicture() }
                    "skip85" -> { setDialog(null); m.seekBy(85.0) }
                    "restart" -> { setDialog(null); m.seekBy(-m.pos) }
                    "subs" -> { setDialog(null); m.toggleSubtitles() }
                    "frame" -> { setDialog(null); m.exo?.captureFrame { b -> if (b != null && SaverFrames.save(b, m.title.title)) m.say("Кадр добавлен в заставку") else m.say("Не удалось взять кадр") } }
                    "marathon" -> { setDialog(null); Store.marathon = !Store.marathon; m.say(if (Store.marathon) "Марафон: без опенингов и эндингов, серии подряд" else "Марафон выключен") }
                    else -> setDialog(k)
                }
            }
        }
        "frameTranslate" -> {
            val cloud=translationState.mode==FrameTranslationMode.CLOUD
            val choices = buildList {
                add("mode" to Choice("Режим распознавания", hint=if(cloud)"Облачный · точнее" else "Резервный · только текст (японский)"))
                if(!cloud) add("cloudRecommended" to Choice("Точный облачный перевод",hint="Рекомендуется для сложных надписей"))
                add("language" to Choice("Язык надписей", hint = translationState.script.frameLanguageLabel()))
                if(!cloud && translationState.textServerAllowed) add("revoke" to Choice("Отозвать разрешение на передачу текста"))
                if(!cloud) add("model" to Choice(if(translationState.modelPreparing)"Остановить ожидание модели" else "Проверить модель",
                    hint=translationState.modelStatus?.let{value->value.message+(value.progress?.let{" · ${(it*100).toInt()}%"}?:"")}))
                if(translationState.status!=null) add("status" to Choice("Последнее сообщение",hint=translationState.status))

                add("manual" to Choice("Перевести текущий кадр", hint=if(cloud) "С паузой; кадр отправляется серверу" else "С паузой; только текст отправляется серверу"))
                add("auto" to Choice(if(translationState.automatic) "Выключить автоперевод" else "Включить автоперевод", hint=if(cloud) "Редкие устойчивые кадры с вероятными надписями" else "Распознавание на ТВ, перевод текста сервером"))
                if(translationState.hasResult) {
                    add("showResult" to Choice("Показать перевод",hint=translationState.resultText))
                    add("clear" to Choice("Убрать перевод"))
                } else if(translationState.working) add("clear" to Choice("Отменить перевод"))
                else if(translationState.status!=null) add("dismissStatus" to Choice("Закрыть сообщение"))
            }
            menu("Перевод надписей", choices.map { it.second }) { i ->
                when (choices[i].first) {
                    "mode" -> setDialog("frameMode")
                    "cloudRecommended" -> setDialog("frameCloudConsent")
                    "language" -> setDialog("frameLanguage")
                    "revoke" -> frameTranslation.revokeTextServer()
                    "model" -> if(translationState.modelPreparing) frameTranslation.cancelModelPreparation() else frameTranslation.prepareLocalModel()
                    "status","showResult" -> setDialog(null)
                    "dismissStatus" -> { setDialog(null); frameTranslation.dismissStatus() }
                    "manual" -> { if(!cloud && !translationState.textServerAllowed) setDialog("frameTextConsent") else { setDialog(null); if (m.playing) m.toggle(); frameTranslation.translateFrame() } }
                    "auto" -> { if(!cloud && !translationState.textServerAllowed) setDialog("frameTextConsent") else { setDialog(null); frameTranslation.toggleAutomatic() } }
                    "clear" -> { setDialog(null); frameTranslation.clear() }
                }
            }
        }
        "frameTextConsent" -> {
            menu("Передача распознанного текста",listOf(
                Choice("Не разрешать",true),
                Choice("Разрешаю передачу текста",hint="Серверу AnixQ: только распознанные надписи; кадры и звук остаются на ТВ."),
            )) { i -> if(i==1) frameTranslation.allowTextServer(); setDialog("frameTranslate") }
        }
        "frameMode" -> {
            menu("Распознавание надписей", listOf(
                Choice("Облачный · рекомендуется", translationState.mode==FrameTranslationMode.CLOUD, "Точнее для сложных надписей; требует разрешения на отправку кадров."),
                Choice("Резервный · только текст", translationState.mode==FrameTranslationMode.LOCAL, "Японский; сложные надписи могут распознаваться неточно."),
            )) { i ->
                if(i==1){ frameTranslation.useLocalOcr(); setDialog("frameTranslate") }
                else setDialog("frameCloudConsent")
            }
        }
        "frameCloudConsent" -> {
            menu("Отправка кадров на сервер", listOf(
                Choice("Не разрешать", true, "Кадры не будут передаваться"),
                Choice("Разрешаю отправлять кадры видео", hint="Серверу AnixQ, без звука и интерфейса."),
            )) { i ->
                if(i==1){ frameTranslation.allowCloudOcr(); setDialog("frameTranslate") }
                else setDialog("frameMode")
            }
        }
        "frameLanguage" -> {
            menu("Язык надписей", frameTranslationScripts.map { (script, label) -> Choice(label, script == translationState.script) }) { i ->
                frameTranslation.setScript(frameTranslationScripts[i].first); setDialog("frameTranslate")
            }
        }
        "color" -> {
            val cur = ColorTuning.value
            val sats = listOf(0.8f, 0.9f, 1.1f, 1.2f, 1.35f, 1.5f)
            val opts = Picture.presets.map { (n, p) -> Choice(n, p == cur) } +
                sats.map { v -> Choice("Насыщенность ${"%+d".format(((v - 1) * 100).toInt())}%", abs(cur.saturation - v) < 0.01f && cur.copy(saturation = 1f) == Picture()) }
            menu("Цвет картинки", opts) { i ->
                setDialog(null)
                m.setPicture(if (i < Picture.presets.size) Picture.presets[i].second else Picture(saturation = sats[i - Picture.presets.size]))
            }
        }
        "sound" -> menu("Звук", SoundMode.entries.map { Choice(it.title, it == SoundMode.current, it.subtitle) }) { i ->
            setDialog(null); m.setSound(SoundMode.entries[i])
        }
        "upscale" -> {
            val strong = !Store.weakDevice
            val modes = UPSCALE_MODES.filter { strong || !it.heavy || it.id == m.upscale }
            val opts = modes.map { Choice(it.name, m.upscale == it.id, it.hint) } +
                Choice(if (m.compare) "Выключить сравнение" else "Сравнить: левая половина без обработки", hint = "чтобы увидеть разницу")
            menu("Апскейлер", opts) { i ->
                setDialog(null)
                if (i == modes.size) { if (m.upscale == 0) m.setUpscaleMode(3); m.toggleCompare() }
                else modes[i].id.let { if (it != m.upscale) m.setUpscaleMode(it) }
            }
        }
        "speed" -> {
            val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
            menu("Скорость", speeds.map { Choice(speedLabel(it), it == m.speed) }) { i -> setDialog(null); m.applySpeed(speeds[i]) }
        }
        "sleep" -> {
            val opts = listOf("Выключить" to 0, "Через 15 минут" to 15, "Через 30 минут" to 30, "Через 1 час" to 60, "После этой серии" to -1)
            val title = if (glass && m.sleepAt > 0) "Таймер сна · ${((m.sleepAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)} мин" else "Таймер сна"
            menu(title, opts.map { (label, duration) -> Choice(label, selected = glass &&
                ((duration == -1 && m.sleepAfterEpisode) || (duration == 0 && !m.sleepAfterEpisode && m.sleepAt <= 0))) }) { i ->
                setDialog(null)
                val mins = opts[i].second
                m.sleepAfterEpisode = mins == -1
                m.sleepAt = if (mins > 0) System.currentTimeMillis() + mins * 60_000L else 0
                m.say(when { mins > 0 -> "Пауза через $mins мин"; mins == -1 -> "Остановимся после этой серии"; else -> "Таймер выключен" })
            }
        }
        "quality" -> {
            val p = m.player
            val keys = p?.hrefs?.keys?.sortedByDescending { qualityHeight(it) } ?: emptyList()
            val kodikToo = m.players.any { it.team.id == p?.team?.id && it.isKodik }
            val opts = keys.map { Choice(it, m.native && it == m.quality) } + listOfNotNull(if (kodikToo) Choice("Плеер Kodik", !m.native, "если основной не грузится") else null)
            menu("Качество", opts) { i ->
                setDialog(null)
                if (i < keys.size) {
                    qualityHeight(keys[i]).takeIf { it != Int.MAX_VALUE && it > 0 }?.let { Store.preferredQuality = it }
                    m.load(m.index, keepPos = m.pos, qualityKey = keys[i])
                } else m.load(m.index, keepPos = m.pos, preferKodik = true)
            }
        }
        else -> null
    }
}

@Composable
internal fun Controls(m: PlayerModel, playBtn: FocusRequester, skipBtn: FocusRequester, onAny: () -> Unit,
                     onEpisodes: () -> Unit, onDub: () -> Unit, onQuality: () -> Unit, onHide: () -> Unit = {}, onMore: () -> Unit = {}, onSource: () -> Unit = {}, onBalancer: () -> Unit = {}) {
    if (tvPlayerGlass()) {
        GlassPlayerControls(m, playBtn, skipBtn, onAny, onEpisodes, onDub, onQuality, onHide, onMore, onSource, onBalancer)
        return
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(170.dp).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.8f), 1f to Color.Black.copy(alpha = 0f))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp)
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0f), 0.55f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black.copy(alpha = 0.92f))))
        Text(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()), fontSize = 20.sp,
            color = Color.White.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.TopEnd).padding(top = 32.dp, end = 48.dp))
        Column(Modifier.padding(start = 48.dp, top = 30.dp, end = 160.dp)) {
            Text(m.title.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = m.episode
            Text(listOfNotNull(ep?.let { "Серия ${it.number}" + (it.displayTitle.takeIf { t -> !t.startsWith("Серия") }?.let { t -> " · $t" } ?: "") },
                m.player?.team?.name?.let(PlaybackLabels::dub), m.quality ?: if (!m.native) "Kodik" else null).joinToString("  ·  "),
                fontSize = 16.sp, color = Color.White.copy(alpha = 0.75f))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 48.dp, vertical = 36.dp)) {
            if (m.inOpening && !m.openingSkipped) {
                PillButton("Пропустить опенинг", Icons.Rounded.FastForward, primary = true, modifier = Modifier.focusRequester(skipBtn)) { m.skipOpening(); onHide() }
                Spacer(Modifier.height(16.dp))
            }
            if (m.sourceOptions.size > 1 || m.balancerOptions.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (m.sourceOptions.size > 1) PillButton(m.player?.sourceLabel ?: "Источник", onClick = onSource)
                    if (m.balancerOptions.size > 1) PillButton(m.player?.balancer?.let(PlaybackLabels::balancer) ?: "Балансер", onClick = onBalancer)
                }
                Spacer(Modifier.height(12.dp))
            }
            SeekBar(m, onAny, onHide)
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (m.hasPrev) RoundButton(Icons.Rounded.SkipPrevious) { m.prev() }
                RoundButton(Icons.Rounded.FastRewind) { m.seekBy(-10.0) }
                RoundButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, big = true, modifier = Modifier.focusRequester(playBtn)) { m.toggle(); if (m.playing) onHide() }
                RoundButton(Icons.Rounded.FastForward) { m.seekBy(10.0) }
                if (m.hasNext) RoundButton(Icons.Rounded.SkipNext) { m.next() }
                Spacer(Modifier.width(16.dp))
                if (m.opening == null) PillButton("+85 с") { m.seekBy(85.0) }
                if (m.pos > 60) PillButton("С начала", Icons.Rounded.Replay) { m.seekBy(-m.pos) }
                PillButton("Серии", Icons.Rounded.VideoLibrary, onClick = onEpisodes)
                if (m.players.map { it.team.id }.distinct().size > 1) PillButton("Озвучка", Icons.Rounded.RecordVoiceOver, onClick = onDub)
                PillButton(m.quality ?: "Kodik", Icons.Rounded.HighQuality, onClick = onQuality)
                PillButton(if (m.sleepAt > 0 || m.sleepAfterEpisode) "Таймер" else if (m.speed != 1f) speedLabel(m.speed) else "",
                    Icons.Rounded.MoreHoriz, onClick = onMore)
            }
        }
    }
}


private val PlayerGlassAccent = Color(0xFFB8CFFF)
private val PlayerGlassMuted = Color(0xFFC1C9DB)
private val PlayerGlassProgress = Brush.horizontalGradient(
    0f to Color(0xFFD8E5FF), .55f to Color(0xFFB8CFFF), 1f to Color(0xFFBEAAFF)
)
// A small, stationary reflection across only the played rail; no endlessly moving glare.
private val PlayerGlassRailSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = .50f), .37f to Color.White.copy(alpha = .12f),
    .55f to Color.Transparent, 1f to Color(0xFF6254B0).copy(alpha = .18f)
)

internal enum class GlassPlayerUtility {
    EPISODES, DUB, QUALITY, MORE, SOURCE, BALANCER, SKIP_85, RESTART,
    SPEED, SLEEP, SUBTITLES, SOUND, COLOR, UPSCALE, MARATHON, ROOM, FRAME
}

/** Keep essential actions first and the optional controls reachable in the same scrolling row. */
internal fun glassPlayerUtilities(multipleDubs: Boolean, multipleSources: Boolean, multipleBalancers: Boolean,
    unknownOpening: Boolean, canRestart: Boolean): List<GlassPlayerUtility> = buildList {
    add(GlassPlayerUtility.EPISODES)
    if (multipleDubs) add(GlassPlayerUtility.DUB)
    add(GlassPlayerUtility.QUALITY)
    add(GlassPlayerUtility.MORE)
    if (multipleSources) add(GlassPlayerUtility.SOURCE)
    if (multipleBalancers) add(GlassPlayerUtility.BALANCER)
    if (unknownOpening) add(GlassPlayerUtility.SKIP_85)
    if (canRestart) add(GlassPlayerUtility.RESTART)
}

internal data class GlassPlayerLayout(val sideInset: Float, val showTransportStatus: Boolean, val drawerWidth: Float)

internal fun glassPlayerLayout(widthDp: Float): GlassPlayerLayout =
    GlassPlayerLayout(sideInset = (widthDp * .05f).coerceIn(18f, 64f), showTransportStatus = widthDp >= 720f,
        drawerWidth = (widthDp * .37f).coerceIn(232f, 420f).coerceAtMost(widthDp * .48f))

internal fun glassPlayerPanelWidth(widthDp: Float, activePanel: String?): Float =
    if (activePanel == null) 0f else glassPlayerLayout(widthDp).drawerWidth

internal fun glassPlayerRailWidth(widthDp: Float, drawerWidthDp: Float): Float =
    (widthDp - drawerWidthDp.coerceIn(0f, glassPlayerLayout(widthDp).drawerWidth)).coerceAtLeast(0f)

internal fun glassPlayerMotionDuration(motion: TvAppearance.Motion, weakDevice: Boolean): Int =
    if (motion == TvAppearance.Motion.OFF || weakDevice) 0 else 260

@Composable
private fun glassPlayerMotionMs(): Int {
    val policy by TvAppearance.motion.collectAsState()
    return glassPlayerMotionDuration(policy, Store.weakDevice)
}

@Composable
private fun tvPlayerGlass(): Boolean {
    val mode by TvAppearance.mode.collectAsState()
    return mode == TvAppearance.Mode.GLASS
}



/** Fixed shade is a sibling of the moving UI. Never resize or slide the video scrim with a drawer. */
@Composable
private fun GlassPlayerScrim(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(235.dp).testTag("glass-player-scrim")
        .background(Brush.verticalGradient(0f to Color.Transparent, .32f to Color.Black.copy(alpha = .46f),
            1f to Color.Black.copy(alpha = .91f))))
}

/** One shared animated width for both the panel position and the remaining control space. */
@Composable
internal fun GlassPlayerChrome(
    m: PlayerModel, controlsVisible: Boolean, episodesOpen: Boolean,
    playBtn: FocusRequester, skipBtn: FocusRequester, episodesBtn: FocusRequester,
    onAny: () -> Unit, onEpisodes: () -> Unit, onPickEpisode: (Int) -> Unit, onCloseEpisodes: () -> Unit,
    onDub: () -> Unit, onQuality: () -> Unit, onHide: () -> Unit = {}, onMore: () -> Unit = {},
    onSource: () -> Unit = {}, onBalancer: () -> Unit = {},
    optionDrawer: GlassPlayerOptionDrawer? = null, onCloseOptions: () -> Unit = {},
    optionFocus: Map<GlassPlayerUtility, FocusRequester> = emptyMap(),
    onQuickOption: (GlassPlayerUtility, String) -> Unit = { _, _ -> },
) {
    val duration = glassPlayerMotionMs()
    val activeKey = if (episodesOpen) "episodes" else optionDrawer?.key
    var lastKey by remember { mutableStateOf<String?>(null) }
    // Retain descriptors only for outgoing content. The active sheet always uses the live list/callback.
    val outgoingOptions = remember { mutableMapOf<String, GlassPlayerOptionDrawer>() }
    SideEffect {
        if (activeKey != null) lastKey = activeKey
        optionDrawer?.let { outgoingOptions[it.key] = it }
    }
    val displayedKey = activeKey ?: lastKey
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().testTag("glass-player-chrome")) {
        val frame = glassPlayerLayout(maxWidth.value)
        val maxDrawer = frame.drawerWidth.dp
        val visibleDrawer by animateDpAsState(
            glassPlayerPanelWidth(maxWidth.value, activeKey).dp,
            animationSpec = tween(durationMillis = duration), label = "player drawer width"
        )
        val reserved = (maxWidth.value - glassPlayerRailWidth(maxWidth.value, visibleDrawer.value)).dp
        val showChrome = controlsVisible || activeKey != null || visibleDrawer.value > .5f
        AnimatedVisibility(visible = showChrome, enter = fadeIn(tween(duration / 2)), exit = fadeOut(tween(duration / 2)),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            GlassPlayerScrim()
        }
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(tween(duration / 2)), exit = fadeOut(tween(duration / 2)),
            modifier = Modifier.fillMaxSize().padding(end = reserved),
        ) {
            GlassPlayerControls(m, playBtn, skipBtn, onAny, onEpisodes, onDub, onQuality, onHide, onMore, onSource, onBalancer,
                episodesBtn = episodesBtn, interactionAllowed = activeKey == null, fixedSideInset = frame.sideInset.dp,
                drawScrim = false, optionFocus = optionFocus, panelCaption = if (episodesOpen) "Серии" else optionDrawer?.title,
                onQuickOption = onQuickOption)
        }
        // Keep the drawer measured at a constant width. Changing source/dub/quality etc uses the
        // same motion and crosses the panel content rather than dismissing the whole chrome.
        if (displayedKey != null && (activeKey != null || visibleDrawer.value > .5f)) {
            Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().width(maxDrawer).offset(x = maxDrawer - visibleDrawer)) {
                Crossfade(targetState = displayedKey, animationSpec = tween(duration / 2), label = "player drawer content",
                    modifier = Modifier.fillMaxSize()) { key ->
                    if (key == "episodes") {
                        GlassEpisodesDrawer(m, onPickEpisode, onCloseEpisodes, interactionAllowed = activeKey == key,
                            modifier = Modifier.fillMaxSize())
                    } else {
                        val menu = if (optionDrawer?.key == key) optionDrawer else outgoingOptions[key]
                        menu?.let {
                            GlassPlayerOptionsDrawer(it, onCloseOptions, interactionAllowed = activeKey == key,
                                modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}

/** Full-screen video stays unobscured. Glass only appears under a focused action or an open menu. */
@Composable
private fun GlassPlayerControls(
    m: PlayerModel, playBtn: FocusRequester, skipBtn: FocusRequester,
    onAny: () -> Unit, onEpisodes: () -> Unit, onDub: () -> Unit, onQuality: () -> Unit,
    onHide: () -> Unit, onMore: () -> Unit, onSource: () -> Unit, onBalancer: () -> Unit,
    episodesBtn: FocusRequester? = null, interactionAllowed: Boolean = true, fixedSideInset: Dp? = null,
    drawScrim: Boolean = true, optionFocus: Map<GlassPlayerUtility, FocusRequester> = emptyMap(),
    panelCaption: String? = null,
    onQuickOption: (GlassPlayerUtility, String) -> Unit = { _, _ -> },
) {
    val toolbar = rememberPlayerToolbar()
    var focusCaption by remember { mutableStateOf("") }
    val focusedLabel = if (focusCaption == "Приостановить воспроизведение" ||
        focusCaption == "Продолжить воспроизведение" || focusCaption.isEmpty())
        if (m.playing) "Приостановить воспроизведение" else "Продолжить воспроизведение" else focusCaption
    val focused: (String) -> Unit = { label -> focusCaption = label }
    val motion = glassPlayerMotionMs()
    BoxWithConstraints(Modifier.fillMaxSize().testTag("glass-player-controls")) {
        val frame = glassPlayerLayout(maxWidth.value)
        val inset = fixedSideInset ?: frame.sideInset.dp
        // Standalone preview still gets the full scrim. Production chrome draws it as a stationary sibling.
        if (drawScrim) GlassPlayerScrim(Modifier.align(Alignment.BottomCenter))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .padding(start = inset, end = inset, top = 16.dp, bottom = 27.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(m.title.title, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = PlayerGlassMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ep = m.episode
                    Text(ep?.let { "Серия ${it.number}" + (it.displayTitle.takeIf { t -> !t.startsWith("Серия") }?.let { t -> ": $t" } ?: "") }
                        ?: "Серия", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (frame.showTransportStatus || fixedSideInset != null) {
                        val status = listOfNotNull(m.player?.team?.name?.let(PlaybackLabels::dub),
                            m.player?.sourceLabel, m.quality ?: if (!m.native) "Kodik" else null).joinToString("  ·  ")
                        if (status.isNotEmpty()) Text(status, fontSize = 13.sp, color = PlayerGlassMuted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (m.inOpening && !m.openingSkipped)
                    GlassPlayerAction("Пропустить опенинг", Icons.Rounded.FastForward, modifier = Modifier.focusRequester(skipBtn),
                        textButton = true, interactionAllowed = interactionAllowed, onFocused = focused, onClick = {
                            m.skipOpening(); onHide()
                        })
            }
            SeekBar(m, onAny, onHide, glass = true, interactive = interactionAllowed, onFocused = { focused("← → Перемотка · OK Пауза / Продолжить") })
            // All controls remain composed even at reduced width. FocusManager can bring a
            // previously focused off-screen button back into view without recreating it.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (m.hasPrev) GlassPlayerAction("Предыдущая серия", Icons.Rounded.SkipPrevious,
                        interactionAllowed = interactionAllowed, onFocused = focused) { m.prev() }
                    GlassPlayerAction("Назад на 10 секунд", Icons.Rounded.FastRewind, interactionAllowed = interactionAllowed,
                        onFocused = focused) { m.seekBy(-10.0) }
                    GlassPlayerAction(if (m.playing) "Приостановить воспроизведение" else "Продолжить воспроизведение",
                        if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, primary = true,
                        modifier = Modifier.focusRequester(playBtn), interactionAllowed = interactionAllowed, onFocused = focused) {
                        m.toggle(); if (m.playing) onHide()
                    }
                    GlassPlayerAction("Вперёд на 10 секунд", Icons.Rounded.FastForward, interactionAllowed = interactionAllowed,
                        onFocused = focused) { m.seekBy(10.0) }
                    if (m.hasNext) GlassPlayerAction("Следующая серия", Icons.Rounded.SkipNext,
                        interactionAllowed = interactionAllowed, onFocused = focused) { m.next() }
                    val available = glassPlayerUtilities(m.players.map { it.team.id }.distinct().size > 1,
                        m.sourceOptions.size > 1, m.balancerOptions.size > 1, m.opening == null, m.pos > 60) +
                        listOf(GlassPlayerUtility.SLEEP, GlassPlayerUtility.MARATHON, GlassPlayerUtility.ROOM) +
                        if (m.native) listOf(GlassPlayerUtility.SPEED, GlassPlayerUtility.SOUND, GlassPlayerUtility.COLOR,
                            GlassPlayerUtility.UPSCALE, GlassPlayerUtility.FRAME) +
                            listOfNotNull(GlassPlayerUtility.SUBTITLES.takeIf { m.player?.subtitles?.isNotEmpty() == true })
                        else emptyList()
                    toolbar.visibleActions(available.toSet()).forEach { action -> key(action) {
                        val focus = Modifier.testTag("glass-player-quick-${action.name.lowercase()}")
                            .then(optionFocus[action]?.let { Modifier.focusRequester(it) } ?: Modifier)
                        when (action) {
                            GlassPlayerUtility.EPISODES -> GlassPlayerAction("Открыть список серий", Icons.Rounded.VideoLibrary,
                                modifier = episodesBtn?.let { Modifier.testTag("glass-player-quick-episodes").focusRequester(it) } ?: focus,
                                interactionAllowed = interactionAllowed, onFocused = focused, onClick = onEpisodes)
                            GlassPlayerUtility.DUB -> GlassPlayerAction("Выбрать озвучку", Icons.Rounded.RecordVoiceOver,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused, onClick = onDub)
                            GlassPlayerUtility.QUALITY -> GlassPlayerAction("Выбрать качество · ${m.quality ?: "Kodik"}", Icons.Rounded.HighQuality,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused, onClick = onQuality)
                            GlassPlayerUtility.MORE -> GlassPlayerAction(
                                if (m.sleepAt > 0 || m.sleepAfterEpisode) "Настройки · таймер включён" else if (m.speed != 1f) "Настройки · ${speedLabel(m.speed)}" else "Настройки воспроизведения",
                                Icons.Rounded.Settings, modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused, onClick = onMore)
                            GlassPlayerUtility.SOURCE -> GlassPlayerAction(m.player?.sourceLabel?.let { "Выбрать источник · $it" } ?: "Выбрать источник", Icons.Rounded.Storage,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused, onClick = onSource)
                            GlassPlayerUtility.BALANCER -> GlassPlayerAction(m.player?.balancer?.let { "Выбрать балансер · ${PlaybackLabels.balancer(it)}" } ?: "Выбрать балансер",
                                Icons.Rounded.SwapHoriz, modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused, onClick = onBalancer)
                            GlassPlayerUtility.SKIP_85 -> GlassPlayerAction("Пропустить 85 секунд", shortLabel = "+85с",
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { m.seekBy(85.0) }
                            GlassPlayerUtility.RESTART -> GlassPlayerAction("Начать серию сначала", Icons.Rounded.Replay,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { m.seekBy(-m.pos) }
                            GlassPlayerUtility.SPEED -> GlassPlayerAction("Скорость · ${speedLabel(m.speed)}", Icons.Rounded.Speed,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "speed") }
                            GlassPlayerUtility.SLEEP -> GlassPlayerAction("Таймер сна", Icons.Rounded.Bedtime,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "sleep") }
                            GlassPlayerUtility.SUBTITLES -> GlassPlayerAction(if (m.subtitlesOn) "Выключить субтитры" else "Включить субтитры", Icons.Rounded.ClosedCaption,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { m.toggleSubtitles() }
                            GlassPlayerUtility.SOUND -> GlassPlayerAction("Режим звука", Icons.Rounded.VolumeUp,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "sound") }
                            GlassPlayerUtility.COLOR -> GlassPlayerAction("Цвет картинки", Icons.Rounded.Tune,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "color") }
                            GlassPlayerUtility.UPSCALE -> GlassPlayerAction("Улучшение изображения", Icons.Rounded.AutoAwesome,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "upscale") }
                            GlassPlayerUtility.MARATHON -> GlassPlayerAction(if (Store.marathon) "Выключить марафон" else "Включить марафон", Icons.Rounded.PlaylistPlay,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) {
                                Store.marathon = !Store.marathon
                                m.say(if (Store.marathon) "Марафон включён" else "Марафон выключен")
                            }
                            GlassPlayerUtility.ROOM -> GlassPlayerAction("Смотреть вместе", Icons.Rounded.Groups,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) { onQuickOption(action, "room") }
                            GlassPlayerUtility.FRAME -> GlassPlayerAction("Кадр в заставку", Icons.Rounded.CameraAlt,
                                modifier = focus, interactionAllowed = interactionAllowed, onFocused = focused) {
                                m.exo?.captureFrame { b -> if (b != null && SaverFrames.save(b, m.title.title))
                                    m.say("Кадр добавлен в заставку") else m.say("Не удалось взять кадр") }
                            }
                        }
                    } }
            }
            // One stable, readable explanation line instead of a cramped secondary label.
            // Full control width stays available even as the side drawer animates open.
            Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Crossfade(targetState = if (interactionAllowed) focusedLabel else panelCaption?.let { "Меню · $it" } ?: "Меню",
                    modifier = Modifier.weight(1f).testTag("glass-player-focus-caption"),
                    animationSpec = tween(motion / 2), label = "player focus caption") { caption ->
                    Text(caption, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = PlayerGlassAccent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${fmt(m.pos)} / ${fmt(m.dur)}", fontSize = 17.sp, color = Color.White, maxLines = 1)
            }
        }
    }
}

/** Unboxed transport icons; a transparent, animated lens belongs only to the selected control. */
@Composable
private fun GlassPlayerAction(
    label: String, icon: ImageVector? = null, modifier: Modifier = Modifier,
    primary: Boolean = false, textButton: Boolean = false, shortLabel: String? = null,
    interactionAllowed: Boolean = true, onFocused: (String) -> Unit = {}, onClick: () -> Unit,
) {
    val motion = glassPlayerMotionMs()
    val scale = if (motion == 0) 1f else 1.075f
    val shape = RoundedCornerShape(28.dp)
    var focused by remember { mutableStateOf(false) }
    val size = if (primary) 62.dp else 48.dp
    // Keep the explanation current when a selected source or playback state changes
    // without focus having to leave and re-enter the same control.
    LaunchedEffect(focused, interactionAllowed, label) {
        if (focused && interactionAllowed) onFocused(label)
    }
    val hit = (if (textButton) modifier.height(48.dp) else modifier.size(size))
        .focusProperties { canFocus = interactionAllowed }
        .onFocusChanged { focused = it.isFocused; if (focused && interactionAllowed) onFocused(label) }
        .semantics { contentDescription = label }
    Surface(onClick = { if (interactionAllowed) onClick() }, modifier = hit.tick(), shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Color.White,
            focusedContainerColor = Color.Transparent, focusedContentColor = Color.White,
            pressedContainerColor = Color.Transparent, pressedContentColor = Color.White),
        scale = ClickableSurfaceDefaults.scale(focusedScale = scale),
        border = ClickableSurfaceDefaults.border()) {
        Box(if (textButton) Modifier.padding(horizontal = 13.dp).fillMaxHeight() else Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AnimatedVisibility(visible = focused && interactionAllowed, modifier = Modifier.matchParentSize(),
                enter = fadeIn(tween(motion / 2)), exit = fadeOut(tween(motion / 2))) {
                TvGlassMaterial(Modifier.fillMaxSize(), radius = 28.dp, optical = false, clear = true, focused = true)
            }
            if (textButton) Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(21.dp)) }
                Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            } else if (shortLabel != null) {
                Text(shortLabel, fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Bold)
            } else icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(if (primary) 34.dp else 24.dp)) }
        }
    }
}

@Composable
private fun GlassEpisodesDrawer(
    m: PlayerModel, onPick: (Int) -> Unit, onClose: () -> Unit,
    interactionAllowed: Boolean, modifier: Modifier = Modifier,
) {
    val current = m.index.coerceIn(0, (m.episodes.size - 1).coerceAtLeast(0))
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    val selectedRequester = remember { FocusRequester() }
    val emptyRequester = remember { FocusRequester() }
    LaunchedEffect(interactionAllowed, current, m.episodes.size) {
        if (interactionAllowed) {
            if (m.episodes.isNotEmpty()) {
                list.scrollToItem((current - 1).coerceAtLeast(0))
                delay(85)
                runCatching { selectedRequester.requestFocus() }
            } else {
                delay(60)
                runCatching { emptyRequester.requestFocus() }
            }
        }
    }
    TvGlassMaterial(modifier.padding(start = 4.dp, end = 22.dp, top = 27.dp, bottom = 27.dp).testTag("glass-player-drawer")
        .onPreviewKeyEvent {
            if (interactionAllowed && it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) { onClose(); true }
            else false
        }, radius = 24.dp, optical = false, strong = true, clear = true) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Серии", fontSize = 25.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text("${m.episodes.size} · ← закрыть", fontSize = 14.sp, color = PlayerGlassMuted,
                modifier = Modifier.padding(bottom = 16.dp))
            if (m.episodes.isEmpty()) {
                Text("Серии недоступны", fontSize = 17.sp, color = PlayerGlassMuted)
                GlassPlayerAction("Закрыть", modifier = Modifier.focusRequester(emptyRequester), textButton = true,
                    interactionAllowed = interactionAllowed, onClick = onClose)
            } else LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), state = list) {
                itemsIndexed(m.episodes, key = { _, e -> e.id }) { index, episode ->
                    val playingNow = index == m.index
                    val progress = Store.episodeProgress(m.title, episode)
                    val watched = Store.isWatched(m.title, episode.number) || progress > .92
                    val shape = RoundedCornerShape(15.dp)
                    var hasFocus by remember { mutableStateOf(false) }
                    val focus = if (index == current) Modifier.focusRequester(selectedRequester) else Modifier
                    Surface(onClick = { if (interactionAllowed) onPick(index) },
                        modifier = Modifier.fillMaxWidth().height(78.dp).then(focus)
                            .focusProperties { canFocus = interactionAllowed }
                            .onFocusChanged { hasFocus = it.isFocused }
                            .testTag("glass-player-episode-$index").tick(),
                        shape = ClickableSurfaceDefaults.shape(shape),
                        colors = ClickableSurfaceDefaults.colors(containerColor = if (playingNow) Color.White.copy(alpha = .12f) else Color.Transparent,
                            contentColor = Color.White, focusedContainerColor = Color.Transparent, focusedContentColor = Color.White,
                            pressedContainerColor = Color.Transparent, pressedContentColor = Color.White),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                        border = ClickableSurfaceDefaults.border()) {
                        Box(Modifier.fillMaxSize()) {
                            if (hasFocus && interactionAllowed) TvGlassMaterial(Modifier.matchParentSize(), radius = 15.dp, optical = false, clear = true)
                            Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(11.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                // Episodes carry no thumbnail in the shared model. Show the real title
                                // art as a clearly labelled placeholder; never manufacture a scene frame.
                                Box(Modifier.width(80.dp).height(56.dp).clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                                    m.title.thumb?.let { art -> Cover(art, Modifier.fillMaxSize().semantics { contentDescription = "Обложка тайтла" }) }
                                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .22f)))
                                    Text(episode.number, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    if (progress in .01..0.92) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.toFloat())
                                        .height(3.dp).background(PlayerGlassAccent))
                                }
                                Column(Modifier.weight(1f)) {
                                    if (playingNow) Text("СЕЙЧАС", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                        color = PlayerGlassAccent, letterSpacing = 1.2.sp)
                                    Text("Серия ${episode.number}${if (watched && !playingNow) "  ✓" else ""}",
                                        fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    val name = if (playingNow) episode.displayTitle else ru.qmods.anixq.tv.data.Spoilers.title(episode, watched)
                                    if (name != "Серия ${episode.number}") Text(name, fontSize = 13.sp, color = PlayerGlassMuted,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


/** Same right-hand glass sheet as Episodes; selected data is distinct from keyboard focus. */
@Composable
private fun GlassPlayerOptionsDrawer(
    menu: GlassPlayerOptionDrawer, onClose: () -> Unit, interactionAllowed: Boolean,
    modifier: Modifier = Modifier,
) {
    val initial = glassPlayerInitialChoice(menu.choices)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (initial - 1).coerceAtLeast(0))
    val initialRequester = remember { FocusRequester() }
    val emptyRequester = remember { FocusRequester() }
    LaunchedEffect(interactionAllowed, menu.key, initial, menu.choices.size) {
        if (interactionAllowed) {
            if (initial >= 0) {
                list.scrollToItem((initial - 1).coerceAtLeast(0))
                delay(85)
                runCatching { initialRequester.requestFocus() }
            } else {
                delay(60)
                runCatching { emptyRequester.requestFocus() }
            }
        }
    }
    TvGlassMaterial(modifier.padding(start = 4.dp, end = 22.dp, top = 27.dp, bottom = 27.dp)
        .testTag("glass-player-option-drawer")
        .onPreviewKeyEvent {
            if (interactionAllowed && it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) { onClose(); true }
            else false
        }, radius = 24.dp, optical = false, strong = true, clear = true) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text(menu.title, fontSize = 25.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${menu.choices.size} · ← закрыть", fontSize = 14.sp, color = PlayerGlassMuted,
                modifier = Modifier.padding(bottom = 16.dp))
            if (menu.choices.isEmpty()) {
                Text("Нет доступных вариантов", color = PlayerGlassMuted, fontSize = 17.sp)
                GlassPlayerAction("Закрыть", modifier = Modifier.focusRequester(emptyRequester), textButton = true,
                    interactionAllowed = interactionAllowed, onClick = onClose)
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp), state = list) {
                    itemsIndexed(menu.choices) { index, choice ->
                        var hasFocus by remember { mutableStateOf(false) }
                        val focus = if (index == initial) Modifier.focusRequester(initialRequester) else Modifier
                        val shape = RoundedCornerShape(15.dp)
                        Surface(onClick = { if (interactionAllowed) menu.onPick(index) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).then(focus)
                                .focusProperties { canFocus = interactionAllowed }
                                .onFocusChanged { hasFocus = it.isFocused }
                                .semantics { selected = choice.selected }
                                .testTag("glass-player-option-$index").tick(),
                            shape = ClickableSurfaceDefaults.shape(shape),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (choice.selected) Color.White.copy(alpha = .11f) else Color.Transparent,
                                contentColor = Color.White, focusedContainerColor = Color.Transparent, focusedContentColor = Color.White,
                                pressedContainerColor = Color.Transparent, pressedContentColor = Color.White),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                            border = ClickableSurfaceDefaults.border()) {
                            Box(Modifier.fillMaxWidth()) {
                                if (hasFocus && interactionAllowed) TvGlassMaterial(Modifier.matchParentSize(),
                                    radius = 15.dp, optical = false, clear = true, focused = true)
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        if (choice.selected) Text("СЕЙЧАС", color = PlayerGlassAccent, fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                        Text(choice.label, fontSize = 17.sp, color = Color.White,
                                            fontWeight = if (choice.selected) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        choice.hint?.let { Text(it, fontSize = 13.sp, color = PlayerGlassMuted,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                    }
                                    if (choice.selected) Icon(Icons.Rounded.Check, contentDescription = "Текущий вариант",
                                        tint = PlayerGlassAccent, modifier = Modifier.size(22.dp))
                                    else Spacer(Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekBar(m: PlayerModel, onAny: () -> Unit, onHide: () -> Unit, glass: Boolean = false,
    interactive: Boolean = true, onFocused: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(28.dp)
                .then(if (glass) Modifier.testTag("glass-player-timeline").focusProperties { canFocus = interactive }
                    .semantics { contentDescription = "Перемотка, ${fmt(m.pos)} из ${fmt(m.dur)}" } else Modifier)
                .onFocusChanged { focused = it.isFocused; if (glass && focused && interactive) onFocused() }
                .onKeyEvent { ev ->
                    if (!interactive || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    onAny()
                    val step = if (ev.nativeKeyEvent.repeatCount > 8) 30.0 else 10.0
                    when (ev.key) {
                        Key.DirectionLeft -> { m.seekBy(-step); true }
                        Key.DirectionRight -> { m.seekBy(step); true }
                        Key.DirectionCenter, Key.Enter -> { m.toggle(); if (m.playing) onHide(); true }
                        else -> false
                    }
                }
                .focusable(enabled = interactive),
            contentAlignment = Alignment.CenterStart,
        ) {
            val h = if (glass) {
                val duration = glassPlayerMotionMs()
                val height by animateDpAsState(if (focused) 9.dp else 4.dp, tween(duration / 2), label = "player seek rail height")
                height
            } else if (focused) 8.dp else 5.dp
            Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f)))
            val frac = if (m.dur > 0) (m.pos / m.dur).toFloat().coerceIn(0f, 1f) else 0f
            // Opening/ending marks
            m.segments.forEach { s ->
                if (m.dur > 0) Box(Modifier.fillMaxWidth((s.to / m.dur).toFloat().coerceIn(0f, 1f)).height(h)) {
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxWidth((((s.to - s.from) / s.to)).toFloat().coerceIn(0f, 1f)).height(h)
                        .background(Color(0xFFFFC94D).copy(alpha = 0.55f)))
                }
            }
            Box(Modifier.fillMaxWidth(frac).height(h).clip(RoundedCornerShape(50))
                .background(if (glass) PlayerGlassProgress else C.grad)) {
                if (glass) Box(Modifier.matchParentSize().background(PlayerGlassRailSheen)
                    .testTag("glass-player-progress-sheen"))
            }
            if (focused) Box(Modifier.fillMaxWidth(frac)) {
                Box(Modifier.align(Alignment.CenterEnd).offset(x = 9.dp).size(18.dp).clip(CircleShape).background(Color.White))
            }
        }
        if (!glass) {
            Spacer(Modifier.width(18.dp))
            Text("${fmt(m.pos)} / ${fmt(m.dur)}", fontSize = 16.sp, color = Color.White)
        }
    }
    if (focused && !glass) Text("← → перемотка · OK пауза", fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(top = 4.dp))
}

fun speedLabel(f: Float) = (if (f % 1f == 0f) "${f.toInt()}" else f.toString().trimEnd('0')).replace('.', ',') + "×"

@Composable
private fun RoomOverlay(modifier: Modifier) {
    val id by ru.qmods.anixq.tv.data.Room.roomId.collectAsState()
    if (id == null) return
    val chat by ru.qmods.anixq.tv.data.Room.chat.collectAsState()
    val reactions by ru.qmods.anixq.tv.data.Room.reactions.collectAsState()
    val poll by ru.qmods.anixq.tv.data.Room.poll.collectAsState()
    val people by ru.qmods.anixq.tv.data.Room.people.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    Box(modifier) {
        // People in the room
        Text("👥 ${people.size + 1}", fontSize = 15.sp, color = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 96.dp)
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp))
        // Recent chat (each line stays ~10 s)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 150.dp).width(520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chat.filter { now - it.at < 10_000 }.takeLast(4).forEach { l ->
                Row(Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 7.dp)) {
                    Text(l.name + "  ", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.pink)
                    Text(l.text, fontSize = 15.sp, color = Color.White)
                }
            }
        }
        // Reactions float up on the right
        reactions.filter { now - it.second < 3500 }.forEachIndexed { i, (emoji, at) ->
            val t = ((now - at) / 3500f).coerceIn(0f, 1f)
            Text(emoji, fontSize = 44.sp, modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = (60 + (i % 4) * 46).dp, bottom = (120 + t * 320).dp).alpha(1f - t))
        }
        // Poll
        poll?.let { p ->
            Column(Modifier.align(Alignment.TopEnd).padding(top = 96.dp, end = 48.dp).width(360.dp)
                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(16.dp)).padding(16.dp)) {
                Text(if (p.closed) "Итог опроса" else "Опрос", fontSize = 13.sp, color = C.pink, fontWeight = FontWeight.Bold)
                Text(p.question, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 6.dp))
                val total = p.votes.size.coerceAtLeast(1)
                p.options.forEachIndexed { i, o ->
                    val n = p.votes.values.count { it == i }
                    Text("$o — $n", fontSize = 15.sp, color = Color.White.copy(alpha = 0.9f))
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(n / total.toFloat()).height(4.dp).background(C.grad))
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun RoomDialog(onClose: () -> Unit) {
    val id by ru.qmods.anixq.tv.data.Room.roomId.collectAsState()
    val people by ru.qmods.anixq.tv.data.Room.people.collectAsState()
    val roomStatus by ru.qmods.anixq.tv.data.Room.status.collectAsState()
    LaunchedEffect(Unit) { if (ru.qmods.anixq.tv.data.Room.roomId.value == null) ru.qmods.anixq.tv.data.Room.create() }
    val glass = tvPlayerGlass()
    val body: @Composable () -> Unit = {
        val style = if (glass) Modifier else Modifier.background(C.card, RoundedCornerShape(22.dp))
        Column(style.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Смотреть вместе", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            roomStatus?.let { Text(it,fontSize=16.sp,color=C.muted) }
            id?.let { rid ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    QrCode(ru.qmods.anixq.tv.data.Room.link(rid), Modifier.size(210.dp))
                    Column(Modifier.width(300.dp)) {
                        Text("Друзья сканируют код — откроется AnixQ на iPhone или страница в браузере. Пауза и перемотка общие.", fontSize = 15.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("Код комнаты", fontSize = 13.sp, color = C.muted)
                        Text(rid, fontSize = if(rid.length>10) 14.sp else 26.sp, fontWeight = FontWeight.Bold, color = C.pink, letterSpacing = 1.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(if (people.isEmpty()) "Ждём участников…" else "В комнате: " + people.values.joinToString { it.first },
                            fontSize = 15.sp, color = if (people.isEmpty()) C.muted else Color(0xFF5BE08F))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Готово", primary = true, modifier = Modifier.memo("room", "ok", initial = true)) { onClose() }
                PillButton("Закрыть комнату") { ru.qmods.anixq.tv.data.Room.leave(); onClose() }
            }
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        if (glass) TvGlassMaterial(radius = 29.dp, optical = false, strong = true, clear = true) { body() } else body()
    }
}

/** End of the title: score 1–10 with the remote, the middle one focused (like Kinopoisk). */
@Composable
private fun RateDialog(title: ru.qmods.anixq.tv.data.Title, onClose: () -> Unit, onRate: (Int) -> Unit) {
    var focused by remember { mutableIntStateOf(8) }
    val glass = tvPlayerGlass()
    val body: @Composable () -> Unit = {
        val style = if (glass) Modifier else Modifier.background(C.card, RoundedCornerShape(24.dp))
        Row(style.padding(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(title.cover ?: title.coverThumb, Modifier.width(120.dp).height(170.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(26.dp))
            Column {
                Text("Как вам «${title.title}»?", fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Spacer(Modifier.height(6.dp))
                Text(if (Store.shikiJson != null && title.shikiId != null) "Оценка попадёт в ваш профиль Shikimori" else "Оценка сохранится в AnixQ",
                    fontSize = 16.sp, color = C.muted)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in 1..10) {
                        // Red → yellow → green, like the rating colours everywhere.
                        val tint = when { n <= 4 -> Color(0xFFE5484D); n <= 6 -> Color(0xFF9BA1A6); n <= 7 -> Color(0xFFF5B83D); else -> Color(0xFF3DD68C) }
                        Focusable(onClick = { onRate(n) }, modifier = Modifier.size(52.dp).memo("rate", "$n", initial = n == 8)
                            .onFocusChanged { if (it.isFocused) focused = n }, radius = 26.dp, scale = 1.15f,
                            container = Color.White.copy(alpha = 0.08f), focusedContainer = tint) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("$n", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(when (focused) { in 1..3 -> "Не понравилось"; in 4..5 -> "Так себе"; 6 -> "Нормально"; 7 -> "Хорошо"; 8 -> "Отлично"; 9 -> "Великолепно"; else -> "Шедевр" },
                    fontSize = 18.sp, color = C.muted)
                Spacer(Modifier.height(16.dp))
                PillButton("Не сейчас") { onClose() }
            }
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        if (glass) TvGlassMaterial(radius = 29.dp, optical = false, strong = true, clear = true) { body() } else body()
    }
}

@Composable
internal fun PauseScreen(m: PlayerModel) {
    val ep = m.episode
    val summary = TitleCache.detail[m.title.slug]?.summary ?: Spotlight.cached(m.title.slug)?.summary
    if (tvPlayerGlass()) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = .46f), 1f to Color.Transparent))) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(.72f).widthIn(max = 720.dp)
                .padding(start = 48.dp, bottom = 40.dp)) {
                Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(m.title.cover ?: m.title.coverThumb, Modifier.width(132.dp).height(190.dp).clip(RoundedCornerShape(14.dp)))
                    Column(Modifier.weight(1f)) {
                        Text("ПАУЗА", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PlayerGlassAccent, letterSpacing = 3.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(m.title.title, fontSize = 30.sp, lineHeight = 34.sp, color = Color.White,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(ep?.let { "Серия ${it.number}" }, ep?.displayTitle?.takeIf { !it.startsWith("Серия") },
                            m.player?.team?.name?.let(PlaybackLabels::dub)).joinToString("  ·  "),
                            color = PlayerGlassMuted, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        summary?.let {
                            Text(it.replace("\n\n", " ").trim(), fontSize = 15.sp, lineHeight = 20.sp,
                                color = PlayerGlassMuted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        GlassPlayerProgressLine(m)
                        Text("${fmt(m.pos)} / ${fmt(m.dur)}", fontSize = 15.sp, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                        Spacer(Modifier.height(9.dp))
                        Text("OK — продолжить   ·   ↑ — панель   ·   ↓ — серии", fontSize = 13.sp, color = PlayerGlassAccent)
                    }
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.88f), 0.6f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.25f)))) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 72.dp).width(640.dp)) {
            Text("ПАУЗА", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.pink, letterSpacing = 3.sp)
            Spacer(Modifier.height(10.dp))
            Text(m.title.title, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(listOfNotNull(ep?.let { "Серия ${it.number}" }, ep?.displayTitle?.takeIf { !it.startsWith("Серия") }, m.player?.team?.name)
                .joinToString("  ·  "), fontSize = 18.sp, color = Color.White.copy(alpha = 0.85f))
            summary?.let {
                Text(it.replace("\n\n", " ").trim(), fontSize = 16.sp, lineHeight = 23.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 16.dp))
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.fillMaxWidth(0.6f).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth((m.pos / m.dur).toFloat().coerceIn(0f, 1f)).height(4.dp).background(C.grad))
                }
                Text("   ${fmt(m.pos)} / ${fmt(m.dur)}", fontSize = 15.sp, color = Color.White.copy(alpha = 0.8f))
            }
            Spacer(Modifier.height(14.dp))
            Text("OK — продолжить   ·   ↑ — панель   ·   ↓ — серии", fontSize = 14.sp, color = Color.White.copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun GlassPlayerProgressLine(m: PlayerModel) {
    val frac = if (m.dur > 0) (m.pos / m.dur).toFloat().coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = .22f))) {
        Box(Modifier.fillMaxWidth(frac).height(6.dp).background(PlayerGlassProgress))
    }
}

@Composable
internal fun SeekPreview(m: PlayerModel, delta: Double, modifier: Modifier) {
    if (tvPlayerGlass()) {
        Box(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent,
            1f to Color.Black.copy(alpha = .80f))).padding(horizontal = 48.dp, vertical = 27.dp)) {
            Column(Modifier.padding(top = 35.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt(m.pos), fontSize = 29.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("  /  ${fmt(m.dur)}", fontSize = 18.sp, color = PlayerGlassMuted)
                    Spacer(Modifier.weight(1f))
                    Text((if (delta > 0) "+" else "−") + "${kotlin.math.abs(delta).toInt()} с",
                        fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = PlayerGlassAccent)
                }
                Spacer(Modifier.height(9.dp))
                GlassPlayerProgressLine(m)
            }
        }
        return
    }
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0f), 0.5f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.88f)))
        .padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 34.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(fmt(m.pos), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("  /  ${fmt(m.dur)}", fontSize = 18.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            Text((if (delta > 0) "+" else "−") + "${kotlin.math.abs(delta).toInt()} с", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.pink)
        }
        Spacer(Modifier.height(10.dp))
        val frac = if (m.dur > 0) (m.pos / m.dur).toFloat().coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(frac).height(6.dp).background(C.grad))
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, big: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val s = if (big) 64.dp else 50.dp
    Focusable(onClick = onClick, modifier = modifier.size(s), radius = s / 2, scale = 1.12f,
        container = Color.White.copy(alpha = 0.14f), focusedContainer = Color.White) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null, modifier = Modifier.size(if (big) 36.dp else 28.dp))
        }
    }
}

@Composable
internal fun ActionCard(title: String, sub: String, modifier: Modifier, progress: Float? = null) {
    if (tvPlayerGlass()) {
        TvGlassMaterial(modifier.width(360.dp), radius = 24.dp, optical = false, strong = true, clear = true) {
            Column {
                Row(Modifier.padding(horizontal = 22.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(sub, fontSize = 15.sp, color = PlayerGlassAccent)
                    }
                    Icon(Icons.Rounded.SkipNext, null, tint = PlayerGlassAccent, modifier = Modifier.size(34.dp))
                }
                progress?.let { Box(Modifier.fillMaxWidth(it.coerceIn(0f, 1f)).height(5.dp).background(PlayerGlassProgress)) }
            }
        }
        return
    }
    Column(modifier.width(340.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
        .border(2.dp, Color.White, RoundedCornerShape(16.dp))) {
        Row(Modifier.padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                Text(sub, fontSize = 14.sp, color = Color.Black.copy(alpha = 0.6f))
            }
            Icon(Icons.Rounded.SkipNext, null, tint = Color.Black, modifier = Modifier.size(34.dp))
        }
        progress?.let { Box(Modifier.fillMaxWidth(it.coerceIn(0f, 1f)).height(5.dp).background(C.grad)) }
    }
}

@Composable
internal fun EpisodesPanel(m: PlayerModel, onPick: (Int) -> Unit) {
    val glass = tvPlayerGlass()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (m.index - 1).coerceAtLeast(0))
    val body: @Composable () -> Unit = {
        val style = if (glass) Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 20.dp)
            else Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.95f))))
                .padding(top = 60.dp, bottom = 36.dp)
        Column(style) {
        Text(if (glass) "Серии  ·  ${m.episodes.size}" else "Серии",
            fontSize = (if (glass) 24 else 22).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = if (glass) 24.dp else 48.dp, bottom = 12.dp))
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = if (glass) 24.dp else 48.dp, vertical = if (glass) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(m.episodes, key = { _, e -> e.id }) { i, e ->
                val fr = remember { FocusRequester() }
                if (i == m.index) LaunchedEffect(Unit) { delay(80); runCatching { fr.requestFocus() } }
                val prog = Store.episodeProgress(m.title, e)
                val watched = Store.isWatched(m.title, e.number) || prog > 0.92
                Column(Modifier.width(190.dp)) {
                    Focusable(onClick = { onPick(i) }, modifier = Modifier.fillMaxWidth().height(106.dp).focusRequester(fr),
                        container = if (glass) (if (i == m.index) PlayerGlassAccent.copy(alpha = .24f) else Color(0xFF202839))
                            else if (i == m.index) C.pink.copy(alpha = 0.35f) else C.card,
                        focusedContainer = if (glass) Color(0xFF344768) else C.cardHi) {
                        Box(Modifier.fillMaxSize()) {
                            Text(e.number, fontSize = 38.sp, fontWeight = FontWeight.Black, color = Color.White.copy(alpha = if (watched && i != m.index) 0.35f else 0.95f),
                                modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
                            if (i == m.index) Text("СЕЙЧАС", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = if (glass) PlayerGlassAccent else Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp))
                            if (prog > 0.01 && prog <= 0.92) ProgressLine(prog, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                    Text(if (i == m.index) e.displayTitle else ru.qmods.anixq.tv.data.Spoilers.title(e, watched), fontSize = 13.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        }
    }
    if (glass) TvGlassMaterial(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 27.dp),
        radius = 28.dp, optical = false, strong = true, clear = true) { body() } else body()
}

@Composable
private fun Spinner() {
    var a by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(120); a = (a + 1) % 8 } }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i -> Box(Modifier.size(10.dp).clip(CircleShape).background(if ((a / 2) % 3 == i) C.pink else Color.White.copy(alpha = 0.3f))) }
    }
}
