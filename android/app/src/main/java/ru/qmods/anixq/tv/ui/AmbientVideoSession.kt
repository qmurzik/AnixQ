package ru.qmods.anixq.tv.ui

import ru.qmods.anixq.tv.data.Episode
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters

internal fun firstAmbientEpisode(episodes: List<Episode>): Episode? =
    episodes.firstOrNull { it.number.toDoubleOrNull() == 1.0 }
        ?: episodes.filter { val n = it.number.toDoubleOrNull(); n != null && n >= 1.0 && n % 1.0 == 0.0 }.minByOrNull { it.number.toDoubleOrNull()!! }
        ?: episodes.filter { (it.number.toDoubleOrNull() ?: 0.0) > 0.0 }.minByOrNull { it.number.toDoubleOrNull()!! }
        ?: episodes.firstOrNull()

internal fun muteAmbientTrackSelection(parameters: TrackSelectionParameters): TrackSelectionParameters =
    parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()

/** Pure timing policy shared by the real native idle player and offline tests. */
internal class AmbientVideoSession(val id: String, val coverSinceMs: Long, val dwellMs: Long) {
    var firstFrameAtMs: Long? = null
        private set
    private var bufferingSinceMs: Long? = null
    var terminal = false
        private set
    fun firstFrame(mediaId: String?, nowMs: Long) {
        if (!terminal && mediaId == id && firstFrameAtMs == null) firstFrameAtMs = nowMs
    }
    fun finish(mediaId: String?) {
        if (mediaId == id) terminal = true
    }
    /** A rendered frame can remain frozen during rebuffering. Bound that phase independently. */
    fun observeBuffering(nowMs: Long, buffering: Boolean): Boolean {
        if (!showVideo() || !buffering) { bufferingSinceMs = null; return false }
        val since = bufferingSinceMs ?: nowMs.also { bufferingSinceMs = it }
        if (nowMs - since < 5_000L) return false
        terminal = true
        return true
    }
    fun showVideo(): Boolean = firstFrameAtMs != null && !terminal
    fun remainingCoverMs(nowMs: Long): Long = (dwellMs - (nowMs - coverSinceMs)).coerceAtLeast(0L)
    fun remainingVideoMs(nowMs: Long): Long = firstFrameAtMs?.let { (dwellMs - (nowMs - it)).coerceAtLeast(0L) } ?: 0L
    fun fallbackDwellMs(nowMs: Long): Long = maxOf(remainingCoverMs(nowMs), if (terminal) remainingVideoMs(nowMs) else 0L)
}
