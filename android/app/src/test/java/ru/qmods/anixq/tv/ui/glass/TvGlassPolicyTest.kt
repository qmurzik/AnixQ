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

    @Test fun clearFallbackLeavesTransparentEdgesButProtectsReadingZone() {
        for (strong in listOf(false, true)) {
            val standard = tvGlassFallbackOpacity(false, strong)
            val clear = tvGlassFallbackOpacity(true, strong)
            assertTrue(clear.edge < clear.center)
            assertTrue(clear.center < standard.center)
            assertTrue(clear.center >= .60f)
        }
        assertTrue(tvGlassFallbackOpacity(true, true).center > tvGlassFallbackOpacity(true, false).center)
    }

    @Test fun realAdaptiveLensNeedsLessTintThanBlurOnly() {
        for (strong in listOf(false, true)) {
            val adaptive = tvGlassVeilOpacity(true, strong, true)
            val blur = tvGlassVeilOpacity(true, strong, false)
            assertTrue(adaptive.edge < adaptive.center)
            assertTrue(adaptive.center < blur.center)
            assertTrue(blur.center >= .60f)
        }
        assertTrue(tvGlassVeilOpacity(true, true, true).center > tvGlassVeilOpacity(true, false, true).center)
    }
}
