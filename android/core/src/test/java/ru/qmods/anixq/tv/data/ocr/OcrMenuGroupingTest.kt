package ru.qmods.anixq.tv.data.ocr

import org.junit.Assert.*
import org.junit.Test

class OcrMenuGroupingTest {
    @Test fun sentenceLinesStayOnePhraseButMenuChoicesStayPositionedSeparately() {
        val lines = listOf(
            OcrPixelLine("日本語の文章",100,100,500,140),
            OcrPixelLine("続けますか？",100,160,650,220),
            OcrPixelLine("はい",400,300,550,340),
            OcrPixelLine("いいえ",400,370,580,415),
        )
        val groups = groupOcrLines(lines,1000,500,OcrScript.JAPANESE)
        assertEquals(listOf("日本語の文章\n続けますか？","はい","いいえ"),groups.map { it.text })
        assertEquals(.44f,groups[0].bottom,.001f)
        assertEquals(.6f,groups[1].top,.001f)
        assertEquals(.74f,groups[2].top,.001f)
    }
    @Test fun exactEnglishMenuOptionsAcceptedOnlyAsWholeLines() {
        val lines=listOf(OcrPixelLine("YES",0,0,100,40),OcrPixelLine("No",0,100,100,140),OcrPixelLine("Yes, please",0,200,100,240))
        assertEquals(listOf("YES","No"),groupOcrLines(lines,400,300,OcrScript.JAPANESE).map { it.text })
    }
    @Test fun dialogueContainingYesIsNotTreatedAsMenuLabel() {
        val lines=listOf(OcrPixelLine("はい、続けます",0,0,300,40),OcrPixelLine("新しい文章",0,60,300,100))
        val groups=groupOcrLines(lines,400,300,OcrScript.JAPANESE)
        assertEquals(listOf("はい、続けます\n新しい文章"),groups.map { it.text })
    }
}
