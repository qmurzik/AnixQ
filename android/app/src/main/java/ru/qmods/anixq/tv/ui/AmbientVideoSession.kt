package ru.qmods.anixq.tv.ui

import ru.qmods.anixq.tv.data.Episode
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters

internal fun firstAmbientEpisode(episodes: List<Episode>): Episode? =
    episodes.firstOrNull { it.number.toDoubleOrNull() == 1.0 }
        ?: episodes.filter { (it.number.toDoubleOrNull() ?: 0.0) > 0.0 }.minByOrNull { it.number.toDoubleOrNull()!! }
        ?: episodes.firstOrNull()

internal fun muteAmbientTrackSelection(parameters: TrackSelectionParameters): TrackSelectionParameters =
    parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()

/** Pure timing policy shared by the real native idle player and offline tests. */
internal class AmbientVideoSession(val id: String, val coverSinceMs: Long, val dwellMs: Long) {
    var firstFrameAtMs: Long? = null
        private set
    var terminal = false
        private set
    fun firstFrame(mediaId: String?, nowMs: Long) {
        if (!terminal && mediaId == id && firstFrameAtMs == null) firstFrameAtMs = nowMs
    }
    fun finish(mediaId: String?) {
        if (mediaId == id) terminal = true
    }
    fun showVideo(): Boolean = firstFrameAtMs != null && !terminal
    fun remainingCoverMs(nowMs: Long): Long = (dwellMs - (nowMs - coverSinceMs)).coerceAtLeast(0L)
    fun remainingVideoMs(nowMs: Long): Long = firstFrameAtMs?.let { (dwellMs - (nowMs - it)).coerceAtLeast(0L) } ?: 0L
}
