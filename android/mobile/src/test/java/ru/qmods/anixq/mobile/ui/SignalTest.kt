package ru.qmods.anixq.mobile.ui

import org.junit.Test
import org.junit.Assert.*
import ru.qmods.anixq.tv.ui.AudioPattern

class SignalTest {
    @Test fun ignoreSilenceAndDifferentMusic() {
        val a=IntArray(60) { (it*it+7*it)%23 }
        assertTrue(AudioPattern.matches(a,IntArray(60){ a[it]+8 }))
        assertFalse(AudioPattern.matches(a,IntArray(60){ a[59-it] }))
        assertFalse(AudioPattern.matches(IntArray(60),IntArray(60)))
    }
    @Test fun requireLetterboxOnBothEdges() {
        assertEquals(1f,borderZoom(64,36){ _,_->0 },0f)
        assertEquals(1f,borderZoom(64,36){ _,y->if(y<4) 0 else -1 },0f)
        assertEquals(36f/28,borderZoom(64,36){ _,y->if(y in 4..31) -1 else 0 },0.001f)
    }
}
