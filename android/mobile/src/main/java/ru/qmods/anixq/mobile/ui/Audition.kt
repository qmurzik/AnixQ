package ru.qmods.anixq.mobile.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.*
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Room
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.qualityHeight

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun Audition(m: PlayerModel, option: ru.qmods.anixq.tv.data.Player) {
    val context = LocalContext.current
    val episode = m.episode ?: return
    val room by Room.roomId.collectAsState()
    if (!m.native || room != null || m.loading || option.team.id == m.player?.team?.id ||
        (!option.isNative && !option.canResolve)) return
    var active by remember(episode.id, option.team.id) { mutableStateOf(false) }
    TextButton(onClick = { active = !active }) {
        Text(if (active) "Стоп" else "▶ 8 с", color = Pal.pink)
    }
    if (!active) return
    LaunchedEffect(episode.id, option.team.id) {
        if (m.sampling != null) { active = false; return@LaunchedEffect }
        val original = m.player
        m.sampling = option.team.id
        val resume = m.playRequested
        val at = (m.pos * 1000).toLong()
        var sample: ExoPlayer? = null
        try {
            m.pause()
            withTimeout(19000) {
                val p = AnimeSources.resolve(option, m.title, episode)
                val q = p.hrefs.keys.minByOrNull { qualityHeight(it) } ?: error("Нет потока")
                val href = p.hrefs.getValue(q)
                val direct = href.startsWith("http")
                val url = if (direct) href else Api.videoUrl(Api.rankServers(href, m.networkClass()).first(), href)
                val headers = if (direct) p.headers else mapOf("Referer" to Api.SITE + "/") + p.headers
                val factory = DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers)
                val player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build()
                sample = player
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(p.mimeTypes[q]).build(), at)
                player.prepare()
                player.play()
                while (player.currentPosition < at + 8000 && player.playbackState != Player.STATE_ENDED) {
                    if (player.playerError != null) error("Ошибка аудио")
                    if (m.playRequested || m.player !== original) break
                    delay(100)
                }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            android.widget.Toast.makeText(context,"Не удалось прослушать озвучку",0).show()
        } finally {
            sample?.release()
            active = false
            m.sampling = null
            if (resume && m.player === original && m.episode == episode && !m.loading && !m.playRequested &&
                Room.roomId.value == null && (context as? android.app.Activity)?.hasWindowFocus() == true) m.toggle()
        }
    }
}
