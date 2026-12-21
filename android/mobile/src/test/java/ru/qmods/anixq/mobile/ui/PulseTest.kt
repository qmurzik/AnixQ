package ru.qmods.anixq.mobile.ui

import org.junit.Test
import org.junit.Assert.*

class PulseTest {
    @Test fun activityExcludesFutureAndOldEntries() {
        val today=1700000000.0
        val days=activityCounts(listOf(today,today,today-86400,today-100*86400,today+86400),(today*1000).toLong())
        assertEquals(84,days.size)
        assertEquals(3,days.sum())
        assertEquals(2,days.last())
    }
}
