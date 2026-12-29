package ru.qmods.anixq.tv.data.ocr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** TV-only statically bundled Japanese OCR. No Google Play model-install request. */
class BundledTvFrameOcrRecognizer : FrameOcrRecognizer {
    private val operation = Mutex()
    private val stateLock = Any()
    private var recognizer: TextRecognizer? = null
    private var active = 0
    private var closed = false
    private var ready = false // guarded by operation mutex

    override fun supports(script: OcrScript): Boolean = script == OcrScript.JAPANESE

    override suspend fun prepare(script: OcrScript, onStatus: (OcrModelStatus) -> Unit): Boolean = operation.withLock {
        fun emit(phase: OcrModelPhase, detail: String) = onStatus(OcrModelStatus(phase, detail))
        if (!supports(script)) {
            emit(OcrModelPhase.FAILED, "На ТВ локальное распознавание пока поддерживает только японский язык.")
            return@withLock false
        }
        if (synchronized(stateLock) { closed }) {
            emit(OcrModelPhase.FAILED, "Распознавание завершено. Откройте плеер снова.")
            return@withLock false
        }
        if (ready) {
            emit(OcrModelPhase.READY, "Встроенная модель распознавания готова")
            return@withLock true
        }
        emit(OcrModelPhase.CHECKING, "Проверяем встроенную японскую модель…")
        val probe = Bitmap.createBitmap(160, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        try {
            // Actual SDK invocation, not merely checking an installed dependency; no video frame in the probe.
            withRecognizer { process(it, probe) }
            if (synchronized(stateLock) { closed }) return@withLock false
            ready = true
            emit(OcrModelPhase.READY, "Встроенная модель распознавания готова. Загрузка не нужна.")
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ready = false
            emit(OcrModelPhase.FAILED, "Не удалось запустить встроенную модель распознавания на этом ТВ.")
            false
        } catch (_: LinkageError) {
            ready = false
            emit(OcrModelPhase.FAILED, "Встроенное распознавание несовместимо с архитектурой этого ТВ.")
            false
        } finally {
            probe.recycle()
        }
    }

    override suspend fun recognize(bitmap: Bitmap, script: OcrScript): List<OcrText> = operation.withLock {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0)
        if (!supports(script) || !ready || synchronized(stateLock) { closed }) throw OcrModelUnavailableException()
        val result = try {
            withRecognizer { process(it, bitmap) }
        } catch (e: MlKitException) {
            if (e.errorCode != MlKitException.UNAVAILABLE) throw e
            ready = false
            throw OcrModelUnavailableException()
        } catch (_: LinkageError) {
            ready = false
            throw OcrModelUnavailableException()
        }
        result.textBlocks.flatMap { block ->
            val lines = block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrPixelLine(line.text, box.left, box.top, box.right, box.bottom)
            }
            if (lines.isNotEmpty() && lines.size == block.lines.size) {
                groupOcrLines(lines, bitmap.width, bitmap.height, script)
            } else {
                val bounds = block.boundingBox ?: return@flatMap emptyList()
                listOfNotNull(OcrText.fromPixels(block.lines.joinToString("\n") { it.text }.ifBlank { block.text },
                    bounds.left, bounds.top, bounds.right, bounds.bottom, bitmap.width, bitmap.height, script))
            }
        }.take(24)
    }

    private suspend fun process(client: TextRecognizer, bitmap: Bitmap): Text = withContext(NonCancellable) {
        // InputImage retains the caller's bitmap. Don't recycle/close while SDK reads it asynchronously.
        client.process(InputImage.fromBitmap(bitmap, 0)).awaitSdkResult()
    }

    private suspend fun <T> withRecognizer(block: suspend (TextRecognizer) -> T): T {
        val client = synchronized(stateLock) {
            check(!closed) { "OCR engine closed" }
            (recognizer ?: TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                .also { recognizer = it }).also { active++ }
        }
        try {
            return block(client)
        } finally {
            synchronized(stateLock) {
                active--
                releaseIfIdle()
            }
        }
    }

    private fun releaseIfIdle() {
        if (closed && active == 0) {
            recognizer?.let { runCatching { it.close() } }
            recognizer = null
        }
    }

    override fun close() = synchronized(stateLock) {
        closed = true
        releaseIfIdle()
    }
}

private suspend fun <T> Task<T>.awaitSdkResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(java.util.concurrent.Executor { it.run() }) { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("OCR SDK task failed"))
        }
    }
}
