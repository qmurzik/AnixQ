package ru.qmods.anixq.tv.ui

import org.junit.Assert.*
import org.junit.Test

class VideoStartupRetryTest {
    @Test fun directRetryOnlyWhenNoFrameAndPlaybackReady() {
        val retry = VideoStartupRetry()
        assertFalse(retry.take(false, false, true, false))
        assertFalse(retry.take(false, true, false, false))
        assertFalse(retry.take(false, true, true, true))
        assertTrue(retry.take(false, true, true, false))
        assertFalse(retry.take(false, true, true, false))
    }

    @Test fun newMediaResetsBudgetAndExplicitRecoveryCanBeRequested() {
        val retry = VideoStartupRetry()
        assertTrue(retry.take(false, true, true, false))
        assertTrue(retry.take(true, true, false, true))
        assertFalse(retry.take(false, true, true, false))
        retry.reset()
        assertTrue(retry.take(false, true, true, false))
    }
}
