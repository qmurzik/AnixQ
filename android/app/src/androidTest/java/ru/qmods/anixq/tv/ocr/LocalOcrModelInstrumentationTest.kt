package ru.qmods.anixq.tv.ocr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.data.ocr.BundledTvFrameOcrRecognizer
import ru.qmods.anixq.tv.data.ocr.OcrModelPhase
import ru.qmods.anixq.tv.data.ocr.OcrModelStatus
import ru.qmods.anixq.tv.data.ocr.OcrScript

/** Opt-in real bundled TV ML Kit OCR runtime smoke test. Does not read or upload any user image. */
@RunWith(AndroidJUnit4::class)
class LocalOcrModelInstrumentationTest {
    @Test fun optedInLocalModelActuallyReadsJapaneseAndRemainsReady() = runBlocking {
        assumeTrue(
            "Model installation/inference disabled. Set instrumentation argument anixqLiveLocalOcr=true on a TV emulator.",
            InstrumentationRegistry.getArguments().getString("anixqLiveLocalOcr") == "true"
        )
        BundledTvFrameOcrRecognizer().use { ocr ->
            assertTrue("Bundled Japanese model expected",ocr.supports(OcrScript.JAPANESE))
            assertFalse(ocr.supports(OcrScript.CHINESE))
            assertFalse(ocr.supports(OcrScript.KOREAN))
            val unsupported=mutableListOf<OcrModelStatus>()
            assertFalse(ocr.prepare(OcrScript.CHINESE,unsupported::add))
            assertEquals(OcrModelPhase.FAILED,unsupported.last().phase)
            val states=mutableListOf<OcrModelStatus>()
            val ready=withTimeout(220_000) { ocr.prepare(OcrScript.JAPANESE,states::add) }
            val diagnostic=states.joinToString(" > ") { it.phase.name }
            assertTrue("Actual model preparation failed: $diagnostic",ready)
            assertEquals(OcrModelPhase.READY,states.last().phase)
            assertFalse("Bundled OCR must not request or download a model", states.any { it.phase in setOf(OcrModelPhase.REQUESTING,OcrModelPhase.DOWNLOADING) })

            // A generated Noto-font PNG avoids decoder-dependent MediaMetadataRetriever failures.
            val fixture=InstrumentationRegistry.getInstrumentation().context.assets
                .open("frame-translation-ocr.png").use { stream ->
                    checkNotNull(android.graphics.BitmapFactory.decodeStream(stream))
                }
            try {
                val recognized=ocr.recognize(fixture,OcrScript.JAPANESE)
                val text=recognized.joinToString(""){it.text}.filterNot{it.isWhitespace()}
                // Exact phrase plus both simple menu responses. This is intentionally a quality gate
                // for a synthetic high-contrast frame rather than merely a nonempty OCR result.
                assertTrue("Local model failed normal Japanese synthetic UI text",text.contains("次のステージへ進みますか"))
                assertTrue("Local model failed Japanese option labels",text.contains("はい")&&text.contains("いいえ"))
                val retryStates=mutableListOf<OcrModelStatus>()
                assertTrue(ocr.prepare(OcrScript.JAPANESE,retryStates::add))
                assertEquals(OcrModelPhase.READY,retryStates.last().phase)
                assertFalse("Already usable model should not trigger another installation",
                    retryStates.any { it.phase==OcrModelPhase.REQUESTING })
            } finally { fixture.recycle() }
        }
    }
}
