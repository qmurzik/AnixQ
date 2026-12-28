package ru.qmods.anixq.tv.data

import org.junit.Assert.*
import org.junit.Test

class TvUpdateTrackTest {
    private fun release(code: Int, beta: Boolean = false): Release {
        val name = "1.0.$code"
        val tag = if (beta) "tv-beta-v$name" else "tv-v$name"
        return Release(code, name, "", "https://github.com/qmurzik/AnixQ/releases/download/$tag/AnixQ-TV.apk", beta)
    }

    @Test fun stableIsDefaultAndInvalidPreferenceIsSafe() {
        assertEquals(TvUpdateTrack.STABLE, TvUpdateTrack.fromPreference(null))
        assertEquals(TvUpdateTrack.STABLE, TvUpdateTrack.fromPreference("invalid"))
        assertEquals(TvUpdateTrack.BETA, TvUpdateTrack.fromPreference("BETA"))
    }
    @Test fun stableNeverChoosesBeta() {
        assertEquals(release(151), selectTvRelease(TvUpdateTrack.STABLE, release(151), release(152, true)))
        assertNull(selectTvRelease(TvUpdateTrack.STABLE, null, release(152, true)))
    }
    @Test fun betaGetsNewestAndFallsBackToStable() {
        assertEquals(release(152, true), selectTvRelease(TvUpdateTrack.BETA, release(151), release(152, true)))
        assertEquals(release(153), selectTvRelease(TvUpdateTrack.BETA, release(153), release(152, true)))
        assertEquals(release(153), selectTvRelease(TvUpdateTrack.BETA, release(153), release(153, true)))
        assertEquals(release(151), selectTvRelease(TvUpdateTrack.BETA, release(151), null))
        assertEquals(release(152, true), selectTvRelease(TvUpdateTrack.BETA, null, release(152, true)))
        assertNull(selectTvRelease(TvUpdateTrack.BETA, null, null))
    }
    @Test fun releaseUrlMustMatchChannelAndExpectedRepo() {
        assertTrue(isTvReleaseUrl(release(151), "tv"))
        assertTrue(isTvReleaseUrl(release(152, true), "tv-beta"))
        assertFalse(isTvReleaseUrl(release(152, true), "tv"))
        assertFalse(isTvReleaseUrl(release(151).copy(apk = "https://example.test/AnixQ-TV.apk"), "tv"))
    }
}
