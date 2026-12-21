package ru.qmods.anixq.tv.data.sources

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewTest {
    @Test fun noWaitForReserve() = runTest {
        var reserve=false
        val winner=firstPreview<String>(listOf(
            { delay(80); "primary" },
            { delay(950); reserve=true; "slow" }
        ))
        assertEquals("primary",winner)
        assertFalse(reserve)
        assertEquals(80L,currentTime)
    }
    @Test fun ignoreFailedOrEmptyAndCancelSlow() = runTest {
        var cancelled=false
        val winner=firstPreview<String>(listOf(
            { error("offline") }, { null },
            { try { awaitCancellation() } finally { cancelled=true } },
            { delay(800); "stream" }
        ))
        assertEquals("stream",winner)
        assertTrue(cancelled)
        assertEquals(800L,currentTime)
    }
    @Test fun noSources() = runTest {
        assertNull(firstPreview<String>(listOf({ null },{ error("offline") })))
    }
}
