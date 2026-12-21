package ru.qmods.anixq.tv.ui

import android.content.Context
import androidx.media3.datasource.cache.*
import androidx.media3.database.StandaloneDatabaseProvider

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object MediaBuffer {
    @Volatile var current: SimpleCache? = null
        private set
    private val started = java.util.concurrent.atomic.AtomicBoolean()
    fun start(context:Context) {
        if(!started.compareAndSet(false,true)) return
        kotlin.concurrent.thread(name="AnixQ-media-buffer",isDaemon=true) {
            runCatching {
                val dir=context.cacheDir.resolve("replay")
                if(context.cacheDir.usableSpace > 512L*1024*1024) current=SimpleCache(dir,
                    LeastRecentlyUsedCacheEvictor(192L*1024*1024),StandaloneDatabaseProvider(context))
            }
        }
    }
}
