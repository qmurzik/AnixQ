package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Player
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Team
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.data.sources.SourceIds

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackHistoryTest {
    @Test fun filteredPlaybackDoesNotWriteProgressAndExistingEntriesStayHiddenOnPhone() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Store.init(context, "playback-history-test")
        PlaybackHistory.init(context)
        val filtered = Title(7351, "7351--sample", age = "PG-13")
        val ordinary = Title(7352, "7352--sample")
        val unknown = Title(7353, "7353--sample")
        val rated = Title(7354, "7354--sample", age = "PG_13")
        val adultUnclassified = Title(7355, "7355--sample", age = "18+")
        val team = Team(10, "Dub", false)
        val episode = Episode(5650, "1", null, 0)
        val player = Player(team, "animelib", null, mapOf("720p" to "file:///sample.mp4"),
            emptyList(), null, null, source = "animego")
        PlaybackHistory.remember(filtered, listOf("Драма", " ХЕНТАЙ "))
        PlaybackHistory.remember(ordinary, listOf("Драма", "Романтика"))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            for (title in listOf(filtered, ordinary, unknown, rated, adultUnclassified)) {
                val model = PlayerModel(context, scope, title, PlayerRoute(title))
                model.episodes = listOf(episode.copy(id = title.id + 10))
                model.players = listOf(player)
                model.load(0, teamId = team.id, keepPos = 90.0)
                assertFalse(model.failed)
                model.pos = 90.0
                model.dur = 1000.0
                model.saveProgress(force = true)
                model.release()
            }
            assertNull(Store.lastEntry(filtered.id))
            assertNull(Store.lastEntry(unknown.id))
            assertNull(Store.lastEntry(adultUnclassified.id))
            assertEquals(90.0, Store.lastEntry(ordinary.id)!!.pos, 0.01)
            assertEquals(90.0, Store.resumeEpisode(rated, episode.copy(id = rated.id + 10))!!, 0.01)

            Store.init(context, "playback-history-different-profile")
            Store.init(context, "playback-history-test")
            assertEquals(90.0, Store.resumeEpisode(rated, episode.copy(id = rated.id + 10))!!, 0.01)

            Store.updateProgress(filtered, episode, team, 30.0, 1000.0)
            assertNotNull(Store.lastEntry(filtered.id))
            assertNull(PlaybackHistory.lastEntry(filtered))
            assertEquals(setOf(ordinary.id, rated.id), PlaybackHistory.continueEntries().map { it.title.id }.toSet())
        } finally {
            scope.cancel()
        }
    }

    @Test fun missingPrimaryMetadataUsesOnlyTheMatchingFallbackCard() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Store.init(context, "playback-history-fallback-test")
        PlaybackHistory.init(context)
        val title = Title(7360, "7360--sample", shikiId = 20, typeLabel = "TV", year = 2002)
        val shiki = Title(SourceIds.shikiTitle(20), "shiki:20", shikiId = 20, malId = 20,
            typeLabel = "TV", year = 2002, age = "PG_13")
        val loadFailure: suspend (String) -> Detail = { throw java.io.IOException("Unavailable") }
        val mismatch = title.copy(id = 7361, slug = "7361--sample", year = 2017)
        val hidden = title.copy(id = 7362, slug = "7362--sample")

        PlaybackHistory.classify(title, loadFailure) { Detail(shiki, null, null, emptyList()) }
        PlaybackHistory.classify(mismatch, loadFailure) { Detail(shiki, null, null, listOf("Драма")) }
        PlaybackHistory.classify(hidden, loadFailure) { Detail(shiki.copy(age = "Rx"), null, null, emptyList()) }

        assertTrue(PlaybackHistory.canRecord(title))
        assertFalse(PlaybackHistory.canRecord(mismatch))
        assertFalse(PlaybackHistory.canRecord(hidden.copy(age = "PG-13")))
        PlaybackHistory.remember(title, listOf("Hentai"))
        assertFalse(PlaybackHistory.canRecord(title))
    }
}
