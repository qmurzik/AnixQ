package ru.qmods.anixq.tv.focus

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.ui.ambientArtworkChoice
import ru.qmods.anixq.tv.ui.ambientArtworkDecodeSize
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
        assertEquals(later, firstAmbientEpisode(listOf(special, later, Episode(31, "1.5", null, 2))))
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

    @Test fun transientRebufferRecoversButFiveSecondFreezeFallsBack() {
        val s = AmbientVideoSession("clip", 0, 45_000)
        s.firstFrame("clip", 100)
        assertFalse(s.observeBuffering(500, true))
        assertFalse(s.observeBuffering(3_000, false))
        assertFalse(s.observeBuffering(4_000, true))
        assertFalse(s.observeBuffering(8_999, true))
        assertTrue(s.observeBuffering(9_000, true))
        assertFalse(s.showVideo())
        assertEquals(36_100L, s.fallbackDwellMs(9_000))
    }

    @Test fun noAudioTrackIsSelectedInSaver() {
        val muted = muteAmbientTrackSelection(TrackSelectionParameters.Builder().build())
        assertTrue(muted.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertFalse(muted.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
    }

    @Test fun neverTreatThumbnailAsAFullScreenBackdrop() {
        val title = Title(1, "sample", cover = "https://example.test/cover.jpg",
            coverThumb = "https://example.test/thumb.jpg")
        assertNull(ambientArtworkChoice(title, null).wide)
        assertEquals(title.cover, ambientArtworkChoice(title, null).poster)
        val same = Detail(title, null, title.coverThumb, emptyList())
        assertNull(ambientArtworkChoice(title, same).wide)
        val better = title.copy(cover = "https://example.test/full.jpg")
        val detail = Detail(better, null, "https://example.test/backdrop.jpg", emptyList())
        assertEquals(better.cover, ambientArtworkChoice(title, detail).poster)
        assertEquals(detail.background, ambientArtworkChoice(title, detail).wide)
        val unrelated = detail.copy(title = better.copy(id = 2))
        assertEquals(title.cover, ambientArtworkChoice(title, unrelated).poster)
        assertNull(ambientArtworkChoice(title, unrelated).wide)
        assertEquals(title.coverThumb, ambientArtworkChoice(title.copy(cover = null), null).poster)
    }

    @Test fun artworkDecodeTargetsPhysicalPixelsAndNeverUnboundedOriginalSize() {
        assertEquals(1920 to 1080, ambientArtworkDecodeSize(3840, 2160, weak = true, animated = true))
        assertEquals(3840 to 2160, ambientArtworkDecodeSize(3840, 2160, weak = false, animated = true))
        assertEquals(2208 to 1242, ambientArtworkDecodeSize(1920, 1080, weak = false, animated = true))
        assertEquals(1920 to 1080, ambientArtworkDecodeSize(1920, 1080, weak = false, animated = false))
        assertEquals(1 to 1, ambientArtworkDecodeSize(0, 0, weak = true, animated = false))
    }
}
