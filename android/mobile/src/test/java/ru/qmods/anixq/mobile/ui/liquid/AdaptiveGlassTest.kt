package ru.qmods.anixq.mobile.ui.liquid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdaptiveGlassTest {
    @Test fun automaticModeDropsAndRecoversWithoutOverridingExplicitChoice() {
        for (mask in 0..7) {
            for (quality in GlassQuality.entries) {
                val expected = if (mask > 0 && quality == GlassQuality.AUTO) GlassQuality.ECONOMY else quality
                assertEquals(expected, effectiveGlassQuality(quality, mask and 1 != 0, mask and 2 != 0, mask and 4 != 0))
            }
        }
    }

    @Test fun ignoredTransparentArtAndStableOpaqueTint() {
        assertNull(mediaArtSwatch(emptyList()))
        assertNull(mediaArtSwatch(listOf(0x00FF0000, 0x000000FF)))
        val red = 0xFFBC3B29.toInt()
        assertEquals(Integer.valueOf(red), mediaArtSwatch(listOf(0x00112233, red, red)))
        val rgb = requireNotNull(mediaArtSwatch(listOf(red, 0xFF323232.toInt())))
        assertEquals(255, rgb ushr 24)
        check((rgb ushr 16 and 255) > (rgb and 255))
    }
}
