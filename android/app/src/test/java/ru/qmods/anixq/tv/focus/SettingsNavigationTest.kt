package ru.qmods.anixq.tv.focus

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.ui.*

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class SettingsNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setup() {
        context.getSharedPreferences("tv.appearance", 0).edit().clear().commit()
        TvAppearance.init(context)
        Store.init(context, "settings-navigation-test")
        Store.navSounds = false
        Focus.barActive = false
        Focus.reset("settings")
        TvAppearance.select(TvAppearance.Mode.GLASS)
        TvAppearance.chooseMotion(TvAppearance.Motion.OFF)
        TvAppearance.chooseGlassQuality(TvAppearance.GlassQuality.ECONOMY)
    }

    @After fun clean() {
        TvAppearance.select(TvAppearance.Mode.CLASSIC)
        Focus.barActive = false
    }

    private fun openSettings() {
        val nav = Nav().apply { picking = false; tab = Tab.SETTINGS }
        rule.setContent { AnixTheme { App(nav) } }
        rule.waitUntil(3000) { rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    @Test fun consecutiveSettingsButtonsHaveAVisibleGap() {
        openSettings()
        rule.onNodeWithTag("tv-settings-list").performScrollToIndex(3)
        val auth = rule.onNodeWithTag("tv-settings-yummy-auth").fetchSemanticsNode().boundsInRoot
        val advanced = rule.onNodeWithTag("tv-settings-yummy-advanced").fetchSemanticsNode().boundsInRoot
        assertTrue("Consecutive settings actions must have separation", advanced.top - auth.bottom > 0f)
    }

    @Test fun dpadCanReachTheRemoteGuideAndSettingsFooter() {
        openSettings()
        rule.onNodeWithTag("tv-settings-list").performScrollToIndex(10)
        rule.onNodeWithTag("tv-settings-help-0").performSemanticsAction(SemanticsActions.RequestFocus)
        for (index in 0..5) {
            val row = rule.onNodeWithTag("tv-settings-help-$index")
            row.assertIsFocused()
            row.performKeyInput { pressKey(Key.DirectionDown) }
        }
        val footer = rule.onNodeWithTag("tv-settings-bottom")
        footer.assertIsFocused().assertIsDisplayed()
        footer.performKeyInput { pressKey(Key.DirectionUp) }
        rule.onNodeWithTag("tv-settings-help-5").assertIsFocused()
    }
}
