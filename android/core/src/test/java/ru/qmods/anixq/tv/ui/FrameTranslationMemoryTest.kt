package ru.qmods.anixq.tv.ui

import org.junit.Assert.*
import org.junit.Test

class FrameTranslationMemoryTest {
    private val key=FrameTranslationMemory.Key(1,42,"ja","CLOUD","exact-a")
    private val labels=listOf(FrameTranslatedLabel("はい","Да",null))
    @Test fun exactFrameOnly() {
        val memory=FrameTranslationMemory({1L})
        memory.put(key,labels)
        assertEquals(labels,memory.get(key))
        assertNull(memory.get(key.copy(fingerprint="exact-b")))
        assertNull(memory.get(key.copy(playbackEpoch=2)))
        assertNull(memory.get(key.copy(script="zh")))
        assertNull(memory.get(key.copy(mode="LOCAL")))
        assertNull(memory.get(key.copy(positionMs=43)))
    }
    @Test fun evictsByAgeAndCapacity() {
        var now=0L
        val memory=FrameTranslationMemory({now},capacity=2,ttlMs=100)
        memory.put(key,labels)
        memory.put(key.copy(positionMs=43),labels)
        assertNotNull(memory.get(key))
        memory.put(key.copy(positionMs=44),labels)
        assertNull(memory.get(key.copy(positionMs=43)))
        now=100L
        assertNull(memory.get(key))
    }
    @Test fun noEmptyOrIncompleteAndRevokeClears() {
        val memory=FrameTranslationMemory({1L})
        memory.put(key,emptyList())
        assertNull(memory.get(key))
        memory.put(key,listOf(FrameTranslatedLabel("","Да",null)))
        assertNull(memory.get(key))
        memory.put(key,labels)
        memory.clear()
        assertNull(memory.get(key))
    }
}
