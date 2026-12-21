package ru.qmods.anixq.mobile.ui

import org.junit.Test
import org.junit.Assert.*
import ru.qmods.anixq.tv.ui.AudioPattern

class SignalTest {
    @Test fun alignOnlyWithMatchingBoundaries() {
        val old=listOf(ru.qmods.anixq.tv.data.Segment("opening",20.0,110.0))
        val fresh=listOf(ru.qmods.anixq.tv.data.Segment("opening",26.0,116.0))
        assertEquals(306.0,alignedPosition(300.0,old,fresh),0.01)
        assertEquals(10.0,alignedPosition(10.0,old,fresh),0.01)
        assertEquals(300.0,alignedPosition(300.0,old,listOf(fresh.first().copy(to=145.0))),0.01)
    }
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
