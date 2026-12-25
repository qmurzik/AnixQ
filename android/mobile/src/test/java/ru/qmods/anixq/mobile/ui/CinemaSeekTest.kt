package ru.qmods.anixq.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CinemaSeekTest {
    @Test fun liftingFingerSwitchesSensitivityWithoutMovingThePlayhead() {
        val norm = cinemaSeekStep(300.0, 60f, 1200f, 2400.0, false)
        assertEquals(420.0, norm, 0.001)
        assertEquals(norm, cinemaSeekStep(norm, 0f, 1200f, 2400.0, true), 0.001)
        assertEquals(441.6, cinemaSeekStep(norm, 60f, 1200f, 2400.0, true), 0.001)
    }
    @Test fun handlesTimelineEdgesAndInvalidMeasurements() {
        assertEquals(0.0, cinemaSeekStep(6.0, -400f, 50f, 78.0, false), 0.001)
        assertEquals(78.0, cinemaSeekStep(75.0, 300f, 20f, 78.0, true), 0.001)
        assertEquals(24.0, cinemaSeekStep(24.0, Float.NaN, 50f, 78.0, true), 0.001)
        assertEquals(24.0, cinemaSeekStep(24.0, 1f, 0f, 78.0, false), 0.001)
        assertEquals(0.0, cinemaSeekStep(24.0, 1f, 256f, 0.0, false), 0.001)
    }
}
