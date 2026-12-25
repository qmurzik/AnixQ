package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.qmods.anixq.mobile.ui.cinema.LiquidNavigation
import ru.qmods.anixq.tv.data.Title

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CinemaInterfaceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun cinemaTabsKeepTheMinimizedPlayerAcrossBothEditions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nav = Nav()
        val route = PlayerRoute(Title(1, "title"), episodeId = 4, startAt = 75.0)
        rule.runOnIdle {
            Looks.init(context)
            Looks.chooseDesign(Looks.Design.ORBIT)
        }
        rule.setContent { LiquidNavigation(nav) }
        rule.runOnIdle { nav.play(route); nav.minimizePlayer() }
        rule.onNodeWithText("Обзор").performClick().assertIsSelected()
        rule.onNodeWithText("Новости").performClick().assertIsSelected()
        rule.onNodeWithText("Полка").performClick().assertIsSelected()
        rule.runOnIdle {
            assertEquals(Tab.LIBRARY, nav.tab)
            nav.openSearch()
            assertEquals(Tab.SEARCH, nav.tab)
            assertTrue(nav.focusSearch)
            nav.closeSearch()
            assertSame(route, nav.playerRoute)
            Looks.chooseDesign(Looks.Design.LUMEN)
        }
        rule.onNodeWithText("Афиша").performClick().assertIsSelected()
        rule.onNodeWithText("Эфир").performClick().assertIsSelected()
        rule.runOnIdle {
            assertEquals(Tab.HOME, nav.tab)
            assertSame(route, nav.playerRoute)
            Looks.chooseDesign(Looks.Design.ORBIT)
        }
    }

    @Test fun designAndPlayerAreIndependentAndSurviveReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        rule.runOnIdle {
            Looks.init(context)
            Looks.chooseDesign(Looks.Design.LUMEN)
            Looks.choosePlayerStyle(Looks.PlayerStyle.ORBIT)
            Looks.choosePlayerLeftHanded(true)
            Looks.init(context)
            assertEquals(Looks.Design.LUMEN, Looks.design)
            assertEquals(Looks.PlayerStyle.ORBIT, Looks.playerStyle)
            assertTrue(Looks.playerLeftHanded)
            Looks.chooseDesign(Looks.Design.ORBIT)
            Looks.choosePlayerStyle(Looks.PlayerStyle.LUMEN)
            Looks.init(context)
            assertEquals(Looks.Design.ORBIT, Looks.design)
            assertEquals(Looks.PlayerStyle.LUMEN, Looks.playerStyle)
            Looks.choosePlayerStyle(Looks.PlayerStyle.ORBIT)
            Looks.choosePlayerLeftHanded(false)
        }
    }

    @Test fun liquidMigrationPreservesSubsequentClassicSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("looks", Context.MODE_PRIVATE)
        try {
            rule.runOnIdle {
                prefs.edit().putString("interface", Looks.Interface.CLASSIC.name)
                    .remove("liquid_v2_seen").commit()
                Looks.init(context)
                assertEquals(Looks.Interface.CINEMA, Looks.interfaceMode)
                assertEquals("Liquid Glass", Looks.interfaceMode.title)
                assertTrue(prefs.getBoolean("liquid_v2_seen", false))

                Looks.setInterface(Looks.Interface.CLASSIC)
                Looks.init(context)
                assertEquals(Looks.Interface.CLASSIC, Looks.interfaceMode)
                Looks.setInterface(Looks.Interface.CINEMA)
                Looks.init(context)
                assertEquals(Looks.Interface.CINEMA, Looks.interfaceMode)
            }
        } finally {
            rule.runOnIdle {
                prefs.edit().remove("interface").remove("liquid_v2_seen").commit()
                Looks.init(context)
            }
        }
    }
}
