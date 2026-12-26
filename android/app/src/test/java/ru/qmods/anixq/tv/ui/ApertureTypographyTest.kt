package ru.qmods.anixq.tv.ui

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ApertureTypographyTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("tv.appearance", Context.MODE_PRIVATE)

    @Before fun init() {
        prefs.edit().remove("textSize").commit()
        TvAppearance.init(context)
    }
    @After fun reset() {
        prefs.edit().remove("textSize").commit()
        TvAppearance.init(context)
    }

    @Test fun defaultIsReadableAndLargeIsBounded() {
        assertEquals(TvAppearance.TextSize.STANDARD, TvAppearance.textSize.value)
        assertEquals(1f, TvAppearance.TextSize.COMPACT.multiplier, 0.0001f)
        assertEquals(1.13f, TvAppearance.TextSize.LARGE.multiplier, 0.0001f)
    }

    @Test fun persistedSelectionIsRestored() {
        TvAppearance.chooseTextSize(TvAppearance.TextSize.LARGE)
        assertEquals("LARGE", prefs.getString("textSize", null))
        TvAppearance.init(context)
        assertEquals(TvAppearance.TextSize.LARGE, TvAppearance.textSize.value)
    }

    @Test fun malformedPreferenceFallsBackToStandard() {
        prefs.edit().putString("textSize", "unknown").commit()
        TvAppearance.init(context)
        assertEquals(TvAppearance.TextSize.STANDARD, TvAppearance.textSize.value)
    }
}
