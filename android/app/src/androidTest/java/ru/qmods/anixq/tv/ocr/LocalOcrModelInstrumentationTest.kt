package ru.qmods.anixq.tv.ocr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.data.ocr.FrameOcrEngine
import ru.qmods.anixq.tv.data.ocr.OcrModelPhase
import ru.qmods.anixq.tv.data.ocr.OcrModelStatus
import ru.qmods.anixq.tv.data.ocr.OcrScript

/** Opt-in real ML Kit/GMS runtime smoke test. Does not read or upload any user image. */
@RunWith(AndroidJUnit4::class)
class LocalOcrModelInstrumentationTest {
    @Test fun optedInLocalModelActuallyReadsJapaneseAndRemainsReady() = runBlocking {
        assumeTrue(
            "Model installation/inference disabled. Set instrumentation argument anixqLiveLocalOcr=true on a GMS phone emulator.",
            InstrumentationRegistry.getArguments().getString("anixqLiveLocalOcr") == "true"
        )
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        FrameOcrEngine(context).use { ocr ->
            // Intentionally fail (not skip) if a requested live test runs on unsupported hardware.
            assertEquals("This test requires a GMS phone profile; TV local mode is unsupported",
                FrameOcrEngine.Support.SUPPORTED,ocr.support())
            val states=mutableListOf<OcrModelStatus>()
            val ready=withTimeout(220_000) { ocr.prepare(OcrScript.JAPANESE,states::add) }
            val diagnostic=states.joinToString(" > ") { it.phase.name }
            assertTrue("Actual model preparation failed: $diagnostic",ready)
            assertEquals(OcrModelPhase.READY,states.last().phase)

            // The generated Noto-font video asset avoids optional fallback-font effects.
            val media=android.media.MediaMetadataRetriever()
            val fixture=try {
                InstrumentationRegistry.getInstrumentation().context.assets.openFd("frame-translation.mp4").use { asset ->
                    media.setDataSource(asset.fileDescriptor,asset.startOffset,asset.length)
                    checkNotNull(media.getFrameAtTime(1_000_000L,android.media.MediaMetadataRetriever.OPTION_CLOSEST))
                }
            } finally { media.release() }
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
