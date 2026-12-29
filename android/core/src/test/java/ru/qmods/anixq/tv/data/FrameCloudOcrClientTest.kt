package ru.qmods.anixq.tv.data

import org.junit.Assert.*
import org.junit.Test
import ru.qmods.anixq.tv.data.ocr.OcrScript

class FrameCloudOcrClientTest {
    @Test fun onlyHttpsPinnedSameGatewayPath() {
        assertEquals("https://example.test/v1/frame-ocr",FrameCloudOcrClient.validatedFrameOcrUrl("https://example.test/v1/frame-translate"))
        assertNull(FrameCloudOcrClient.validatedFrameOcrUrl("http://example.test/v1/frame-ocr"))
        assertNull(FrameCloudOcrClient.validatedFrameOcrUrl("https://example.test/v1/frame-ocr?other=x"))
        assertNull(FrameCloudOcrClient.validatedFrameOcrUrl("https://a:b@example.test/v1/frame-ocr"))
        assertNull(FrameCloudOcrClient.validatedFrameOcrUrl("https://example.test/other"))
    }
    @Test fun validBoxAndAmbiguousCoordinates() {
        val body="""{"source":"ja","target":"ru","labels":[{"original":"はい","translated":"Да","box":[100,200,300,400]},{"original":"いいえ","translated":"Нет","box":[0,0,999,999]}]}"""
        val labels=requireNotNull(FrameCloudOcrClient.parseCloudLabels(body,OcrScript.JAPANESE))
        assertEquals(2,labels.size)
        assertEquals(.1f,labels[0].box!!.left,0f)
        assertNull(labels[1].box)
    }
    @Test fun invalidLanguageAndUnsafeTextRejected() {
        val body="""{"source":"ko","target":"ru","labels":[{"original":"はい","translated":"Да","box":null}]}"""
        assertNull(FrameCloudOcrClient.parseCloudLabels(body,OcrScript.JAPANESE))
        assertTrue(requireNotNull(FrameCloudOcrClient.parseCloudLabels(body,OcrScript.KOREAN)).isEmpty())
    }
    @Test fun acceptsJpegEnvelopeOnly() {
        assertTrue(FrameCloudOcrClient.hasJpegEnvelope(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),0xd9.toByte())))
        assertFalse(FrameCloudOcrClient.hasJpegEnvelope(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47)))
    }
}
