package ru.qmods.anixq.tv.data.ocr

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Models are downloaded by Google Play services only on explicit feature activation. */
class FrameOcrEngine(context: Context) : Closeable {
    enum class Support { SUPPORTED, NO_GOOGLE_PLAY_SERVICES, TV_UNSUPPORTED }

    private val appContext = context.applicationContext
    private val stateLock = Any()
    private val operation = Mutex()
    private val clients = mutableMapOf<OcrScript, TextRecognizer>()
    // Guarded by operation mutex. A failed installation is retried at most once per minute.
    private val ready = mutableSetOf<OcrScript>()
    private val lastRequestAt = mutableMapOf<OcrScript, Long>()
    // Guarded by stateLock: a close during inference is deferred until its task finishes.
    private var active = 0
    private var closed = false

    fun support(): Support {
        val mode = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (mode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return Support.TV_UNSUPPORTED
        return if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS)
            Support.SUPPORTED else Support.NO_GOOGLE_PLAY_SERVICES
    }

    /** Returns true only after the actual model is available. Model requests are explicit and throttled. */
    suspend fun prepare(script: OcrScript): Boolean = operation.withLock {
        if (support() != Support.SUPPORTED) return@withLock false
        if (script in ready) return@withLock true
        withClient(script) { client ->
            val installer = ModuleInstall.getClient(appContext)
            if (installer.areModulesAvailable(client).awaitResult().areModulesAvailable()) {
                ready.add(script)
                return@withClient true
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val previous = lastRequestAt[script]
            if (previous == null || now - previous >= 60_000L) {
                lastRequestAt[script] = now
                installer.installModules(ModuleInstallRequest.newBuilder().addApi(client).build()).awaitResult()
            }
            // installModules completes when the request is accepted, not necessarily when install finishes.
            if (installer.areModulesAvailable(client).awaitResult().areModulesAvailable()) ready.add(script)
            script in ready
        }
    }

    /** Input must be an unprotected, unrotated snapshot of video content, not app UI. */
    suspend fun recognize(bitmap: Bitmap, script: OcrScript): List<OcrText> = operation.withLock {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0)
        if (support() != Support.SUPPORTED) error("Распознавание недоступно на этом устройстве")
        if (script !in ready) error("Модель распознавания ещё не загружена")
        // InputImage holds the caller's Bitmap. Wait for the SDK task even if the caller is cancelled;
        // otherwise the frame producer might recycle its Bitmap while native OCR is still reading it.
        withClient(script) { client ->
            val result = try {
                withContext(NonCancellable) {
                    client.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
                }
            } catch (e: MlKitException) {
                if (e.errorCode == MlKitException.UNAVAILABLE) ready.remove(script)
                throw e
            }
            result.textBlocks.mapNotNull { block ->
                val bounds = block.boundingBox ?: return@mapNotNull null
                OcrText.fromPixels(block.lines.joinToString("\n") { it.text }.ifBlank { block.text },
                    bounds.left, bounds.top, bounds.right, bounds.bottom,
                    bitmap.width, bitmap.height, script)
            }.take(24)
        }
    }

    private suspend fun <T> withClient(script: OcrScript, block: suspend (TextRecognizer) -> T): T {
        val client = synchronized(stateLock) {
            check(!closed) { "OCR engine closed" }
            clients.getOrPut(script) {
                when (script) {
                    OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                    OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                    OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                    OcrScript.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                }
            }.also { active++ }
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
            clients.values.forEach { runCatching { it.close() } }
            clients.clear()
        }
    }

    override fun close() = synchronized(stateLock) {
        closed = true
        releaseIfIdle()
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(java.util.concurrent.Executor { it.run() }) { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            task.isCanceled -> continuation.cancel()
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("OCR SDK task failed"))
        }
    }
}
