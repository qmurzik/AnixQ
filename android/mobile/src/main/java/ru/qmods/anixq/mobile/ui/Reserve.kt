package ru.qmods.anixq.mobile.ui

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.*

internal suspend fun findReserve(title:Title, ep:Episode, current:Player, players:List<Player>, network:String,
    report:(String)->Unit):Player? = coroutineScope {
    val alternatives=players.filter {
        (it.source!=current.source || it.balancer!=current.balancer) && PlaybackLabels.dubKey(it.team)==PlaybackLabels.dubKey(current.team)
            && (it.isNative || it.canResolve) && AnimeSources.supported(it)
    }.distinctBy { it.source to it.balancer }.take(2)
    if(alternatives.isEmpty()) return@coroutineScope null
    val results=Channel<Player?>(alternatives.size)
    val jobs=alternatives.map { candidate ->
        launch {
            val label=listOfNotNull(candidate.source,candidate.balancer).joinToString(" · ")
            val start=System.nanoTime()
            val ready=try {
                withTimeoutOrNull(8500) {
                    val p=AnimeSources.resolve(candidate,title,ep)
                    val q=p.hrefs.keys.minByOrNull { kotlin.math.abs(qualityHeight(it)-720) } ?: return@withTimeoutOrNull null
                    val href=p.hrefs.getValue(q)
                    val url=if(href.startsWith("http")) href else Api.videoUrl(Api.rankServers(href,network).first(),href)
                    val req=okhttp3.Request.Builder().url(url).apply { p.headers.forEach { (k,v)->header(k,v) } }
                        .header("Range","bytes=0-65535").build()
                    Api.http.newCall(req).awaitResult { res ->
                        val src=res.body?.source()
                        val mime=res.header("Content-Type").orEmpty().lowercase()
                        val ok=res.isSuccessful && !mime.contains("html") && !mime.contains("json") && src!=null &&
                            src.request(7) &&
                            (src.peek().readUtf8(7)=="#EXTM3U" || (!mime.startsWith("text") && src.request(4096)))
                        p.takeIf { ok }
                    }
                }
            } catch(e:CancellationException) { throw e } catch(_:Exception) { null }
            report("$label · "+if(ready!=null) "ответ за ${(System.nanoTime()-start)/1000000} мс" else "поток не подтверждён")
            results.send(ready)
        }
    }
    try {
        repeat(jobs.size) { results.receive()?.let { return@coroutineScope it } }
        null
    } finally { jobs.forEach { it.cancel() } }
}
