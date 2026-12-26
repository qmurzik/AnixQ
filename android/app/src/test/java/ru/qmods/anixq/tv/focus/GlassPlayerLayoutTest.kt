package ru.qmods.anixq.tv.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.qmods.anixq.tv.ui.GlassPlayerUtility
import ru.qmods.anixq.tv.ui.glassPlayerLayout
import ru.qmods.anixq.tv.ui.glassPlayerUtilities

class GlassPlayerLayoutTest {
    @Test fun essentialsRemainReachableWhenOptionalControlsAreAbsent() {
        assertEquals(listOf(GlassPlayerUtility.EPISODES, GlassPlayerUtility.QUALITY, GlassPlayerUtility.MORE),
            glassPlayerUtilities(false, false, false, false, false))
    }

    @Test fun noneOfExistingActionsAreLostWhenAllAreAvailable() {
        val controls = glassPlayerUtilities(true, true, true, true, true)
        assertEquals(GlassPlayerUtility.entries.toSet(), controls.toSet())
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
}
