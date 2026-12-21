package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ClipFeed(titles:List<Title>, radio:Boolean, open:(Title)->Unit, play:(PlayerRoute)->Unit, autoplay:Boolean=false) {
    if(titles.isEmpty()) { Hint(if(radio) "Сначала посмотрите серию с размеченным опенингом." else "Откройте каталог или скачайте серии."); return }
    if(Pip.model!=null) { Hint("Закройте мини-плеер, чтобы включить фрагменты."); return }
    val context=LocalContext.current
    val pager=rememberPagerState { titles.size }
    var muted by remember { mutableStateOf(!radio && !autoplay) }
    var enabled by remember { mutableStateOf(autoplay) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP) enabled=false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    VerticalPager(pager,Modifier.fillMaxSize(),key={titles[it].slug}) { i ->
        val title=titles[i]
        val active=pager.settledPage==i && enabled
        var info by remember { mutableStateOf("Смахните вверх для следующего тайтла") }
        var route by remember { mutableStateOf<PlayerRoute?>(null) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Img(title.poster,Modifier.fillMaxSize(),alpha=.42f)
            if(active) {
                val player=remember { ExoPlayer.Builder(context).build().apply {
                    setHandleAudioBecomingNoisy(true)
                } }
                DisposableEffect(player) { onDispose { player.release() } }
                SideEffect { player.volume=if(muted) 0f else 1f }
                if (!radio) AndroidView(factory={ PlayerView(it).apply { useController=false; this.player=player } },modifier=Modifier.fillMaxSize())
                LaunchedEffect(player) {
                    info="Ищем фрагмент…"
                    try {
                        withTimeout(20000) {
                            val entry=PlaybackHistory.lastEntry(title)
                            val local=Downloads.items.value.values.filter { it.title.slug==title.slug && Downloads.localFile(it.key)!=null }
                                .minByOrNull { it.episode.index }?.takeIf { !Store.noSpoilers || it.episode.index==0 || it.key==entry?.episodeId }

                            val ep=local?.episode ?: AnimeSources.episodes(title).firstOrNull { it.id==entry?.episodeId || entry==null }
                                ?: error("Нет серий")
                            val p=local?.let { Downloads.offlinePlayer(it.key) } ?: run {
                                val list=AnimeSources.players(title,ep).filter { it.isNative || it.canResolve }
                                val choice=Store.playbackChoice(title,list) ?: list.firstOrNull() ?: error("Нет видео")
                                AnimeSources.resolve(choice,title,ep)
                            }
                            val q=p.hrefs.keys.minByOrNull { kotlin.math.abs(qualityHeight(it)-480) } ?: error("Нет потока")
                            val href=p.hrefs.getValue(q)
                            val url=if(href.startsWith("http") || href.startsWith("file:")) href else Api.videoUrl(Api.rankServers(href,"clips").first(),href)
                            val http=DefaultHttpDataSource.Factory().setDefaultRequestProperties(p.headers)
                            val factory=DefaultMediaSourceFactory(DefaultDataSource.Factory(context,http))
                            val tracks=if(radio) p.segments.filter { (it.isOpening || it.isEnding) && it.to>it.from && (entry?.pos ?: 0.0)>=it.to }
                                else listOf(Segment("clip",0.0,20.0))
                            require(tracks.isNotEmpty())
                            val clips=tracks.map { seg ->
                                val clip=MediaItem.ClippingConfiguration.Builder().setStartPositionMs((seg.from*1000).toLong())
                                    .setEndPositionMs((seg.to*1000).toLong()).build()
                                factory.createMediaSource(MediaItem.Builder().setUri(url).setMimeType(p.mimeTypes[q]).setClippingConfiguration(clip).build())
                            }
                            route=PlayerRoute(title,ep.id,p.team.id,resume=entry!=null)
                            player.setMediaSources(clips)
                            player.prepare()
                            player.play()
                            while(player.playbackState!=Player.STATE_READY) {
                                if(player.playerError!=null || player.playbackState==Player.STATE_ENDED) error("Ошибка")
                                delay(120)
                            }
                            info="Серия ${ep.number} · ${p.team.name}"
                        }
                        if(titles.size==1) player.repeatMode=Player.REPEAT_MODE_ALL
                        while(player.playbackState!=Player.STATE_ENDED) {
                            if(player.playerError!=null) error("Ошибка")
                            delay(300)
                        }
                        pager.animateScrollToPage((i+1)%titles.size)
                    } catch(e:Exception) {
                        currentCoroutineContext().ensureActive()
                        player.stop()
                        info=if(radio) "Нет доступной просмотренной заставки · листайте вверх" else "Фрагмент недоступен · листайте вверх"
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black))).padding(18.dp)) {
                Text(title.title,color=Color.White,fontSize=24.sp,maxLines=2,modifier=Modifier.clickable { open(title) })
                Text(if(enabled) info else "Фрагменты могут расходовать мобильный трафик",color=Color.LightGray,fontSize=13.sp)
                Row {
                    Text(if(enabled) "Стоп" else "▶ Включить",color=Color.White,modifier=Modifier.clickable { enabled=!enabled }.padding(10.dp))
                    Text(if(muted) "Со звуком" else "Без звука",color=Color.White,modifier=Modifier.clickable { muted=!muted }.padding(10.dp))
                    Text("Смотреть",color=Color(0xFFFF88AF),modifier=Modifier.clickable { route?.let(play) ?: open(title) }.padding(10.dp))
                }
            }
        }
    }
}
