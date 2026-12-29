package ru.qmods.anixq.mobile.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.data.ocr.FrameOcrEngine
import ru.qmods.anixq.tv.data.ocr.OcrModelPhase
import ru.qmods.anixq.tv.data.ocr.OcrModelStatus
import ru.qmods.anixq.tv.data.ocr.OcrScript

/**
 * Real opt-in GMS Japanese model smoke test, not a fake ModuleInstall implementation.
 * Run on a fresh phone emulator containing working Google Play services and an Internet connection.
 * The test uses only generated, high-contrast Japanese text, never a real video frame or remote OCR.
 * Set instrumentation argument requireColdOcr=true only on an emulator without the Japanese model;
 * otherwise a preinstalled model legitimately exercises the warm path instead of downloading again.
 */
@RunWith(AndroidJUnit4::class)
class LocalOcrModelSmokeTest {
    @Test(timeout = 270_000L)
    fun loadsJapaneseModelAndRecognizesSyntheticText() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val requireCold = InstrumentationRegistry.getArguments().getString("requireColdOcr") == "true"
        val context = instrumentation.targetContext.applicationContext
        val script = OcrScript.JAPANESE
        val engine = FrameOcrEngine(context)
        val statuses = mutableListOf<OcrModelStatus>()
        val fixture = syntheticJapaneseFixture()
        try {
            assertEquals("GMS phone emulator required for real model smoke; not a skipped test",
                FrameOcrEngine.Support.SUPPORTED, engine.support())
            // Production installer has a bounded wait; allow its initial RPCs and final inference probe too.
            val ready = withTimeout(230_000L) {
                engine.prepare(script) { status ->
                    statuses.add(status)
                    Log.i(TAG, "${status.phase}: ${status.message}; bytes=${status.downloadedBytes}/${status.totalBytes}")
                    status.progress?.let { assertTrue("Progress is finite and bounded", it.isFinite() && it in 0f..1f) }
                }
            }
            val observed = statuses.map { it.phase }
            val last = statuses.lastOrNull()
            assertTrue("Real ML Kit model was not ready. Last=$last; phases=$observed", ready)
            assertEquals(OcrModelPhase.CHECKING, observed.firstOrNull())
            assertEquals(OcrModelPhase.READY, last?.phase)
            assertFalse("No hidden terminal failure in successful model provisioning", OcrModelPhase.FAILED in observed)
            assertTrue("Local inference verification stage must run before READY", OcrModelPhase.INSTALLING in observed)
            if (requireCold) {
                assertTrue("Cold test requires a real installation request; phases=$observed",
                    OcrModelPhase.REQUESTING in observed)
            }
            Log.i(TAG, if (OcrModelPhase.REQUESTING in observed) "Cold installation path observed" else "Warm/preinstalled model path observed")

            val blocks = withTimeout(25_000L) { engine.recognize(fixture, script) }
            assertTrue("No text recognized by real model", blocks.isNotEmpty())
            val read = blocks.joinToString("") { it.text }.filterNot(Char::isWhitespace)
            // Only synthetic fixture strings are logged; actual user video/text never enters this test.
            Log.i(TAG, "Synthetic OCR result: $read")
            assertTrue("First generated Japanese phrase not recognized: $read", FIRST in read)
            assertTrue("Second generated Japanese phrase not recognized: $read", SECOND in read)
            blocks.forEach { block ->
                assertTrue("Normalized OCR geometry: $block",
                    listOf(block.left, block.top, block.right, block.bottom).all { it.isFinite() && it in 0f..1f })
                assertTrue("Nonzero OCR region: $block", block.right > block.left && block.bottom > block.top)
            }
            val warm = mutableListOf<OcrModelPhase>()
            assertTrue(engine.prepare(script) { warm.add(it.phase) })
            assertEquals("Cached model must not trigger another installation request", listOf(OcrModelPhase.READY), warm)
        } finally {
            // FrameOcrEngine retains an input Bitmap until native OCR finishes even when its caller cancels.
            fixture.recycle()
            engine.close()
        }
        Unit
    }

    private fun syntheticJapaneseFixture(): Bitmap {
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 96f
            textAlign = Paint.Align.CENTER
        }
        for (c in FIRST + SECOND) assertTrue("The emulator lacks a Japanese font glyph: $c", paint.hasGlyph(c.toString()))
        canvas.drawText(FIRST, 640f, 260f, paint)
        canvas.drawText(SECOND, 640f, 480f, paint)
        return bitmap
    }

    private companion object {
        const val TAG = "AnixQOcrSmoke"
        const val FIRST = "日本語のテスト"
        const val SECOND = "世界へようこそ"
    }
}
