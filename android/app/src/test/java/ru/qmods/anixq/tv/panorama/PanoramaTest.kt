package ru.qmods.anixq.tv.panorama

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.YummyAnime
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.panorama.*
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class PanoramaTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val fixture by lazy { JSONObject(javaClass.getResourceAsStream("/panorama/titles.json")!!.reader().readText()).getJSONArray("response") }
    private val titles by lazy { (0 until fixture.length()).mapNotNull { YummyAnime.parseTitle(fixture.getJSONObject(it)) } }
    @Before fun setup() {
        context.getSharedPreferences("tv.appearance",0).edit().clear().commit()
        TvAppearance.init(context)
        Store.init(context,"panorama-test")
        Store.bookmarks.clear(); Store.history.clear(); Store.navSounds = false; Store.hoverPreview = false
        Focus.barActive = false
        listOf("aperture:home","panorama:home","panorama:library","panorama:catalog","panorama:search","settings").forEach(Focus::reset)
        val painters = titles.associate { t ->
            val bitmap = javaClass.getResourceAsStream("/panorama/poster-${-t.id}.jpg")!!.use(BitmapFactory::decodeStream)
            t.poster to BitmapPainter(bitmap.asImageBitmap())
        }
        CoverOverride.load = { painters[it] }
    }
    @After fun clean() { TvAppearance.select(TvAppearance.Mode.CLASSIC); CoverOverride.load = null; Focus.barActive = false }
    private fun settleInitialFocus() {
        rule.waitUntil(3000) { rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(200)
        rule.waitForIdle()
    }
    private fun capture(name: String) = rule.runOnIdle {
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val path = File("build/reports/panorama/$name.png").apply { parentFile?.mkdirs() }
        path.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun interfaceChoicePersistsOnTheDeviceAndDoesNotChangeTheLibrary() {
        assertEquals(TvAppearance.Mode.CLASSIC, TvAppearance.mode.value)
        Store.setBookmark(titles[0],Bookmark.PLANNED)
        TvAppearance.select(TvAppearance.Mode.PANORAMA); TvAppearance.chooseMotion(TvAppearance.Motion.OFF)
        TvAppearance.init(context)
        assertEquals(TvAppearance.Mode.PANORAMA,TvAppearance.mode.value)
        assertEquals(TvAppearance.Motion.OFF,TvAppearance.motion.value)
        assertEquals(Bookmark.PLANNED,Store.bookmark(titles[0].slug))
        TvAppearance.select(TvAppearance.Mode.CLASSIC)
        assertEquals(Bookmark.PLANNED,Store.bookmark(titles[0].slug))
    }
    @Test fun crystalSelectionAndQualityPersistWithoutChangingOtherDeviceData() {
        Store.setBookmark(titles[0], Bookmark.PLANNED)
        TvAppearance.select(TvAppearance.Mode.GLASS)
        TvAppearance.chooseGlassQuality(TvAppearance.GlassQuality.ECONOMY)
        TvAppearance.init(context)
        assertEquals(TvAppearance.Mode.GLASS, TvAppearance.mode.value)
        assertEquals(TvAppearance.GlassQuality.ECONOMY, TvAppearance.glassQuality.value)
        assertEquals(Bookmark.PLANNED, Store.bookmark(titles[0].slug))
        TvAppearance.select(TvAppearance.Mode.NEON)
        assertEquals(TvAppearance.GlassQuality.ECONOMY, TvAppearance.glassQuality.value)
    }

    @Test fun apertureUsesTopNavigationAndTheFourModeSettingsControl() {
        val nav = Nav().apply { picking = false; tab = Tab.SETTINGS }
        rule.setContent { AnixTheme { App(nav) } }
        settleInitialFocus()
        TvAppearance.Mode.entries.forEach { rule.onNodeWithTag("tv-style-${it.name}").assertExists() }
        rule.onNodeWithTag("tv-style-GLASS").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("tv-style-GLASS").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle {
            assertEquals(TvAppearance.Mode.GLASS, TvAppearance.mode.value)
            assertEquals(Tab.SETTINGS, nav.tab)
        }
        // Changing the whole shell schedules the selected style's initial focus restoration.
        // Wait until it has completed before moving the remote to the quality card.
        rule.waitUntil(3000) { runCatching { rule.onNodeWithTag("tv-style-GLASS").assertIsFocused() }.isSuccess }
        val economy = rule.onNodeWithTag("tv-glass-quality-ECONOMY")
        economy.performSemanticsAction(SemanticsActions.RequestFocus)
        economy.assertIsFocused()
        economy.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(TvAppearance.GlassQuality.ECONOMY, TvAppearance.glassQuality.value) }
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("aperture-shell").assertExists()
        rule.onNodeWithTag("panorama-shell").assertDoesNotExist()
        rule.onNodeWithTag("aperture-nav-SETTINGS").assertIsFocused()
        rule.onNodeWithTag("aperture-nav-SETTINGS").performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("aperture-nav-SETTINGS").assertIsNotFocused()
        capture("crystal-settings")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("aperture-nav-SETTINGS").assertIsFocused()
        rule.onNodeWithTag("aperture-nav-SETTINGS").performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(Tab.SCHEDULE, nav.tab) }
        rule.onNodeWithTag("aperture-nav-SCHEDULE").assertIsFocused()
    }

    @Test fun bothInterfacesCanBeSelectedUsingTheRealSettingsControl() {
        val nav = Nav().apply { picking = false; tab = Tab.SETTINGS }
        rule.setContent { AnixTheme { App(nav) } }
        settleInitialFocus()
        rule.onNodeWithTag("tv-style-PANORAMA").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("tv-style-PANORAMA").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(TvAppearance.Mode.PANORAMA,TvAppearance.mode.value); assertEquals(Tab.SETTINGS,nav.tab) }
        rule.waitUntil(3000) { runCatching { rule.onNodeWithTag("tv-style-PANORAMA").assertIsFocused() }.isSuccess }
        rule.onNodeWithTag("tv-panorama-motion").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("tv-panorama-motion").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(TvAppearance.Motion.FULL,TvAppearance.motion.value) }
        rule.onNodeWithTag("tv-panorama-motion").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(TvAppearance.Motion.OFF,TvAppearance.motion.value) }
        rule.onNodeWithTag("tv-style-CLASSIC").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("tv-style-CLASSIC").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(TvAppearance.Mode.CLASSIC,TvAppearance.mode.value) }
    }
    @Test fun railDpadEntersContentAndBackReturnsToTheSelectedSection() {
        TvAppearance.select(TvAppearance.Mode.PANORAMA)
        val nav = Nav().apply { picking = false; tab = Tab.LIBRARY }
        rule.setContent { AnixTheme { App(nav) } }
        rule.onNodeWithTag("panorama-nav-LIBRARY").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("panorama-nav-LIBRARY").performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithTag("panorama-nav-LIBRARY").assertIsNotFocused()
        rule.runOnIdle { assertEquals(Tab.LIBRARY,nav.tab); rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("panorama-nav-LIBRARY").assertIsFocused()
        rule.onNodeWithTag("panorama-nav-LIBRARY").performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionDown); pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(Tab.SETTINGS,nav.tab) }
        rule.onNodeWithTag("panorama-nav-SETTINGS").performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithTag("tv-interface-settings").assertExists()
        capture("settings")
    }
    @Test fun alternateLibraryUsesExistingBookmarksAndOpensTheSameTitleRoute() {
        TvAppearance.select(TvAppearance.Mode.PANORAMA)
        titles.forEach { Store.setBookmark(it,Bookmark.PLANNED) }
        val nav = Nav().apply { picking = false; tab = Tab.LIBRARY }
        rule.setContent { AnixTheme { App(nav) } }
        settleInitialFocus()
        rule.onAllNodesWithText("Запланировано", substring = true).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onAllNodesWithText("Запланировано", substring = true).onFirst().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithTag("panorama-title-${titles.first().id}").assertExists()
        capture("library")
        // Verify routing with the production card without launching a decoder or using a server session.
        rule.onNodeWithTag("panorama-title-${titles.first().id}").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("panorama-title-${titles.first().id}").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(titles.first().id,(nav.stack.last() as TitleRoute).title.id) }
    }
    @Test fun heroAndPostersRenderAtTvSizeWithRealCatalogueFixtures() {
        TvAppearance.select(TvAppearance.Mode.PANORAMA)
        val raw = JSONObject(javaClass.getResourceAsStream("/panorama/anilib-title.json")!!.reader().readText()).getJSONObject("data")
        val hero = Title.fromApi(raw)!!
        val background = raw.getJSONObject("background").getString("url")
        val original = CoverOverride.load
        val posterPainter = BitmapPainter(javaClass.getResourceAsStream("/panorama/cinema-poster.jpg")!!.use(BitmapFactory::decodeStream).asImageBitmap())
        val backgroundPainter = BitmapPainter(javaClass.getResourceAsStream("/panorama/cinema-backdrop.jpg")!!.use(BitmapFactory::decodeStream).asImageBitmap())
        CoverOverride.load = { if(it == background) backgroundPainter else if(it == hero.poster) posterPainter else original?.invoke(it) }
        TitleCache.detail[hero.slug] = Detail(hero,"Танджиро отправляется в опасное путешествие, чтобы спасти сестру и найти ответы после нападения демонов.",background,listOf("Приключения","Фэнтези"))
        val nav = Nav()
        rule.setContent { AnixTheme { CinemaTheme { Column(Modifier.fillMaxSize().background(P.bg).padding(start = 84.dp)) {
            PanoramaHero(hero,nav,"panorama:hero-test",hasMore = true)
            CinemaRow("На одном дыхании",titles,"panorama:hero-test",nav)
        } } } }
        rule.onNodeWithTag("panorama-hero-primary").assertExists()
        capture("hero")
        rule.onNodeWithTag("panorama-hero-primary").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(hero.id,(nav.stack.last() as TitleRoute).title.id) }
    }
    @Test fun heldContinueCardCanBeRemovedWithoutResettingPlaybackPosition() {
        val title = Title(7351, "7351--continue-menu", rusName = "Проверка продолжения")
        val episode = Episode(102, "2", null, 1)
        Store.updateProgress(title, episode, Team(3, "Voice", false), 143.0, 1250.0)
        val nav = Nav()
        var resumed = false
        rule.setContent { AnixTheme {
            val showMenu = rememberContinueMenu(nav)
            val version by Store.version.collectAsState()
            val entry = remember(version) { Store.lastEntry(title.id) }
            entry?.let { ContinueCard(it, onClick = { resumed = true },
                onLongClick = { showMenu(it) }, modifier = Modifier.testTag("continue-menu-card")) }
        } }
        val card = rule.onNodeWithTag("continue-menu-card")
        card.performSemanticsAction(SemanticsActions.OnLongClick)
        rule.onNodeWithText("Открыть страницу тайтла").assertExists()
        rule.onNodeWithText("Отмена").performClick()
        card.assertExists()
        card.performSemanticsAction(SemanticsActions.OnLongClick)
        val remove = rule.onNodeWithText("Убрать из «Продолжить просмотр»")
        remove.performSemanticsAction(SemanticsActions.RequestFocus)
        remove.assertIsFocused()
        remove.performKeyInput { pressKey(Key.DirectionCenter) }
        card.assertDoesNotExist()
        rule.runOnIdle {
            assertFalse(resumed)
            assertTrue(nav.stack.isEmpty())
            assertNull(Store.lastEntry(title.id))
            assertEquals(143.0, Store.resumeEpisode(title, episode)!!, 0.01)
            assertTrue(Store.hiddenHistory.containsKey(title.id))
        }
    }

    @Test fun selectedVoiceFarDownTheListReceivesFocusWhenTheDialogOpens() {
        rule.setContent { AnixTheme { CinemaTheme {
            ChoiceDialog("Озвучка", List(30) { Choice("Студия $it", it == 24) }, {}, {})
        } } }
        rule.waitUntil(3000) { runCatching { rule.onNodeWithText("Студия 24").assertIsFocused() }.isSuccess }
    }
    @Test fun longSynopsisScrollsWithTheRemoteAndCanReturnToTheStart() {
        Focus.reset("panorama:synopsis")
        rule.setContent { AnixTheme { CinemaTheme { Column(Modifier.width(650.dp)) {
            SynopsisBody(("Длинное описание истории. ".repeat(15) + "\n\n").repeat(20))
            PButton("Закрыть") {}
        } } } }
        rule.waitUntil(3000) { runCatching { rule.onNodeWithTag("panorama-synopsis").assertIsFocused() }.isSuccess }
        fun offset() = rule.onNodeWithTag("panorama-synopsis").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
        assertEquals(0f, offset(), .1f)
        rule.onNodeWithTag("panorama-synopsis").performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitUntil(3000) { offset() > 0f }
        rule.waitForIdle()
        rule.onNodeWithTag("panorama-synopsis").performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitUntil(3000) { offset() <= .1f }
    }

    @Test fun loadingTheFirstSceneKeepsFocusOnTheHeroAction() {
        Focus.reset("panorama:loading-test")
        val title = titles[1]
        TitleCache.detail[title.slug] = Detail(title,fixture.getJSONObject(1).getString("description"),null,emptyList())
        val target = mutableStateOf<Title?>(null)
        val nav = Nav()
        rule.setContent { AnixTheme { CinemaTheme { Box(Modifier.fillMaxSize().background(P.bg)) {
            Box(Modifier.padding(start=84.dp)) { PanoramaHero(target.value,nav,"panorama:loading-test") }
            PButton("Навигация",modifier=Modifier.width(84.dp).testTag("fallback-rail")) {}
        } } } }
        rule.runOnIdle { target.value = title }
        rule.waitUntil(3000) { runCatching { rule.onNodeWithTag("panorama-hero-primary").assertIsFocused() }.isSuccess }
        rule.onNodeWithTag("fallback-rail").assertIsNotFocused()
    }

    @Test fun changingTheSceneReplacesItsDescriptionWithTheMatchingTitle() {
        val first = titles[0]
        val second = titles[1]
        val one = fixture.getJSONObject(0).getString("description").replace("\n", " ").trim()
        val two = fixture.getJSONObject(1).getString("description").replace("\n", " ").trim()
        TitleCache.detail[first.slug] = Detail(first, one, null, emptyList())
        TitleCache.detail[second.slug] = Detail(second, two, null, emptyList())
        val target = mutableStateOf(first)
        rule.setContent { AnixTheme { CinemaTheme { PanoramaHero(target.value, Nav(), "panorama:scene-test") } } }
        rule.waitUntil(3000) { rule.onAllNodesWithText(one).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { target.value = second }
        rule.waitUntil(3000) { rule.onAllNodesWithText(two).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(one).assertDoesNotExist()
    }


    @Test fun apertureHomeKeepsEditorialAndActionsVisibleWhileBrowsingShelves() {
        TvAppearance.select(TvAppearance.Mode.GLASS)
        TvAppearance.chooseGlassQuality(TvAppearance.GlassQuality.ECONOMY)
        TvAppearance.chooseMotion(TvAppearance.Motion.OFF)
        val title = titles[0].copy(rusName = "Очень длинное название истории, которое занимает две строки даже на большом экране")
        val scene = ApertureScene(title, Detail(title, "Описание истории. ".repeat(20), null, emptyList()))
        rule.setContent { AnixTheme { CompositionLocalProvider(LocalCrystal provides true) { CinemaTheme {
            Box(Modifier.fillMaxSize().padding(top = 76.dp)) {
                ApertureHomeLayout(
                    hero = { primary -> ApertureHero(scene, Nav(), primary, hasMore = true, onNext = {}) },
                    shelves = { layout -> LazyColumn(layout.testTag("aperture-test-shelves")) {
                        items(8) { i -> PButton("Полка $i", modifier = Modifier.height(110.dp).testTag("aperture-test-row-$i")) {} }
                    } }
                )
            }
        } } } }
        settleInitialFocus()
        val primary = rule.onNodeWithTag("aperture-hero-primary")
        primary.assertIsFocused()
        primary.assertHeightIsAtLeast(40.dp)
        rule.onNodeWithText("Смотреть").assertIsDisplayed()
        primary.performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("aperture-test-row-0").assertIsFocused()
        rule.onNodeWithTag("aperture-test-shelves").performScrollToIndex(4)
        rule.onNodeWithTag("aperture-test-row-4").assertIsDisplayed()
        primary.assertIsDisplayed()
        primary.assertHeightIsAtLeast(40.dp)
        rule.onNodeWithText(title.title).assertIsDisplayed()
        rule.onNodeWithText("Смотреть").assertIsDisplayed()
        rule.onNodeWithTag("aperture-test-shelves").performScrollToIndex(0)
        rule.onNodeWithTag("aperture-test-row-0").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("aperture-test-row-0").assertIsFocused()
        rule.onNodeWithTag("aperture-test-row-0").performKeyInput { pressKey(Key.DirectionUp) }
        primary.assertIsFocused()
    }
}
