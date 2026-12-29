package ru.qmods.anixq.tv.data.ocr

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Models are downloaded by Google Play services only on explicit feature activation. */
class FrameOcrEngine(context: Context) : FrameOcrRecognizer {
    enum class Support { SUPPORTED, NO_GOOGLE_PLAY_SERVICES, TV_UNSUPPORTED }

    private val appContext = context.applicationContext
    private val stateLock = Any()
    private val operation = Mutex()
    private val clients = mutableMapOf<OcrScript, TextRecognizer>()
    // Guarded by operation mutex. Model requests occur only after a deliberate user action.
    private val ready = mutableSetOf<OcrScript>()
    // Guarded by stateLock: a close during inference is deferred until its task finishes.
    private var active = 0
    private var closed = false

    fun support(): Support {
        val mode = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (mode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return Support.TV_UNSUPPORTED
        return if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS)
            Support.SUPPORTED else Support.NO_GOOGLE_PLAY_SERVICES
    }

    /** Returns true only after the actual model is available. Emits explicit and persistent model states. */
    override suspend fun prepare(script: OcrScript, onStatus: (OcrModelStatus) -> Unit): Boolean = operation.withLock {
        if (support() == Support.TV_UNSUPPORTED) {
            onStatus(OcrModelStatus(OcrModelPhase.FAILED, "Локальное распознавание пока недоступно на Android TV"))
            return@withLock false
        }
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        if (availability != ConnectionResult.SUCCESS) {
            ready.remove(script)
            val message = when (availability) {
                ConnectionResult.SERVICE_MISSING -> "Для распознавания требуется установить Сервисы Google Play."
                ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> "Для распознавания требуется обновить Сервисы Google Play."
                ConnectionResult.SERVICE_DISABLED -> "Сервисы Google Play отключены. Включите их в настройках устройства."
                ConnectionResult.SERVICE_INVALID -> "Установленные Сервисы Google Play несовместимы с распознаванием."
                ConnectionResult.SERVICE_UPDATING -> "Сервисы Google Play обновляются. Повторите позже."
                else -> "Сервисы Google Play недоступны на устройстве (код $availability)."
            }
            onStatus(OcrModelStatus(OcrModelPhase.FAILED, message))
            return@withLock false
        }
        if (script in ready) {
            onStatus(OcrModelStatus(OcrModelPhase.READY, "Модель распознавания готова"))
            return@withLock true
        }
        withClient(script) { client ->
            val installer = ModuleInstall.getClient(appContext)
            // Buffered but bounded: preserve meaningful phase updates and avoid unbounded progress callbacks.
            val updates = Channel<InstallEvent>(Channel.CONFLATED)
            val stopped = AtomicBoolean(false)
            val listener = InstallStatusListener { update ->
                if (!stopped.get()) {
                    val kind = when (update.installState) {
                        ModuleInstallStatusUpdate.InstallState.STATE_PENDING -> InstallEventKind.PENDING
                        ModuleInstallStatusUpdate.InstallState.STATE_DOWNLOADING -> InstallEventKind.DOWNLOADING
                        ModuleInstallStatusUpdate.InstallState.STATE_DOWNLOAD_PAUSED -> InstallEventKind.PAUSED
                        ModuleInstallStatusUpdate.InstallState.STATE_INSTALLING -> InstallEventKind.INSTALLING
                        ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> InstallEventKind.COMPLETED
                        ModuleInstallStatusUpdate.InstallState.STATE_FAILED -> InstallEventKind.FAILED
                        ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> InstallEventKind.CANCELED
                        else -> InstallEventKind.UNKNOWN
                    }
                    val progress = update.progressInfo
                    updates.trySend(InstallEvent(update.sessionId, kind, progress?.bytesDownloaded,
                        progress?.totalBytesToDownload, update.errorCode))
                }
            }
            var requested = false
            fun removeListener() { runCatching { installer.unregisterListener(listener) } }
            val port = object : OcrInstallPort {
                override suspend fun available(): Boolean = moduleCall {
                    installer.areModulesAvailable(client).awaitResult().areModulesAvailable()
                }
                override suspend fun requestInstall(): InstallRequestAck = moduleCall {
                    requested = true
                    val task = installer.installModules(ModuleInstallRequest.newBuilder().addApi(client).setListener(listener).build())
                    // A timed-out/cancelled Task may complete after this coroutine; detach the late listener too.
                    task.addOnCompleteListener(java.util.concurrent.Executor { it.run() }) {
                        if (stopped.get()) removeListener()
                    }
                    val ack = task.awaitResult()
                    InstallRequestAck(ack.sessionId, ack.areModulesAlreadyInstalled())
                }
                override suspend fun receive(): InstallEvent = updates.receive()
                override suspend fun verify(): Boolean {
                    // A tiny generated image probes actual local inference without reading the user's video.
                    val test = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                    test.eraseColor(android.graphics.Color.WHITE)
                    val task = try { client.process(InputImage.fromBitmap(test, 0)) }
                        catch (_: Exception) { test.recycle(); return false }
                    // Own the probe until native OCR completes, even after provisioning cancellation/timeout.
                    task.addOnCompleteListener(java.util.concurrent.Executor { it.run() }) { test.recycle() }
                    return try { task.awaitResult(); true }
                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { false }
                }
            }
            try {
                prepareOcrModel(port, onStatus, android.os.SystemClock::elapsedRealtime).also { if (it) ready.add(script) }
            } finally {
                stopped.set(true)
                updates.close()
                // Detach UI updates; Google Play owns the actual installation and may continue it in the background.
                if (requested) removeListener()
            }
        }
    }

    private suspend fun <T> moduleCall(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw OcrInstallException(e.statusCode)
    } catch (_: SdkTaskCancelledException) {
        throw OcrInstallException(16)
    }

    /** Input must be an unprotected, unrotated snapshot of video content, not app UI. */
    override suspend fun recognize(bitmap: Bitmap, script: OcrScript): List<OcrText> = operation.withLock {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0)
        if (support() != Support.SUPPORTED) {
            ready.remove(script)
            throw OcrModelUnavailableException()
        }
        if (script !in ready) throw OcrModelUnavailableException()
        // InputImage holds the caller's Bitmap. Wait for the SDK task even if the caller is cancelled;
        // otherwise the frame producer might recycle its Bitmap while native OCR is still reading it.
        withClient(script) { client ->
            val result = try {
                withContext(NonCancellable) {
                    client.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
                }
            } catch (e: MlKitException) {
                if (e.errorCode == MlKitException.UNAVAILABLE) {
                    ready.remove(script)
                    throw OcrModelUnavailableException()
                }
                throw e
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

private class SdkTaskCancelledException : IllegalStateException("Google Play services cancelled the task")

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(java.util.concurrent.Executor { it.run() }) { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            // The SDK cancelled its own Task, not the caller coroutine. Report an actual failure.
            task.isCanceled -> continuation.resumeWithException(SdkTaskCancelledException())
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("OCR SDK task failed"))
        }
    }
}
