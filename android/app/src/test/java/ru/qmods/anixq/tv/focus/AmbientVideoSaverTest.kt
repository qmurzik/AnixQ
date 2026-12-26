package ru.qmods.anixq.tv.focus

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.ui.AmbientVideoSession
import ru.qmods.anixq.tv.ui.firstAmbientEpisode
import ru.qmods.anixq.tv.ui.muteAmbientTrackSelection

/** Synthetic playback events only. No network media, decoder, or external provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AmbientVideoSaverTest {
    @Test fun firstEpisodeNotResumeOrListOrder() {
        val special = Episode(21, "0", "Special", 0)
        val later = Episode(22, "12", null, 1)
        val first = Episode(23, "1.0", null, 2)
        assertEquals(first, firstAmbientEpisode(listOf(special, later, first)))
        assertEquals(later, firstAmbientEpisode(listOf(special, later)))
        assertNull(firstAmbientEpisode(emptyList()))
    }

    @Test fun delayedFirstFrameKeepsCoverAndOwnDwell() {
        val s = AmbientVideoSession("sample", 0, 12_000)
        assertFalse(s.showVideo())
        assertEquals(7_000L, s.remainingCoverMs(5_000))
        s.firstFrame("sample", 6_000)
        assertTrue(s.showVideo())
        assertEquals(12_000L, s.remainingVideoMs(6_000))
        assertEquals(0L, s.remainingVideoMs(18_000))
    }

    @Test fun staleFrameAndTerminalEventsCannotRevealOtherClip() {
        val s = AmbientVideoSession("next", 0, 24_000)
        s.firstFrame("previous", 200)
        s.finish("previous")
        assertFalse(s.showVideo())
        assertFalse(s.terminal)
        s.finish("next")
        s.firstFrame("next", 300)
        assertFalse(s.showVideo())
        assertTrue(s.terminal)
        assertEquals(23_700L, s.remainingCoverMs(300))
    }

    @Test fun shortEndedClipReturnsToCoverForRemainder() {
        val s = AmbientVideoSession("clip", 100, 45_000)
        s.firstFrame("clip", 200)
        s.finish("clip")
        assertFalse(s.showVideo())
        assertEquals(44_000L, s.remainingCoverMs(1_100))
    }

    @Test fun noAudioTrackIsSelectedInSaver() {
        val muted = muteAmbientTrackSelection(TrackSelectionParameters.Builder().build())
        assertTrue(muted.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertFalse(muted.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
    }
}
