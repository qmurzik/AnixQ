package ru.qmods.anixq.tv.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.qmods.anixq.tv.RemoteConfirmPress
import ru.qmods.anixq.tv.PlayerBackPress
import ru.qmods.anixq.tv.ui.Choice
import ru.qmods.anixq.tv.ui.GlassPlayerUtility
import ru.qmods.anixq.tv.ui.glassPlayerPanelWidth
import ru.qmods.anixq.tv.ui.glassPlayerInitialChoice
import ru.qmods.anixq.tv.ui.glassPlayerLayout
import ru.qmods.anixq.tv.ui.glassPlayerUtilities
import ru.qmods.anixq.tv.ui.glassPlayerRailWidth
import ru.qmods.anixq.tv.ui.glassPlayerMotionDuration
import ru.qmods.anixq.tv.ui.TvAppearance
import ru.qmods.anixq.tv.ui.PlayerToolbarLayout

class GlassPlayerLayoutTest {
    @Test fun continueLongPressConsumesOnlyItsOwnRepeatsAndRelease() {
        val press = RemoteConfirmPress()
        // Original card gets the first down; the long-click opens a new title screen.
        assertFalse(press.dispatch(1, 23, 100L, true, 0))
        press.markLongClick()
        assertTrue(press.dispatch(1, 23, 100L, true, 1))
        assertTrue(press.dispatch(1, 23, 100L, true, 2))
        assertTrue(press.dispatch(1, 23, 100L, false, 0))
        // Next deliberate OK press on the title must reach its normal handler.
        assertFalse(press.dispatch(1, 23, 101L, true, 0))
        assertFalse(press.dispatch(1, 23, 101L, false, 0))
    }

    @Test fun continueLongPressDoesNotSuppressAnUnrelatedConfirmKey() {
        val press = RemoteConfirmPress()
        press.markLongClick() // touch/accessibility action without a held remote
        assertFalse(press.dispatch(1, 23, 100L, true, 0))
        press.markLongClick()
        assertFalse(press.dispatch(2, 23, 100L, true, 0))
        assertFalse(press.dispatch(2, 23, 100L, false, 0))
        assertFalse(press.dispatch(1, 66, 100L, true, 0))
        assertFalse(press.dispatch(1, 66, 100L, false, 0))
        assertTrue(press.dispatch(1, 23, 100L, false, 0))
    }

    @Test fun remoteBackConsumesOneWholePressBeforeFocusCanChange() {
        val press = PlayerBackPress()
        var stage = 2
        val close = { if (stage == 0) false else { stage--; true } }
        assertTrue(press.dispatch(100L, true, 0, close))
        assertEquals(1, stage)
        assertTrue(press.dispatch(100L, true, 1, close))
        assertTrue(press.dispatch(100L, false, 0, close))
        assertEquals(1, stage)
        assertTrue(press.dispatch(200L, true, 0, close))
        assertTrue(press.dispatch(200L, false, 0, close))
        assertEquals(0, stage)
        assertFalse(press.dispatch(300L, true, 0, close))
        assertFalse(press.dispatch(300L, false, 0, close))
    }

    @Test fun essentialsRemainReachableWhenOptionalControlsAreAbsent() {
        assertEquals(listOf(GlassPlayerUtility.EPISODES, GlassPlayerUtility.QUALITY, GlassPlayerUtility.MORE),
            glassPlayerUtilities(false, false, false, false, false))
    }

    @Test fun noneOfExistingActionsAreLostWhenAllAreAvailable() {
        val controls = glassPlayerUtilities(true, true, true, true, true)
        assertEquals(PlayerToolbarLayout.defaults().visibleActions(GlassPlayerUtility.entries.toSet()), controls)
        assertEquals(controls.size, controls.distinct().size)
        assertEquals(GlassPlayerUtility.EPISODES, controls.first())
        assertTrue(controls.indexOf(GlassPlayerUtility.MORE) < controls.indexOf(GlassPlayerUtility.SOURCE))
    }

    @Test fun edgeMarginsScaleAndCompactLayoutHidesOnlyRedundantStatus() {
        assertEquals(48f, glassPlayerLayout(960f).sideInset, .01f)
        assertEquals(64f, glassPlayerLayout(1920f).sideInset, .01f)
        assertEquals(18f, glassPlayerLayout(320f).sideInset, .01f)
        assertTrue(glassPlayerLayout(960f).showTransportStatus)
        assertFalse(glassPlayerLayout(600f).showTransportStatus)
        assertEquals(glassPlayerUtilities(true, true, true, true, true).size, 8)
    }

    @Test fun panelAndRailShareOneContinuouslyChangingWidth() {
        for (width in listOf(600f, 960f, 1200f, 1920f)) {
            val panel = glassPlayerLayout(width).drawerWidth
            assertTrue(panel > 0f)
            assertTrue(panel <= width * .48f)
            val opening = (0..20).map { glassPlayerRailWidth(width, panel * it / 20) }
            val closing = (20 downTo 0).map { glassPlayerRailWidth(width, panel * it / 20) }
            assertEquals(width, opening.first(), .01f)
            assertEquals(width - panel, opening.last(), .01f)
            assertTrue(opening.zipWithNext().all { (before, after) -> after < before })
            assertEquals(opening.reversed(), closing)
            assertEquals(width, closing.last(), .01f)
        }
    }

    @Test fun motionPolicyAndWeakDeviceCanDisableTheAnimation() {
        assertTrue(glassPlayerMotionDuration(TvAppearance.Motion.AUTO, false) > 0)
        assertTrue(glassPlayerMotionDuration(TvAppearance.Motion.FULL, false) > 0)
        assertEquals(0, glassPlayerMotionDuration(TvAppearance.Motion.OFF, false))
        assertEquals(0, glassPlayerMotionDuration(TvAppearance.Motion.AUTO, true))
        assertEquals(0, glassPlayerMotionDuration(TvAppearance.Motion.FULL, true))
    }

    @Test fun everyPickerReservesTheSameWidthAndSwitchingDoesNotMoveTheRail() {
        for (width in listOf(600f, 960f, 1200f, 1920f)) {
            val closed = glassPlayerPanelWidth(width, null)
            assertEquals(0f, closed, .01f)
            val keys = listOf("episodes", "source", "balancer", "dub", "quality", "more", "speed", "sleep", "sound", "color", "upscale")
            val widths = keys.map { glassPlayerPanelWidth(width, it) }
            assertEquals(1, widths.distinct().size)
            val openRail = width - widths.first()
            assertTrue(openRail > 0f)
            for (panel in widths) assertEquals(openRail, glassPlayerRailWidth(width, panel), .01f)
            assertEquals(width, glassPlayerRailWidth(width, closed), .01f)
        }
    }

    @Test fun pickerInitialFocusUsesCurrentChoiceWithoutChangingItsSelection() {
        val choices = listOf(Choice("AnimeLib"), Choice("YummyAnime", selected = true), Choice("AniLibria"))
        assertEquals(1, glassPlayerInitialChoice(choices))
        assertEquals(listOf(false, true, false), choices.map { it.selected })
        assertEquals(0, glassPlayerInitialChoice(listOf(Choice("Скорость"), Choice("Таймер"))))
        assertEquals(-1, glassPlayerInitialChoice(emptyList()))
    }
}
