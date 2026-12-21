package ru.qmods.anixq.mobile.ui

import org.junit.Test
import org.junit.Assert.assertEquals

class CaptionTest {
    @Test fun sortsAndPreservesLines() {
        val text = "2\r\n01:00:00.010 --> 01:00:01.000\r\n<i>Я</i>\r\nздесь\r\n\r\n1\n00:00:00,000 --> 00:00:00,001\nHi"
        assertEquals(listOf(Caption(0,1,"Hi"), Caption(3600010,3601000,"Я\nздесь")),parseCaptions(text))
    }
    @Test fun ignoresBrokenAndInverted() {
        assertEquals(emptyList<Caption>(),parseCaptions("bad\n\n00:00:01,000 --> 00:00:00,000\nHi"))
    }
}
