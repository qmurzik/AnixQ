package ru.qmods.anixq.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FrameTextTranslatorTest {
    private val phrase = "邪神ノアと共に世界をひっくり返しますか？"
    private val russian = "Хотите перевернуть мир вместе со злой богиней Ноа?"

    @Test fun japaneseLineJoiningAndLanguage() {
        assertEquals(phrase, FrameTextTranslator.normalize("邪 神 ノ ア と 共 に\n世界をひっくり返しますか？"))
        assertEquals("ja", FrameTextTranslator.sourceLanguage(phrase, "zh"))
        assertEquals("ja", FrameTextTranslator.sourceLanguage("世界", "ja-JP"))
        assertEquals("zh", FrameTextTranslator.sourceLanguage("傳說世界", null))
        assertEquals("ko", FrameTextTranslator.sourceLanguage("세계를 뒤집겠습니까?", null))
        assertEquals("세계를 뒤집겠습니까?", FrameTextTranslator.normalize("세계를\n뒤집겠습니까?"))
        assertNull(FrameTextTranslator.normalize("Уже русский"))
        assertNull(FrameTextTranslator.normalize("日".repeat(401)))
        assertNull(FrameTextTranslator.sourceLanguage("日本", "en"))
    }

    @Test fun sameFrameRequestedConcurrentlyOnlyOneTranslation() = runTest {
        var calls = 0
        val client = FrameTextTranslator(gatewayUrl = null, transport = object : FrameTextTranslator.Transport {
            override suspend fun translate(text: String, source: String): String {
                assertEquals(phrase, text)
                assertEquals("ja", source)
                calls++
                delay(10)
                return russian
            }
        })
        val first = async { client.translate(phrase) }
        val second = async { client.translate("邪神ノアと共に\n世界をひっくり返しますか？") }
        assertEquals(russian, first.await())
        assertEquals(russian, second.await())
        assertEquals(1, calls)
    }

    @Test fun unavailableAndUntranslatedTextAreNotReportedAsSuccess() = runTest {
        val disabled = FrameTextTranslator(gatewayUrl = null)
        assertFalse(disabled.isConfigured)
        assertNull(disabled.translate(phrase))
        val bad = FrameTextTranslator(gatewayUrl = null, transport = object : FrameTextTranslator.Transport {
            override suspend fun translate(text: String, source: String): String = text
        })
        assertNull(bad.translate(phrase))
    }

    @Test fun rateLimitSuppressesNewRequestsUntilDeadline() = runTest {
        var time = 0L
        var calls = 0
        val client = FrameTextTranslator(gatewayUrl = null, clock = { time }, transport = object : FrameTextTranslator.Transport {
            override suspend fun translate(text: String, source: String): String {
                if (++calls == 1) throw FrameTextTranslator.RateLimited(60_000)
                return russian
            }
        })
        assertNull(client.translate(phrase))
        assertNull(client.translate("你好世界", "zh"))
        assertEquals(1, calls)
        time += 60_001
        assertEquals(russian, client.translate(phrase))
        assertEquals(2, calls)
    }

    @Test fun cancellationPropagates() = runTest {
        val client = FrameTextTranslator(gatewayUrl = null, transport = object : FrameTextTranslator.Transport {
            override suspend fun translate(text: String, source: String): String = throw CancellationException()
        })
        try { client.translate(phrase); fail("Cancellation must not be hidden") }
        catch (_: CancellationException) { }
    }
}
