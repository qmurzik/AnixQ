package ru.qmods.anixq.mobile.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.*
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.tv.data.*

private val previewLock = kotlinx.coroutines.sync.Mutex()

@Composable
internal fun LocalPreview(entry: WatchEntry, modifier: Modifier) {
    if (!Store.hoverPreview || Store.weakDevice || Store.noSpoilers || Pip.model != null || entry.pos < 5) return
    val file = remember(entry.episodeId) { Downloads.localFile(entry.episodeId) } ?: return
    var frame by remember(file) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(file,entry.pos) {
        delay(700)
        previewLock.lock()
        try {
            withContext(Dispatchers.IO) {
                val reader = android.media.MediaMetadataRetriever()
                try {
                    reader.setDataSource(file.path)
                    repeat(12) { i ->
                        ensureActive()
                        val us = ((entry.pos - 4 + i * .30) * 1000000).toLong()
                        if (android.os.Build.VERSION.SDK_INT >= 27) {
                            frame = reader.getScaledFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST,320,180)?.asImageBitmap()
                            delay(240)
                        }
                    }
                } finally { reader.release() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Poster remains visible if the codec is unavailable. */ }
        finally { frame = null; previewLock.unlock() }
    }
    frame?.let { androidx.compose.foundation.Image(it,null,modifier,contentScale = ContentScale.Crop) }
}
