package ru.qmods.anixq.mobile.ui

import org.junit.Assert.*
import org.junit.Test
import ru.qmods.anixq.tv.data.Title

class MiniPlayerNavigationTest {
    @Test fun browsingAndExpandingKeepTheSamePlaybackRoute() {
        val nav = Nav()
        val title = Title(1, "title")
        val playback = PlayerRoute(title, episodeId = 12, startAt = 128.0)
        nav.open(title)
        nav.play(playback)
        nav.minimizePlayer()
        assertEquals(TitleRoute(title), nav.top)
        assertSame(playback, nav.playerRoute)

        nav.push(SettingsRoute)
        nav.expandPlayer()
        assertSame(playback, nav.top)
        nav.minimizePlayer()
        assertSame(SettingsRoute, nav.top)
        nav.closePlayer()
        assertNull(nav.playerRoute)
        assertSame(SettingsRoute, nav.top)
    }

    @Test fun searchLensRetainsSearchTextAndMiniplayerSession() {
        val nav = Nav()
        nav.searchText = "anime"
        val playback = PlayerRoute(Title(1, "title"), episodeId = 12)
        nav.play(playback)
        nav.minimizePlayer()
        nav.tab = Tab.CATALOG
        nav.openSearch()
        assertEquals(Tab.SEARCH, nav.tab)
        assertTrue(nav.focusSearch)
        assertEquals("anime", nav.searchText)
        assertSame(playback, nav.playerRoute)
        nav.focusSearch = false
        nav.open(Title(2, "another"))
        nav.pop()
        assertFalse(nav.focusSearch)
        assertEquals(Tab.SEARCH, nav.tab)
        assertSame(playback, nav.playerRoute)
        nav.closeSearch()
        assertEquals(Tab.CATALOG, nav.tab)
        assertEquals("anime", nav.searchText)
        assertSame(playback, nav.playerRoute)
    }

    @Test fun startingAnotherEpisodeReplacesTheMinimizedSession() {
        val nav = Nav()
        val first = PlayerRoute(Title(1, "first"), episodeId = 1)
        val second = PlayerRoute(Title(2, "second"), episodeId = 2)
        nav.play(first)
        nav.minimizePlayer()
        nav.play(second)
        assertSame(second, nav.playerRoute)
        assertEquals(listOf(second), nav.stack.toList())
        nav.pop()
        assertNull(nav.playerRoute)
        assertNull(nav.top)
    }
}
