package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.*

/** Only the visible clip and one neighbour may have outstanding requests. */
internal class ClipWindow<T>(private val scope:CoroutineScope,private val load:suspend (Title)->T) {
    private val pending=mutableMapOf<String,Deferred<Result<T>>>()
    fun retain(keys:Set<String>) {
        (pending.keys-keys).forEach { pending.remove(it)?.cancel() }
    }
    fun request(title:Title):Deferred<Result<T>> = pending.getOrPut(title.slug) {
        scope.async {
            try { Result.success(load(title)) }
            catch(e:Exception) { currentCoroutineContext().ensureActive(); Result.failure(e) }
        }
    }
}

internal data class Clip(val route:PlayerRoute,val label:String,val url:String,
    val headers:Map<String,String>,val mime:String?,val tracks:List<Segment>)

internal suspend fun resolveClip(title:Title,radio:Boolean):Clip {
    val entry=PlaybackHistory.lastEntry(title)
    val local=Downloads.items.value.values.filter { it.title.slug==title.slug && Downloads.localFile(it.key)!=null }
        .minByOrNull { it.episode.index }?.takeIf { !Store.noSpoilers || it.episode.index==0 || it.key==entry?.episodeId }
    val ep=local?.episode ?: (TitleCache.episodes[title.slug]?.takeIf { it.isNotEmpty() } ?: AnimeSources.episodes(title))
        .firstOrNull { it.id==entry?.episodeId || entry==null } ?: error("Нет серий")
    val p=local?.let { Downloads.offlinePlayer(it.key) } ?: run {
        // A sample doesn't need the full dub list. Keep the original selection for radio.
        val fast=if(!radio && ep.id>0 && !SourceIds.isYummy(title.slug) && !SourceIds.isShiki(title.slug))
            withTimeoutOrNull(3200) {
                try { Api.players(ep.id).filter { it.isNative && it.hrefs.isNotEmpty() } }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { emptyList() }
            }.orEmpty() else emptyList()
        if(fast.isNotEmpty()) Store.playbackChoice(title,fast) ?: fast.first()
        else {
            val list=AnimeSources.players(title,ep).filter { it.isNative || it.canResolve }
            val choice=Store.playbackChoice(title,list) ?: list.firstOrNull { it.isNative } ?: list.firstOrNull() ?: error("Нет видео")
            AnimeSources.resolve(choice,title,ep)
        }
    }
    val q=p.hrefs.keys.minByOrNull { kotlin.math.abs(qualityHeight(it)-480) } ?: error("Нет потока")
    val href=p.hrefs.getValue(q)
    val url=if(href.startsWith("http") || href.startsWith("file:")) href else Api.videoUrl(Api.rankServers(href,"clips").first(),href)
    val tracks=if(radio) p.segments.filter { (it.isOpening || it.isEnding) && it.to>it.from && (entry?.pos ?: 0.0)>=it.to }
        else listOf(Segment("clip",0.0,20.0))
    require(tracks.isNotEmpty())
    return Clip(PlayerRoute(title,ep.id,p.team.id,resume=entry!=null),"Серия ${ep.number} · ${p.team.name}",url,p.headers,p.mimeTypes[q],tracks)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class ClipMedia(context:Context,val clip:Clip) {
    private val upstream=DefaultDataSource.Factory(context,OkHttpDataSource.Factory(Api.http).setDefaultRequestProperties(clip.headers))
    private val cached=ru.qmods.anixq.tv.ui.MediaBuffer.current?.takeIf {
        clip.url.startsWith("https://") && android.net.Uri.parse(clip.url).path.orEmpty().endsWith(".mp4",true) &&
            clip.headers.keys.all { it.lowercase() in listOf("referer","origin","user-agent") }
    }?.let { CacheDataSource.Factory().setCache(it).setUpstreamDataSourceFactory(upstream)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR) }

    fun sources() = clip.tracks.map { seg ->
        val factory:DataSource.Factory=cached ?: upstream
        val window=MediaItem.ClippingConfiguration.Builder().setStartPositionMs((seg.from*1000).toLong())
            .setEndPositionMs((seg.to*1000).toLong()).build()
        DefaultMediaSourceFactory(factory).createMediaSource(MediaItem.Builder().setUri(clip.url)
            .setMimeType(clip.mime).setClippingConfiguration(window).build())
    }

    suspend fun warm() {
        val factory=cached ?: return
        withContext(Dispatchers.IO) {
            val source=factory.createDataSource()
            try {
                source.open(DataSpec.Builder().setUri(clip.url).setLength(384L*1024).build())
                val bytes=ByteArray(16384)
                while(isActive && source.read(bytes,0,bytes.size)>0) ensureActive()
            } catch(_:java.io.IOException) { /* Best effort; playback can read directly. */ }
            finally { runCatching { source.close() } }
        }
    }
}
