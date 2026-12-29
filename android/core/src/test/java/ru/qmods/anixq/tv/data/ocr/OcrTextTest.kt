package ru.qmods.anixq.tv.data.ocr

import org.junit.Assert.*
import org.junit.Test

class OcrTextTest {
    @Test fun clampsAndNormalizesCoordinates() {
        val block = OcrText.fromPixels("邪神 ノア", -4, 25, 300, 180, 400, 100, OcrScript.JAPANESE)!!
        assertEquals("邪神ノア", block.text)
        assertEquals(0f, block.left, 0f)
        assertEquals(.25f, block.top, 0f)
        assertEquals(.75f, block.right, 0f)
        assertEquals(1f, block.bottom, 0f)
    }
    @Test fun avoidsRandomNumericAndRussianCaptions() {
        assertNull(OcrText.fromPixels("23:40", 0, 0, 200, 30, 600, 400, OcrScript.JAPANESE))
        assertNull(OcrText.fromPixels("Серия 12", 0, 0, 200, 30, 600, 400, OcrScript.LATIN))
    }
    @Test fun retainsMultiLineContextAndEnglishWordSpaces() {
        assertEquals("邪神ノアと共に\n世界をひっくり返しますか？", OcrText.clean("邪 神 ノ ア と 共 に\n世 界 を ひ っ く り 返 し ま す か？", OcrScript.JAPANESE))
        assertEquals("NO GAME NO LIFE", OcrText.clean("NO  GAME NO LIFE", OcrScript.LATIN))
    }
    @Test fun avoidsInvalidPixelBoxes() {
        assertNull(OcrText.fromPixels("はい", 80, 80, 77, 95, 100, 100, OcrScript.JAPANESE))
        assertNull(OcrText.fromPixels("いいえ", 0, 0, 3, 10, 100, 100, OcrScript.JAPANESE))
    }
    @Test fun keepsKoreanSpacing() {
        assertEquals("안녕 하세요", OcrText.clean("안녕 하세요", OcrScript.KOREAN))
    }
}
