package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.qmods.anixq.mobile.data.AnimeNews
import ru.qmods.anixq.tv.data.Title

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NewsContinuityTest {
    @get:Rule val rule = createComposeRule()
    private fun feed() = AnimeNews.Feed((1..35).map { id ->
        AnimeNews.Entry("topic:$id", AnimeNews.Kind.ANNOUNCEMENT, "Анонс тайтла $id", null, 1_700_000_000_000L + id,
            "https://shikimori.io/forum/news/$id", null, listOf(id), null, null)
    }, incomplete = false, cached = false)

    @Test fun returnsToSameNewsPositionAfterTitleRoute() {
        val nav = Nav()
        val context = ApplicationProvider.getApplicationContext<Context>()
        rule.runOnIdle {
            Looks.init(context)
            nav.tab = Tab.NEWS
            nav.newsState.filter = "ANNOUNCEMENT"
            runBlocking { nav.newsState.loadIfNeeded { feed() } }
        }
        rule.setContent { if (nav.top == null) NewsScreen(nav) else Text("Title route") }
        rule.onNodeWithTag("news-feed").performScrollToIndex(15)
        var index = 0
        var offset = 0
        rule.runOnIdle {
            index = nav.newsState.listState.firstVisibleItemIndex
            offset = nav.newsState.listState.firstVisibleItemScrollOffset
            assertTrue(index > 0)
            nav.push(TitleRoute(Title(1,"example")))
        }
        rule.waitForIdle()
        rule.runOnIdle { nav.pop() }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(index, nav.newsState.listState.firstVisibleItemIndex)
            assertEquals(offset, nav.newsState.listState.firstVisibleItemScrollOffset)
            assertEquals("ANNOUNCEMENT", nav.newsState.filter)
            assertEquals(35, nav.newsState.feed!!.entries.size)
        }
    }

    @Test fun onlyExplicitRefreshFetchesAgainOnQuickReturn() = runBlocking {
        val state = NewsScreenState()
        var hits = 0
        state.loadIfNeeded(1000L) { force -> assertFalse(force); hits++; feed() }
        state.loadIfNeeded(2000L) { fail("Quick return re-fetched"); feed() }
        state.attempt++
        state.loadIfNeeded(3000L) { force -> assertTrue(force); hits++; feed() }
        assertEquals(2, hits)
        assertEquals(35, state.feed!!.entries.size)
    }
}
