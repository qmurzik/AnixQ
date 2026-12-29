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
    @Test fun safeErrorCodesAndTransportClassification() {
        assertEquals("invalid_image",FrameCloudOcrClient.knownServerError("""{"error":"invalid_image","detail":"private payload"}"""))
        assertNull(FrameCloudOcrClient.knownServerError("""{"error":"unknown service private content"}"""))
        assertEquals(CloudOcrIssue.BUSY,FrameCloudOcrClient.classifyHttp(429,"busy"))
        assertEquals(CloudOcrIssue.LIMIT,FrameCloudOcrClient.classifyHttp(429,"limit"))
        assertEquals(CloudOcrIssue.TIMEOUT,FrameCloudOcrClient.classifyHttp(504,"model_timeout"))
        assertEquals(CloudOcrIssue.DNS,FrameCloudOcrClient.classifyTransport(java.net.UnknownHostException("private host")))
        assertEquals(CloudOcrIssue.TLS,FrameCloudOcrClient.classifyTransport(javax.net.ssl.SSLException("private certificate")))
        assertEquals(CloudOcrIssue.TIMEOUT,FrameCloudOcrClient.classifyTransport(java.net.SocketTimeoutException("private URL")))
        val d=CloudOcrDiagnostic(CloudOcrIssue.HTTP,400,"invalid_image",150,128,96,2000,1)
        assertTrue(d.safeString().contains("http=400"))
        assertTrue(d.safeString().contains("metadataRemoved=1"))
        assertTrue(d.userMessage().contains("HTTP 400"))
    }
}
