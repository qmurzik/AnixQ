package ru.qmods.anixq.tv.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvGlassPolicyTest {
    @Test fun oldDevicesStayStatic() {
        for (api in 23..30) {
            assertEquals(TvOpticalTier.STATIC, tvOpticalTier(api, false, false, false, false))
        }
    }

    @Test fun modernDevicesUseSupportedEffect() {
        for (api in 31..32) {
            assertEquals(TvOpticalTier.BLUR, tvOpticalTier(api, false, false, false, false))
        }
        for (api in 33..37) {
            assertEquals(TvOpticalTier.LENS, tvOpticalTier(api, false, false, false, false))
        }
    }

    @Test fun economyWeakPowerSaveAndThermalLimitsOverrideOpticalCapability() {
        for (api in 31..37) {
            assertEquals(TvOpticalTier.STATIC, tvOpticalTier(api, true, false, false, false))
            assertEquals(TvOpticalTier.STATIC, tvOpticalTier(api, false, true, false, false))
            assertEquals(TvOpticalTier.STATIC, tvOpticalTier(api, false, false, true, false))
            assertEquals(TvOpticalTier.STATIC, tvOpticalTier(api, false, false, false, true))
        }
    }

    @Test fun clearFallbackDoesNotPaintOpaqueButtonsButPreservesStrongDrawers() {
        for (strong in listOf(false, true)) {
            val standard = tvGlassFallbackOpacity(false, strong)
            val clear = tvGlassFallbackOpacity(true, strong)
            assertTrue(clear.edge < clear.center)
            assertTrue(clear.center < standard.center)
        }
        val pane = tvGlassFallbackOpacity(true, false)
        val drawer = tvGlassFallbackOpacity(true, true)
        assertTrue(pane.center <= .25f)
        assertTrue(pane.edge <= .12f)
        assertEquals(.74f, drawer.center)
        assertEquals(.38f, drawer.edge)
    }

    @Test fun readableControlsUseNarrowContrastScrimOnUnknownVideo() {
        val standard = tvGlassFallbackOpacity(true, false)
        val readable = tvGlassFallbackOpacity(true, false, readable = true)
        assertEquals(standard.edge, readable.edge)
        assertTrue(readable.center >= .60f)
        assertTrue(readable.center > standard.center)
        assertEquals(tvGlassFallbackOpacity(true, true), tvGlassFallbackOpacity(true, true, readable = true))
    }

    @Test fun realAdaptiveLensNeedsLessTintThanBlurOnly() {
        for (strong in listOf(false, true)) {
            for (readable in listOf(false, true)) {
                val adaptive = tvGlassVeilOpacity(true, strong, true, readable)
                val blur = tvGlassVeilOpacity(true, strong, false, readable)
                assertTrue(adaptive.edge < adaptive.center)
                assertTrue(adaptive.center < blur.center)
            }
        }
        assertTrue(tvGlassVeilOpacity(true, false, true).center <= .12f)
        assertTrue(tvGlassVeilOpacity(true, false, false).center <= .25f)
        assertTrue(tvGlassVeilOpacity(true, false, false, readable = true).center >= .60f)
        assertEquals(.74f, tvGlassVeilOpacity(true, true, false).center)
    }
}
