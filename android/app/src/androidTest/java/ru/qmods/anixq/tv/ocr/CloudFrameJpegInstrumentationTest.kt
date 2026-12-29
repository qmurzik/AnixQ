package ru.qmods.anixq.tv.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.data.FrameCloudOcrClient
import ru.qmods.anixq.tv.data.CloudOcrResult
import ru.qmods.anixq.tv.data.sanitizeCloudJpeg
import ru.qmods.anixq.tv.data.ocr.OcrScript
import java.io.ByteArrayOutputStream

/**
 * Exercise the real system Skia encoder; JVM/Pillow fixtures do not reproduce Android-specific
 * APP2/ICC metadata. Default tests are offline and use only freshly created synthetic bitmaps.
 */
@RunWith(AndroidJUnit4::class)
class CloudFrameJpegInstrumentationTest {
    @Test fun androidJpegAndP3JpegSurviveSanitizingAndDecode() {
        val colorSpaces = if (Build.VERSION.SDK_INT >= 26) listOf(false, true) else listOf(false)
        for (wideGamut in colorSpaces) {
            val bitmap = if (wideGamut && Build.VERSION.SDK_INT >= 26)
                Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888,true,ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
            else Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888)
            try {
                paintFixture(bitmap)
                val jpg = encode(bitmap)
                val sanitized = checkNotNull(sanitizeCloudJpeg(jpg)) {
                    "Android Bitmap.compress baseline JPEG rejected (wideGamut=$wideGamut, bytes=${jpg.size})"
                }
                assertEquals(960,sanitized.width)
                assertEquals(540,sanitized.height)
                assertNoAncillaryMetadata(sanitized.bytes)
                val decoded = checkNotNull(BitmapFactory.decodeByteArray(sanitized.bytes,0,sanitized.bytes.size)) {
                    "Sanitized Android JPEG no longer decodes"
                }
                try {
                    assertEquals(960,decoded.width); assertEquals(540,decoded.height)
                    assertTrue("Background changed to unreadable black", Color.blue(decoded.getPixel(40,40)) > 40)
                } finally { decoded.recycle() }
            } finally { bitmap.recycle() }
        }
    }

    @Test fun injectedSyntheticAppAndCommentSegmentsAreRemovedWithoutReencoding() {
        val raw = syntheticFrame()
        val baseline = checkNotNull(sanitizeCloudJpeg(raw))
        // These are invented inert marker payloads, not an actual EXIF profile or personal metadata.
        val decorated = raw.copyOfRange(0,2) +
            appSegment(0xe1, "Exif\u0000\u0000synthetic".toByteArray()) +
            appSegment(0xe2, "ICC_PROFILE\u0000synthetic".toByteArray()) +
            appSegment(0xfe, "synthetic comment".toByteArray()) +
            raw.copyOfRange(2,raw.size)
        val clean = checkNotNull(sanitizeCloudJpeg(decorated))
        assertEquals(baseline.strippedSegments+3,clean.strippedSegments)
        // No recompression and no preservation of ancillary metadata.
        assertArrayEquals(baseline.bytes,clean.bytes)
        assertNoAncillaryMetadata(clean.bytes)
        assertNull("Truncated JPEG must not reach network",sanitizeCloudJpeg(clean.bytes.copyOf(clean.bytes.size-2)))
    }

    /**
     * Explicit opt-in; normally skipped. Uses no device screenshot, account, playback or user data.
     * adb instrumentation argument: anixqLiveCloudOcr=true
     */
    @Test fun optedInLiveSyntheticRequestHasUsefulTranslationOrExplicitFailure() = runBlocking {
        assumeTrue(
            "Live free-quota request disabled. Set instrumentation argument anixqLiveCloudOcr=true to opt in.",
            InstrumentationRegistry.getArguments().getString("anixqLiveCloudOcr") == "true"
        )
        val client = FrameCloudOcrClient()
        assertTrue("Build has no configured OCR gateway",client.isConfigured)
        // Decode the repository's generated Noto-font fixture; do not rely on optional
        // CJK fallback fonts on the Android TV emulator.
        val synthetic = fixtureFrameFromVideo().let { frame ->
            try {
                val scaled=Bitmap.createScaledBitmap(frame,960,540,true)
                try { encode(scaled) } finally { if(scaled!==frame) scaled.recycle() }
            } finally { frame.recycle() }
        }
        val evidence = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"frame-qa")
        evidence.mkdirs()
        java.io.File(evidence,"ocr-synthetic.jpg").writeBytes(synthetic)
        java.io.File(evidence,"ocr-synthetic-wire.jpg").writeBytes(checkNotNull(sanitizeCloudJpeg(synthetic)).bytes)
        val result = withTimeout(35_000) { client.recognize(synthetic,OcrScript.JAPANESE) }
        assertTrue(result.diagnostic.safeString(),result is CloudOcrResult.Success)
        val labels = (result as CloudOcrResult.Success).labels
        assertTrue("Gateway succeeded but did not recognize clearly visible synthetic Japanese text", labels.isNotEmpty())
        val original = labels.joinToString(" ") { it.original }
        val translation = labels.joinToString(" ") { it.translated }.lowercase()
        assertTrue("Gateway omitted both clear menu choices", original.contains("はい") && original.contains("いいえ"))
        assertTrue("Gateway did not preserve Russian menu choices",
            Regex("(?<![а-яё])да(?![а-яё])").containsMatchIn(translation) &&
                Regex("(?<![а-яё])нет(?![а-яё])").containsMatchIn(translation))
    }

    private fun fixtureFrameFromVideo(): Bitmap {
        val assets=InstrumentationRegistry.getInstrumentation().context.assets
        val retriever=android.media.MediaMetadataRetriever()
        try {
            assets.openFd("frame-translation.mp4").use { asset ->
                retriever.setDataSource(asset.fileDescriptor,asset.startOffset,asset.length)
                return checkNotNull(retriever.getFrameAtTime(1_000_000L,android.media.MediaMetadataRetriever.OPTION_CLOSEST))
            }
        } finally { retriever.release() }
    }

    private fun syntheticFrame(): ByteArray {
        val b = Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888)
        return try { paintFixture(b); encode(b) } finally { b.recycle() }
    }

    private fun paintFixture(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(10,45,91))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 42f
        }
        // Generated on the device; not an anime frame. Uses built-in fallback CJK font.
        canvas.drawText("次のステージへ進みますか？",480f,170f,paint)
        canvas.drawText("はい",480f,290f,paint)
        canvas.drawText("いいえ",480f,410f,paint)
    }

    private fun encode(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
        assertTrue("Bitmap JPEG compression failed",bitmap.compress(Bitmap.CompressFormat.JPEG,82,it))
        it.toByteArray().also { bytes -> assertTrue(bytes.size <= FrameCloudOcrClient.MAX_FRAME_BYTES) }
    }

    private fun appSegment(marker:Int, data:ByteArray):ByteArray {
        val length=data.size+2
        return byteArrayOf(0xff.toByte(),marker.toByte(),(length shr 8).toByte(),length.toByte())+data
    }

    private fun assertNoAncillaryMetadata(bytes:ByteArray) {
        fun u(i:Int)=bytes[i].toInt() and 255
        assertEquals(255,u(0)); assertEquals(216,u(1))
        assertEquals(255,u(bytes.size-2)); assertEquals(217,u(bytes.size-1))
        var pos=2
        while(pos<bytes.size-2) {
            assertEquals(255,u(pos++))
            while(u(pos)==255) pos++
            val marker=u(pos++)
            val length=(u(pos) shl 8) or u(pos+1)
            assertTrue(length>=2 && pos+length<=bytes.size-2)
            if (marker == 0xda) return
            assertFalse("Unexpected metadata marker 0x${marker.toString(16)}",
                (marker in 0xe0..0xef && marker !in setOf(0xe0,0xee)) || marker==0xfe)
            if(marker==0xe0) assertEquals("Only thumbnail-free canonical JFIF allowed",16,length)
            if(marker==0xee) assertEquals("Only fixed Adobe transform marker allowed",14,length)
            pos+=length
        }
        fail("No baseline JPEG scan")
    }
}
