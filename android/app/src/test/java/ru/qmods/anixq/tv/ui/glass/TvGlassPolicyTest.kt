package ru.qmods.anixq.tv.ui.glass

import org.junit.Assert.assertEquals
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
}
