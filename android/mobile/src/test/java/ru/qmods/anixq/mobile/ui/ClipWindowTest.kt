package ru.qmods.anixq.mobile.ui

import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assert.*
import ru.qmods.anixq.tv.data.Title

class ClipWindowTest {
    @Test fun reusesNextAndCancelsSkipped() = runBlocking {
        var calls=0
        val window=ClipWindow(this) { t ->
            calls++
            if(t.id==1) awaitCancellation()
            t.slug
        }
        val a=Title(1,"a")
        val b=Title(2,"b")
        val old=window.request(a)
        val next=window.request(b)
        yield()
        window.retain(setOf("b","c"))
        assertTrue(old.isCancelled)
        assertSame(next,window.request(b))
        assertEquals("b",window.request(b).await().getOrThrow())
        assertEquals(2,calls)
        window.retain(emptySet())
        assertNotSame(next,window.request(b))
    }
}
