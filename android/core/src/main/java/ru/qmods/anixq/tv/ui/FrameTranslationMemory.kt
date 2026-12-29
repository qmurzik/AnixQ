package ru.qmods.anixq.tv.ui

import android.graphics.Bitmap
import java.security.MessageDigest
import java.nio.ByteBuffer

/** Exact visible-frame cache: only translated labels, never a bitmap or media URL. */
internal class FrameTranslationMemory(
    private val clock:()->Long,
    private val capacity:Int=8,
    private val ttlMs:Long=60_000L,
) {
    data class Key(val playbackEpoch:Long,val positionMs:Long,val script:String,val mode:String,val fingerprint:String)
    private data class Entry(val labels:List<FrameTranslatedLabel>,val at:Long)
    private val entries=LinkedHashMap<Key,Entry>(8,.75f,true)
    fun get(key:Key):List<FrameTranslatedLabel>? {
        val entry=entries[key] ?: return null
        if(clock()-entry.at>=ttlMs) { entries.remove(key);return null }
        return entry.labels
    }
    fun put(key:Key,labels:List<FrameTranslatedLabel>) {
        if(labels.isEmpty()||labels.any{it.original.isBlank()||it.translated.isBlank()})return
        entries[key]=Entry(labels.toList(),clock())
        while(entries.size>capacity) entries.remove(entries.keys.first())
    }
    fun clear()=entries.clear()
}

/** Include dimensions and full ARGB pixels; identical time alone never hits the cache. */
internal fun framePixelFingerprint(bitmap:Bitmap):String {
    val digest=MessageDigest.getInstance("SHA-256")
    digest.update(ByteBuffer.allocate(8).putInt(bitmap.width).putInt(bitmap.height).array())
    val row=IntArray(bitmap.width)
    val storage=ByteBuffer.allocate(bitmap.width*4)
    for(y in 0 until bitmap.height) {
        bitmap.getPixels(row,0,bitmap.width,0,y,bitmap.width,1)
        storage.clear()
        for(pixel in row) storage.putInt(pixel)
        digest.update(storage.array())
    }
    return digest.digest().joinToString(""){ "%02x".format(it.toInt() and 0xff) }
}
