package ru.qmods.anixq.tv.data.sources

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TvSourceLoaderTest {
    @Test fun preferredDoesNotWaitForOtherProviders() = runTest {
        var later=listOf<String>()
        val providers=mapOf<String,suspend ()->List<String>>(
            "shiki" to { delay(100); listOf("cvh") },
            "yummy" to { delay(300); listOf("aksor") },
            "animego" to { delay(9000); listOf("kodik") })
        val result=progressive(this,providers,"yummy",{ true }) { later=it }
        assertEquals(300L,currentTime)
        assertTrue("aksor" in result)
        advanceUntilIdle()
        assertEquals(3,later.size)
    }
    @Test fun failureKeepsWorkingOptions() = runTest {
        val providers=mapOf<String,suspend ()->List<String>>(
            "animelib" to { delay(200); error("offline") },
            "shiki" to { delay(100); listOf("cvh") })
        assertEquals(listOf("cvh"),progressive(this,providers,"animelib",{ true }) {})
    }
}
