package ru.qmods.anixq.tv.ui

import org.junit.Assert.*
import org.junit.Test
import ru.qmods.anixq.tv.data.ocr.OcrScript
import ru.qmods.anixq.tv.data.ocr.OcrText

class FrameTranslationLayoutTest {
    @Test fun captureIsBoundedAndDoesNotUpscale() {
        assertEquals(960 to 540, frameCaptureSize(1920,1080,960))
        assertEquals(1280 to 720, frameCaptureSize(3840,2160,1280))
        assertEquals(360 to 640, frameCaptureSize(360,640,960))
        assertNull(frameCaptureSize(0,720,960))
        assertNull(frameCaptureSize(1920,1080,0))
    }
    @Test fun overlayUsesActualLetterboxedVideoNotScreenCoordinates() {
        val box = OcrText("次へ", .25f, .25f, .75f, .5f)
        // 16:9 video in a 1920x1200 (16:10) parent. 60px above/below.
        assertEquals(FrameLabelRect(480,330,960,270),
            frameLabelRect(box,0,60,1920,1080,1920,1200,100))
    }
    @Test fun zoomClipsHiddenTextAndKeepsVisibleLabelsOnVideo() {
        // Video zoom extends 200px outside each edge.
        assertNull(frameLabelRect(OcrText("文字",0f,.2f,.15f,.4f),
            -200,0,1200,675,800,675,100))
        val partial = frameLabelRect(OcrText("文字",.12f,.1f,.25f,.2f),
            -200,0,1200,675,800,675,200)
        assertNotNull(partial)
        requireNotNull(partial)
        assertTrue(partial.left >= 0)
        assertTrue(partial.left+partial.width <= 800)
        assertTrue(partial.top+partial.height <= 675)
    }
    @Test fun malformedOrInvisibleBoxesAreNotRendered() {
        val box = OcrText("次へ",.25f,.25f,.75f,.5f)
        assertNull(frameLabelRect(box.copy(left=Float.NaN),0,0,100,100,100,100,10))
        assertNull(frameLabelRect(box.copy(right=.1f),0,0,100,100,100,100,10))
        assertNull(frameLabelRect(box,0,0,0,100,100,100,10))
        assertNull(frameLabelRect(box,500,0,100,100,100,100,10))
    }
    @Test fun delayedTranslationRequiresSameCurrentTextNearPreviousLocation() {
        val old = OcrText("次の ステージ",.25f,.25f,.55f,.5f)
        assertTrue(sameFrameText(old, old.copy(text="次のステージ",left=.26f,right=.56f)))
        assertFalse(sameFrameText(old, old.copy(text="別のステージ")))
        assertFalse(sameFrameText(old, old.copy(top=.5f,bottom=.75f)))
        assertFalse(sameFrameText(old, old.copy(left=.45f,right=.75f)))
    }
    @Test fun filtersCyrillicLatinAndNumericFalsePositives() {
        for (src in listOf(OcrScript.JAPANESE,OcrScript.CHINESE,OcrScript.KOREAN)) {
            assertFalse(isTextForFrameScript("Серия 12",src))
            assertFalse(isTextForFrameScript("23:40",src))
            assertFalse(isTextForFrameScript("Hello",src))
        }
        assertTrue(isTextForFrameScript("はい",OcrScript.JAPANESE))
        assertTrue(isTextForFrameScript("领取奖励",OcrScript.CHINESE))
        assertTrue(isTextForFrameScript("계속하기",OcrScript.KOREAN))
        assertFalse(isTextForFrameScript("はい",OcrScript.CHINESE))
        assertFalse(isTextForFrameScript("领取奖励",OcrScript.KOREAN))
    }
    @Test fun modelDownloadStatusRemainsVisibleUntilReady() {
        val status=ru.qmods.anixq.tv.data.ocr.OcrModelStatus(ru.qmods.anixq.tv.data.ocr.OcrModelPhase.DOWNLOADING,"Загрузка модели",37,100)
        val state=FrameTranslationState(modelStatus=status,status="Старое сообщение")
        assertTrue(state.modelPreparing)
        assertEquals("Загрузка модели · 37%",state.displayStatus)
        val ready=state.copy(modelStatus=status.copy(phase=ru.qmods.anixq.tv.data.ocr.OcrModelPhase.READY),status="Модель готова")
        assertFalse(ready.modelPreparing)
        assertEquals("Модель готова",ready.displayStatus)
    }
    @Test fun resultExistsOnlyWhenActualRussianTextCanBePainted() {
        val noText=FrameTranslationState(status="Надписи не найдены")
        assertFalse(noText.hasResult)
        assertNull(noText.resultText)
        assertEquals("Надписи не найдены",noText.displayStatus)
        val blank=noText.withVisibleTranslation(listOf(" ","\n"))
        assertFalse(blank.hasResult)
        assertNull(blank.resultText)
        val result=noText.withVisibleTranslation(listOf(" Да ","Да","Нет"))
        assertTrue(result.hasResult)
        assertEquals("Да\nНет",result.resultText)
        assertNull(result.status)
        // Clearing visible text cannot leave a stale hasResult flag.
        assertFalse(result.copy(translatedLines=emptyList()).hasResult)
        assertNull(result.copy(translatedLines=emptyList()).resultText)
    }
}
