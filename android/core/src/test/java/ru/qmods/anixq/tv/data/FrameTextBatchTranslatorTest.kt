package ru.qmods.anixq.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class FrameTextBatchTranslatorTest {
    private class Fake : FrameTextTranslator.BatchTransport {
        val requests = mutableListOf<Pair<String, List<String>>>()
        var response: List<String>? = null
        var exception: Exception? = null
        override suspend fun translate(text: String, source: String): String? = error("No single-request fallback")
        override suspend fun translateBatch(texts: List<String>, source: String): List<String>? {
            requests.add(source to texts)
            exception?.let { throw it }
            return response ?: texts.mapIndexed { i,_ -> "Перевод $i" }
        }
    }

    @Test fun oneRealHttpsRequestContainsOnlyOrderedDistinctOcrTextAndCacheHitsAvoidRequests() = runBlocking {
        val held = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val certs = HandshakeCertificates.Builder().heldCertificate(held).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(held.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(certs.sslSocketFactory(), false)
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"source":"ja","target":"ru","translations":["Продолжить игру?","Открыть настройки"]}"""))
            server.start()
            val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
            val translator = FrameTextTranslator.withHttpClientForTest(server.url("/v1/frame-translate").toString(), client)
            val input = listOf("ゲ ー ム を\n続けますか？", "はい", "設定を開く", "ゲームを続けますか？", "いいえ", "Уже русский")
            val expected = listOf("Продолжить игру?", "Да", "Открыть настройки", "Продолжить игру?", "Нет", null)
            assertEquals(expected, translator.translateBatch(input, "ja"))
            val request = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("POST", request.method)
            assertEquals("/v1/frame-translate-batch", request.path)
            assertEquals("no-store", request.getHeader("Cache-Control"))
            val json = JSONObject(request.body.readUtf8())
            assertEquals(setOf("texts", "source", "target"), json.keys().asSequence().toSet())
            assertFalse(json.has("image")); assertFalse(json.has("url")); assertFalse(json.has("account"))
            assertEquals("ja", json.getString("source")); assertEquals("ru", json.getString("target"))
            val texts = json.getJSONArray("texts")
            assertEquals(2, texts.length())
            assertEquals("ゲームを続けますか？", texts.getString(0)); assertEquals("設定を開く", texts.getString(1))
            assertEquals(expected, translator.translateBatch(input,"ja"))
            assertEquals(1,server.requestCount)
            assertNull(translator.lastDiagnostic)
        }
        Unit
    }

    @Test fun boundedBatchDoesNotTruncatePhrasesOrSendMixedSource() = runTest {
        val fake=Fake(); val translator=FrameTextTranslator(gatewayUrl=null,transport=fake)
        val a="界".repeat(400); val b="国".repeat(400); val c="山".repeat(400)
        val out=translator.translateBatch(listOf(a,b,c,"한국어 문장","はい"),"ja")
        assertEquals(listOf("Перевод 0","Перевод 1",null,null,"Да"),out)
        assertEquals(listOf("ja" to listOf(a,b)),fake.requests)
        assertTrue(fake.requests.single().second.sumOf { it.codePointCount(0,it.length) }<=1000)
        assertTrue(translator.translateBatch(List(7){"世界$it"},"ja").all { it==null })
        assertEquals(1,fake.requests.size)
    }

    @Test fun strictResponseParserPreservesOrderAndRejectsWrongShape() {
        assertEquals(listOf("Первый","Второй"), FrameTextTranslator.parseBatchResponse(
            """{"source":"ja","target":"ru","translations":["Первый","Второй"]}""","ja",2))
        for (invalid in listOf(
            """{"source":"zh","target":"ru","translations":["Первый","Второй"]}""",
            """{"source":"ja","target":"en","translations":["Первый","Второй"]}""",
            """{"source":"ja","target":"ru","translations":["Первый"]}""",
            """{"source":"ja","target":"ru","translations":["Первый",null]}""",
            """{"source":"ja","target":"ru","translations":["Первый",123]}""",
            """{"source":"ja","target":"ru","translations":[{"text":"Первый"},"Второй"]}""",
        )) assertNull(FrameTextTranslator.parseBatchResponse(invalid,"ja",2))
        assertNull(FrameTextTranslator.parseBatchResponse("x".repeat(32769),"ja",2))
        assertNull(FrameTextTranslator.validatedBatchTranslation("元の文章","元の文章"))
        assertNull(FrameTextTranslator.validatedBatchTranslation("Текст\u202e","元の文章"))
    }

    @Test fun partialInvalidModelOutputDoesNotCorruptIndexMappingOrCacheGoodTranslation() = runTest {
        var clock=0L
        val fake=Fake().apply{response=listOf("Смысл первой фразы","設定を開く")}
        val translator=FrameTextTranslator(gatewayUrl=null,clock={clock},transport=fake)
        val input=listOf("この文章", "はい", "設定を開く", "この文章")
        assertEquals(listOf("Смысл первой фразы","Да",null,"Смысл первой фразы"),translator.translateBatch(input,"ja"))
        assertEquals(CloudOcrIssue.BAD_RESPONSE,translator.lastDiagnostic?.issue)
        assertEquals(1,fake.requests.size)
        assertEquals(listOf("Смысл первой фразы","Да",null,"Смысл первой фразы"),translator.translateBatch(input,"ja"))
        assertEquals(1,fake.requests.size) // backoff
        clock=2001
        fake.response=listOf("Открыть настройки")
        assertEquals(listOf("Смысл первой фразы","Да","Открыть настройки","Смысл первой фразы"),translator.translateBatch(input,"ja"))
        assertEquals(listOf("ja" to listOf("設定を開く")),fake.requests.takeLast(1))
    }

    @Test fun rateLimitAndCancellationNeverRetryOrFallBackToSingleRequest() = runTest {
        var clock=0L; val fake=Fake(); val translator=FrameTextTranslator(gatewayUrl=null,clock={clock},transport=fake)
        fake.exception=FrameTextTranslator.RateLimited(60_000L)
        assertEquals(listOf(null,"Да"),translator.translateBatch(listOf("この文章","はい"),"ja"))
        assertEquals(CloudOcrIssue.LIMIT,translator.lastDiagnostic?.issue)
        assertEquals(listOf(null),translator.translateBatch(listOf("別の文章"),"ja"))
        assertEquals(1,fake.requests.size)
        clock=60_001L; fake.exception=CancellationException()
        try { translator.translateBatch(listOf("別の文章"),"ja"); fail("Cancellation must propagate") }
        catch (_:CancellationException) { }
        assertEquals(2,fake.requests.size)
    }

    @Test fun exactMenuGlossaryNeverRewritesDialogue() {
        assertEquals("Да", FrameMenuTranslation.translate("は い", "ja"))
        assertEquals("Нет", FrameMenuTranslation.translate("いいえ", "ja"))
        assertEquals("Да\nНет", FrameMenuTranslation.translate("はい\nいいえ", "ja"))
        assertEquals("Да", FrameMenuTranslation.translate("Yes", "ja"))
        assertEquals("Нет", FrameMenuTranslation.translate("NO", "ko"))
        assertEquals("Да", FrameMenuTranslation.translate("是", "zh"))
        assertEquals("Нет", FrameMenuTranslation.translate("否", "zh"))
        assertEquals("Да", FrameMenuTranslation.translate("네", "ko"))
        assertEquals("Нет", FrameMenuTranslation.translate("아니요", "ko"))
        assertNull(FrameMenuTranslation.translate("はい、続けます", "ja"))
        assertNull(FrameMenuTranslation.translate("Yes, please", "ja"))
    }
}
