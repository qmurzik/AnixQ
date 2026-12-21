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
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import ru.qmods.anixq.tv.data.*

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
    val player=remember(context) {
        ExoPlayer.Builder(context).setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(3000,9000,450,1200).build()).build().apply {
            setHandleAudioBecomingNoisy(true)
        }
    }
    val scope=rememberCoroutineScope()
    val window=remember(radio) {
        ClipWindow(scope) { title ->
            withTimeout(if(radio) 18000L else 10000L) { ClipMedia(context,resolveClip(title,radio)) }
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    DisposableEffect(window,enabled) { onDispose { window.retain(emptySet()) } }
    SideEffect { player.volume=if(muted) 0f else 1f }
    val index=pager.settledPage.coerceIn(titles.indices)
    val current=titles[index]
    val next=titles[(index+1)%titles.size]
    var route by remember(current.slug,enabled) { mutableStateOf<PlayerRoute?>(null) }
    var info by remember(current.slug,enabled) { mutableStateOf("Ищем фрагмент…") }
    val latestNext by rememberUpdatedState(next)
    LaunchedEffect(player,enabled,current.slug) {
        player.stop()
        player.clearMediaItems()
        if(!enabled) return@LaunchedEffect
        window.retain(setOf(current.slug,next.slug))
        try {
            val media=window.request(current).await().getOrThrow()
            route=media.clip.route
            player.repeatMode=if(titles.size==1) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            player.setMediaSources(media.sources())
            player.prepare()
            player.play()
            withTimeout(7000) {
                while(player.playbackState!=Player.STATE_READY) {
                    if(player.playerError!=null || player.playbackState==Player.STATE_ENDED) error("Ошибка")
                    delay(50)
                }
            }
            info=media.clip.label
            if(!radio && titles.size>1) launch {
                delay(500)
                val following=latestNext
                val prepared=window.request(following).await().getOrNull() ?: return@launch
                val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
                if(cm?.isActiveNetworkMetered==false && following.slug==latestNext.slug) prepared.warm()
            }
            while(player.playbackState!=Player.STATE_ENDED) {
                if(player.playerError!=null) error("Ошибка")
                delay(150)
            }
            if(!pager.isScrollInProgress && pager.pageCount>1)
                pager.animateScrollToPage((pager.settledPage+1)%pager.pageCount)
        } catch(e:Exception) {
            currentCoroutineContext().ensureActive()
            window.retain(emptySet())
            player.stop()
            info=if(radio) "Нет доступной просмотренной заставки · листайте вверх" else "Фрагмент недоступен · листайте вверх"
        }
    }
    VerticalPager(pager,Modifier.fillMaxSize(),key={titles[it].slug}) { i ->
        val title=titles[i]
        val active=index==i && enabled
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Img(title.poster,Modifier.fillMaxSize(),alpha=.42f)
            if(active && !radio) AndroidView(factory={ PlayerView(it).apply { useController=false; this.player=player } },
                modifier=Modifier.fillMaxSize(), onRelease={ it.player=null })
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black))).padding(18.dp)) {
                Text(title.title,color=Color.White,fontSize=24.sp,maxLines=2,modifier=Modifier.clickable { open(title) })
                Text(if(active) info else "Фрагменты могут расходовать мобильный трафик",color=Color.LightGray,fontSize=13.sp)
                Row {
                    Text(if(enabled) "Стоп" else "▶ Включить",color=Color.White,modifier=Modifier.clickable { enabled=!enabled }.padding(10.dp))
                    Text(if(muted) "Со звуком" else "Без звука",color=Color.White,modifier=Modifier.clickable { muted=!muted }.padding(10.dp))
                    Text("Смотреть",color=Color(0xFFFF88AF),modifier=Modifier.clickable { route?.takeIf { active }?.let(play) ?: open(title) }.padding(10.dp))
                }
            }
        }
    }
}

