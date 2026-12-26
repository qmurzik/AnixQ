package ru.qmods.anixq.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.YummyAnime
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.panorama.CinemaTheme
import ru.qmods.anixq.tv.ui.panorama.PanoramaTitleContent
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.io.IOException

/**
 * Render the production TV Compose screens with committed still artwork and a
 * synthetic playback position. No video decoder, account, stream or live data.
 * Robolectric's software Canvas uses the deliberate static glass material.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class GlassPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val scopes = mutableListOf<kotlinx.coroutines.CoroutineScope>()
    private var oldProxy: ProxySelector? = null
    private var oldRecentSearches = emptyList<String>()
    private val fixture by lazy { JSONObject(javaClass.getResourceAsStream("/panorama/titles.json")!!.reader().readText()).getJSONArray("response") }
    private val titles by lazy { (0 until fixture.length()).mapNotNull { YummyAnime.parseTitle(fixture.getJSONObject(it)) } }
    private val heroJson by lazy { JSONObject(javaClass.getResourceAsStream("/panorama/anilib-title.json")!!.reader().readText()).getJSONObject("data") }
    private val hero by lazy { Title.fromApi(heroJson)!! }
    private val background by lazy { heroJson.getJSONObject("background").getString("url") }

    private fun painter(name: String): BitmapPainter {
        val bitmap = javaClass.getResourceAsStream("/panorama/$name.jpg")!!.use(BitmapFactory::decodeStream)
        return BitmapPainter(bitmap.asImageBitmap())
    }

    @Before fun setup() {
        // Stop any metadata refresh from contacting external services. The same
        // cached/local fixtures drive every screen regardless of network state.
        oldProxy = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9)))
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        })
        context.getSharedPreferences("tv.appearance", 0).edit().clear().commit()
        context.getSharedPreferences("crystal-preview", 0).edit().clear().commit()
        TvAppearance.init(context)
        TvAppearance.select(TvAppearance.Mode.GLASS)
        TvAppearance.chooseGlassQuality(TvAppearance.GlassQuality.ECONOMY)
        TvAppearance.chooseMotion(TvAppearance.Motion.FULL)
        Store.init(context, "crystal-preview")
        oldRecentSearches = Store.recentSearches.toList()
        // Simulate a capable TV so the local visual fixture exercises the animated path.
        runCatching { Store::class.java.getDeclaredField("weakDevice").apply { isAccessible = true }.setBoolean(Store, false) }
        Store.bookmarks.clear(); Store.history.clear(); Store.navSounds = false; Store.hoverPreview = false
        ru.qmods.anixq.tv.data.Profiles.list.value = listOf(Profile("main", "Я", 0xFFCFBFFF))
        Focus.barActive = false
        listOf("panorama:home", "panorama:library", "panorama:catalog", "settings", "panorama:title:${hero.id}").forEach(Focus::reset)
        val painters = titles.associate { t -> t.poster to painter("poster-${-t.id}") }
        val cover = painter("cinema-poster")
        val art = painter("cinema-backdrop")
        CoverOverride.load = { url -> when (url) {
            background, "preview://still" -> art
            hero.poster, hero.thumb -> cover
            else -> painters[url] ?: cover
        } }
        val rows = listOf("Новые серии" to (listOf(hero) + titles), "В центре внимания" to titles.reversed())
        val serialized = JSONArray()
        rows.forEach { (name, list) ->
            serialized.put(JSONObject().put("n", name).put("t", JSONArray().apply { list.forEach { put(it.toSync()) } }))
        }
        context.getSharedPreferences("crystal-preview", 0).edit().putString("home.cache", serialized.toString()).commit()
        HomeData.rows.value = rows
        TitleCache.detail[hero.slug] = Detail(hero,
            "Танджиро отправляется в опасное путешествие, чтобы спасти сестру и найти ответы после нападения демонов.",
            background, listOf("Приключения", "Фэнтези", "Сёнэн"))
        TitleCache.episodes[hero.slug] = (1..16).map { Episode(7100 + it, "$it", if (it == 6) "Решающая битва" else null, it - 1) }
        TitleCache.teams[hero.slug] = listOf(TeamOption(Team(1,"AniLibria",false),true,true), TeamOption(Team(2,"Studio Band",false),false,true))
    }

    @After fun clean() {
        scopes.forEach { it.cancel() }
        CoverOverride.load = null
        Store.recentSearches = oldRecentSearches
        TvAppearance.select(TvAppearance.Mode.CLASSIC)
        Focus.barActive = false
        ProxySelector.setDefault(oldProxy)
    }

    private fun capture(name: String, dialog: Boolean = false) = rule.runOnIdle {
        val view = if (dialog) (org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView ?: rule.activity.window.decorView) else rule.activity.window.decorView
        check(view.width > 0 && view.height > 0)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val path = File("build/reports/glass-preview/$name.png").apply { parentFile?.mkdirs() }
        path.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun home() {
        val nav = Nav().apply { picking = false }
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("aperture-hero-primary").assertExists()
        rule.onNodeWithTag("aperture-contrast").assertExists()
        rule.mainClock.advanceTimeBy(200)
        capture("01-home")
        rule.onAllNodesWithTag("panorama-title-${titles[0].id}").onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        rule.mainClock.advanceTimeBy(750)
        capture("01b-home-focused")
    }

    @Test fun homeLargeFont() {
        TvAppearance.chooseTextSize(TvAppearance.TextSize.LARGE)
        val nav = Nav().apply { picking = false }
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("aperture-hero-primary").assertExists()
        rule.mainClock.advanceTimeBy(300)
        capture("13-home-large-font")
    }

    @Test fun ambientGallery() {
        rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) {
            CinemaTheme { FavouritesSaver() }
        } } }
        rule.onNodeWithTag("tv-ambient-gallery").assertExists()
        rule.onNodeWithTag("tv-ambient-clock").assertExists()
        rule.mainClock.advanceTimeBy(400)
        capture("14-ambient")
        rule.mainClock.advanceTimeBy(14000)
        rule.onNodeWithTag("tv-ambient-caption").assertExists()
        capture("15-ambient-next")
    }

    @Test fun ambientPresets() {
        TvAppearance.chooseAmbientStyle(TvAppearance.AmbientStyle.CINEMA)
        TvAppearance.chooseAmbientInterval(TvAppearance.AmbientInterval.NORMAL)
        TvAppearance.init(context)
        assertEquals(TvAppearance.AmbientInterval.NORMAL, TvAppearance.ambientInterval.value)
        rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) {
            CinemaTheme { FavouritesSaver() }
        } } }
        rule.onNodeWithTag("tv-ambient-style-CINEMA").assertExists()
        capture("16-ambient-cinema")
        rule.runOnIdle { TvAppearance.chooseAmbientStyle(TvAppearance.AmbientStyle.GALLERY) }
        rule.waitForIdle()
        rule.onNodeWithTag("tv-ambient-style-GALLERY").assertExists()
        rule.onNodeWithTag("tv-ambient-floating-art").assertExists()
        capture("17-ambient-gallery")
        rule.runOnIdle { TvAppearance.chooseAmbientStyle(TvAppearance.AmbientStyle.CLOCK) }
        rule.waitForIdle()
        rule.onNodeWithTag("tv-ambient-style-CLOCK").assertExists()
        rule.onNodeWithTag("tv-ambient-clock").assertExists()
        capture("18-ambient-clock")
        TvAppearance.init(context)
        assertEquals(TvAppearance.AmbientStyle.CLOCK, TvAppearance.ambientStyle.value)
    }

    @Test fun ambientGalleryMotion() {
        TvAppearance.chooseGlassQuality(TvAppearance.GlassQuality.AUTO)
        TvAppearance.chooseAmbientStyle(TvAppearance.AmbientStyle.GALLERY)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) {
                CinemaTheme { FavouritesSaver() }
            } } }
            rule.mainClock.advanceTimeBy(300)
            rule.onNodeWithTag("tv-ambient-floating-art").assertExists()
            repeat(10) { frame ->
                rule.mainClock.advanceTimeBy(160)
                capture("motion-ambient-%02d".format(frame))
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun ambientSettings() {
        rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) {
            CinemaTheme { AmbientPresetSettings() }
        } } }
        rule.onNodeWithTag("tv-ambient-settings").assertExists()
        rule.onNodeWithTag("tv-ambient-preset-GALLERY").assertExists()
        rule.onNodeWithTag("tv-ambient-interval-LONG").assertExists()
        capture("19-ambient-settings")
    }

    @Test fun title() {
        val nav = Nav().apply { picking = false; open(hero) }
        val data = TvTitleData(hero).apply { loading = false; similar = titles }
        rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) {
            CinemaTheme { PanoramaTitleContent(nav, hero, data) }
        } } }
        rule.onNodeWithTag("panorama-title").assertExists()
        rule.mainClock.advanceTimeBy(200)
        capture("02-title")
    }

    @Test fun settings() {
        val nav = Nav().apply { picking = false; tab = Tab.SETTINGS }
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("tv-style-GLASS").assertExists()
        rule.mainClock.advanceTimeBy(250)
        capture("03-settings")
    }

    private fun playerModel(): PlayerModel {
        val scope = MainScope().also { scopes.add(it) }
        val m = PlayerModel(context, scope, hero, PlayerRoute(hero, null))
        m.episodes = (1..16).map { Episode(7100 + it, "$it", if (it == 6) "Решающая битва" else null, it - 1) }
        m.index = 4
        m.players = listOf(
            Player(Team(1, "AniLibria", false), "Animelib", null, mapOf("1080p" to "fixture","720p" to "fixture"),
                listOf(Segment("opening",85.0,175.0),Segment("ending",1290.0,1380.0)),1,null),
            Player(Team(2,"Studio Band",false),"Kodik","//fixture",emptyMap(),emptyList(),2,null)
        )
        m.player = m.players[0]; m.quality = "1080p"; m.message = null; m.dur = 1420.0; m.playing = true; m.pos = 512.0
        return m
    }

    /** Existing local backdrop, not a loaded frame or stream. */
    @Composable private fun FakeVideo() = Cover("preview://still", Modifier.fillMaxSize())

    @Test fun playerControls() {
        val m = playerModel()
        rule.setContent { AnixTheme { Box(Modifier.fillMaxSize()) {
            FakeVideo()
            val play = remember { FocusRequester() }
            val skip = remember { FocusRequester() }
            Controls(m, play, skip, {}, {}, {}, {})
            LaunchedEffect(Unit) { delay(80); runCatching { play.requestFocus() } }
        } } }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("glass-player-focus-caption").assertExists()
        rule.onNodeWithTag("glass-player-progress-sheen").assertExists()
        capture("04-player-controls")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun playerConstructor() {
        val profile = Profiles.current.value?.id ?: "main"
        PlayerToolbarPreferences.reset(context, profile)
        try {
            rule.setContent { AnixTheme { Box(Modifier.fillMaxSize()) {
                FakeVideo()
                PlayerConstructorDialog(onClose = {})
            } } }
            rule.onNodeWithTag("glass-player-constructor").assertExists()
            rule.mainClock.advanceTimeBy(300)
            val dub = rule.onNodeWithTag("glass-player-constructor-dub")
            dub.performSemanticsAction(SemanticsActions.RequestFocus)
            dub.assertIsFocused()
            dub.performKeyInput { pressKey(Key.DirectionCenter) }
            rule.mainClock.advanceTimeBy(200)
            assertTrue(PlayerToolbarPreferences.read(context, profile).slots.first { it.action == GlassPlayerUtility.DUB }.visible.not())
            dub.performKeyInput { pressKey(Key.DirectionRight) }
            rule.mainClock.advanceTimeBy(200)
            assertTrue(PlayerToolbarPreferences.read(context, profile).slots.indexOfFirst { it.action == GlassPlayerUtility.DUB } > 1)
            capture("20-player-constructor", dialog = true)
        } finally {
            PlayerToolbarPreferences.reset(context, profile)
        }
    }

    @Test fun playerPause() {
        val m = playerModel(); m.playing = false; m.pos = 640.0
        rule.setContent { AnixTheme { Box(Modifier.fillMaxSize()) { FakeVideo(); PauseScreen(m) } } }
        rule.mainClock.advanceTimeBy(100)
        capture("05-player-pause")
    }

    @Test fun playerEpisodesResizeAndRestore() {
        val m = playerModel()
        val open = mutableStateOf(false)
        rule.setContent { AnixTheme { Box(Modifier.fillMaxSize()) {
            FakeVideo()
            val play = remember { FocusRequester() }
            val skip = remember { FocusRequester() }
            val episodes = remember { FocusRequester() }
            GlassPlayerChrome(m, controlsVisible = true, episodesOpen = open.value,
                playBtn = play, skipBtn = skip, episodesBtn = episodes,
                onAny = {}, onEpisodes = { open.value = true }, onPickEpisode = {},
                onCloseEpisodes = { open.value = false }, onDub = {}, onQuality = {})
            LaunchedEffect(Unit) { delay(80); runCatching { play.requestFocus() } }
        } } }
        rule.waitForIdle()
        fun timelineWidth() = rule.onNodeWithTag("glass-player-timeline").fetchSemanticsNode().boundsInRoot.width
        val initial = timelineWidth()
        fun scrimBounds() = rule.onNodeWithTag("glass-player-scrim").fetchSemanticsNode().boundsInRoot
        val initialScrim = scrimBounds()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle { open.value = true }
            repeat(14) { frame ->
                rule.mainClock.advanceTimeBy(32)
                capture("motion-open-%02d".format(frame))
            }
            rule.mainClock.advanceTimeBy(500)
            val narrowed = timelineWidth()
            assertTrue("Episode drawer should give itself space", narrowed < initial * .85f)
            assertEquals(initialScrim, scrimBounds())
            capture("06-player-episodes")
            rule.runOnIdle { open.value = false }
            repeat(14) { frame ->
                rule.mainClock.advanceTimeBy(32)
                capture("motion-close-%02d".format(frame))
            }
            rule.mainClock.advanceTimeBy(500)
            assertEquals("Closing drawer restores full timeline", initial, timelineWidth(), 2f)
            assertEquals(initialScrim, scrimBounds())
            capture("07-player-drawer-closed")
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }


    @OptIn(ExperimentalTestApi::class)
    @Test fun playerOptionsResizeAndRestore() {
        val m = playerModel()
        val option = mutableStateOf<GlassPlayerOptionDrawer?>(null)
        var picked = -1
        rule.setContent { AnixTheme { Box(Modifier.fillMaxSize()) {
            FakeVideo()
            val play = remember { FocusRequester() }
            val skip = remember { FocusRequester() }
            val episodes = remember { FocusRequester() }
            GlassPlayerChrome(m, controlsVisible = true, episodesOpen = false,
                playBtn = play, skipBtn = skip, episodesBtn = episodes,
                onAny = {}, onEpisodes = {}, onPickEpisode = {},
                onCloseEpisodes = {}, onDub = {}, onQuality = {},
                optionDrawer = option.value, onCloseOptions = { option.value = null })
        } } }
        rule.waitForIdle()
        fun timelineWidth() = rule.onNodeWithTag("glass-player-timeline").fetchSemanticsNode().boundsInRoot.width
        fun scrimBounds() = rule.onNodeWithTag("glass-player-scrim").fetchSemanticsNode().boundsInRoot
        val initial = timelineWidth()
        val scrim = scrimBounds()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle {
                option.value = GlassPlayerOptionDrawer("source", "Источник", listOf(Choice("AnimeLib", true), Choice("YummyAnime", false))) { picked = it; option.value = null }
            }
            repeat(14) { frame ->
                rule.mainClock.advanceTimeBy(32)
                capture("motion-options-open-%02d".format(frame))
            }
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithTag("glass-player-option-drawer").assertExists()
            assertTrue(timelineWidth() < initial * .85f)
            assertEquals(scrim, scrimBounds())
            capture("11-player-source")
            rule.onNodeWithTag("glass-player-option-0").assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.mainClock.advanceTimeBy(120); rule.waitForIdle()
            rule.onNodeWithTag("glass-player-option-1").assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            repeat(14) { frame ->
                rule.mainClock.advanceTimeBy(32)
                capture("motion-options-close-%02d".format(frame))
            }
            rule.mainClock.advanceTimeBy(500)
            assertEquals(1, picked)
            assertEquals(initial, timelineWidth(), 2f)
            assertEquals(scrim, scrimBounds())
            // The first loop draws each animation frame for screenshots. For the next
            // cycle let Compose's idling clock settle recomposition, focus and layout
            // together; batching manual time before the new drawer has drawn can
            // leave Robolectric measuring the previous closed frame.
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            rule.onNodeWithTag("glass-player-option-drawer").assertDoesNotExist()
            var pickedVoice = -1
            rule.runOnIdle {
                option.value = GlassPlayerOptionDrawer("voice", "Озвучка", listOf(Choice("AniLibria", true), Choice("Studio Band", false))) {
                    pickedVoice = it; option.value = null
                }
            }
            rule.waitForIdle()
            rule.onNodeWithTag("glass-player-option-drawer").assertExists()
            rule.onNodeWithText("Озвучка").assertExists()
            // The initial focus is intentionally delayed until the lazy list is laid out.
            rule.mainClock.advanceTimeBy(160)
            rule.waitForIdle()
            rule.onNodeWithTag("glass-player-option-0").assertIsFocused()
            assertTrue("Second drawer must narrow timeline", timelineWidth() < initial * .85f)
            assertEquals(scrim, scrimBounds())
            capture("12-player-voice")
            rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.waitForIdle()
            rule.onNodeWithTag("glass-player-option-1").assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitForIdle()
            assertEquals("Second picker uses its own live callback", 1, pickedVoice)
            assertEquals("Source callback unchanged", 1, picked)
            rule.onNodeWithTag("glass-player-option-drawer").assertDoesNotExist()
            assertEquals(initial, timelineWidth(), 2f)
            assertEquals(scrim, scrimBounds())
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun catalog() {
        val nav = Nav().apply { picking = false; tab = Tab.CATALOG }
        CatalogState.items.clear(); CatalogState.items.addAll(titles)
        CatalogState.page = 1; CatalogState.more = false
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("panorama-catalog").assertExists()
        capture("08-catalog")
    }

    @Test fun library() {
        titles.take(5).forEachIndexed { i,t ->
            Store.setBookmark(t, Bookmark.PLANNED)
            Store.updateProgress(t,Episode(1000+i,"${i+3}",null,i),Team(1,"AniLibria",false),300.0+i*150,1420.0)
        }
        val nav = Nav().apply { picking = false; tab = Tab.LIBRARY }
        rule.setContent { AnixTheme { App(nav) } }
        rule.mainClock.advanceTimeBy(200)
        capture("09-library")
    }

    @Test fun search() {
        val nav = Nav().apply { picking = false; tab = Tab.SEARCH }
        Store.recentSearches = listOf("Клинок, рассекающий демонов", "Магическая битва", "Фрирен")
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("panorama-search").assertExists()
        capture("10-search")
    }
}
