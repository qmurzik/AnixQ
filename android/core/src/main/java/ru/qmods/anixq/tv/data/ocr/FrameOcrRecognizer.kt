package ru.qmods.anixq.tv.data.ocr

import android.graphics.Bitmap
import java.io.Closeable

/** Platform-specific local OCR. Phone and TV provide separate SDK adapters and dependencies. */
interface FrameOcrRecognizer : Closeable {
    /** Whether the implementation supports this script; runtime/model availability is reported by prepare. */
    fun supports(script: OcrScript): Boolean = true
    suspend fun prepare(script: OcrScript, onStatus: (OcrModelStatus) -> Unit = {}): Boolean
    suspend fun recognize(bitmap: Bitmap, script: OcrScript): List<OcrText>
}
