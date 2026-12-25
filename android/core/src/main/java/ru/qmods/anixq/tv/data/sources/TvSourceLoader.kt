package ru.qmods.anixq.tv.data.sources

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import ru.qmods.anixq.tv.data.*

/** Runs in the card or episode scope. Keep later results for the picker without delaying playback. */
internal suspend fun <T> progressive(
    owner: CoroutineScope, loaders: Map<String,suspend ()->List<T>>, preferred:String,
    usable:(T)->Boolean, update:(List<T>)->Unit
):List<T> {
    val incoming=Channel<Pair<String,List<T>>>(loaders.size)
    loaders.forEach { (name,fetch) ->
        owner.launch {
            val items=try { fetch() } catch(e:Exception) {
                currentCoroutineContext().ensureActive()
                emptyList()
            }
            incoming.trySend(name to items)
        }
    }
    var pending=loaders.size
    var waiting=preferred in loaders
    var result=emptyList<T>()
    suspend fun receive() {
        val (name,items)=incoming.receive()
        pending--
        if(name==preferred) waiting=false
        result=result+items
    }
    while(pending>0 && (waiting || result.none(usable))) receive()
    val initial=result
    if(pending>0) owner.launch(start=CoroutineStart.DEFAULT) {
        yield()
        while(pending>0) {
            receive()
            update(result)
        }
    }
    return initial
}

internal fun preferredProvider(title:Title,id:Int?):String = when {
    id!=null && SourceIds.isShikiTeam(id) -> "shiki"
    id!=null && id in -999_999_999..-1 -> "yummy"
    id!=null && id in -1_536_870_911..-1_000_000_000 -> "animego"
    id!=null -> "animelib"
    else -> SourceIds.catalogSource(title.slug)
}
