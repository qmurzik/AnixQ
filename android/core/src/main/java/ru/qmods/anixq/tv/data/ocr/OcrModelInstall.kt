package ru.qmods.anixq.tv.data.ocr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Model provisioning is independent of playback and never authorizes uploading video frames. */
enum class OcrModelPhase { CHECKING, REQUESTING, PENDING, DOWNLOADING, PAUSED, INSTALLING, READY, FAILED }

data class OcrModelStatus(
    val phase: OcrModelPhase,
    val message: String,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
) {
    val progress: Float?
        get() = if (downloadedBytes == null || totalBytes == null || totalBytes <= 0L) null
            else (downloadedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat()
    val terminal: Boolean get() = phase == OcrModelPhase.READY || phase == OcrModelPhase.FAILED
}

internal enum class InstallEventKind { UNKNOWN, PENDING, DOWNLOADING, PAUSED, INSTALLING, COMPLETED, FAILED, CANCELED }
internal data class InstallEvent(
    val sessionId: Int,
    val kind: InstallEventKind,
    val downloaded: Long? = null,
    val total: Long? = null,
    val error: Int = 0,
)
internal data class InstallRequestAck(val sessionId: Int, val alreadyInstalled: Boolean)
internal class OcrInstallException(val statusCode: Int) : Exception("OCR module installation failed ($statusCode)")

class OcrModelUnavailableException : IllegalStateException("Модель распознавания недоступна. Повторите проверку модели.")

/** Testable boundary around Google Play services' asynchronous module installation API. */
internal interface OcrInstallPort {
    suspend fun available(): Boolean
    suspend fun requestInstall(): InstallRequestAck
    suspend fun receive(): InstallEvent
    suspend fun verify(): Boolean = true
}

internal fun modelInstallError(code: Int): String = when (code) {
    46000, 46002 -> "Google Play не распознаёт модель. Обновите Сервисы Google Play и повторите."
    46001 -> "Google Play не разрешает эту модель на данном устройстве."
    46003 -> "Недостаточно свободного места для модели."
    46004 -> "Google Play ожидает Wi-Fi или другую безлимитную сеть."
    2 -> "Обновите Сервисы Google Play."
    3 -> "Включите Сервисы Google Play в настройках устройства."
    4 -> "Для загрузки модели требуется вход в Google Play."
    6 -> "Google Play требует дополнительного действия. Проверьте его настройки."
    7 -> "Не удалось подключиться к Google Play. Проверьте сеть и повторите."
    15, 21, 22 -> "Google Play не ответил вовремя. Повторите позже."
    16 -> "Google Play отменил загрузку модели."
    17, 20 -> "Нет соединения с Сервисами Google Play."
    else -> "Google Play не смог установить модель (код $code)."
}

internal fun modelInstallEventStatus(event: InstallEvent): OcrModelStatus = when (event.kind) {
    InstallEventKind.UNKNOWN, InstallEventKind.PENDING -> OcrModelStatus(OcrModelPhase.PENDING, "Google Play ожидает начала загрузки…")
    InstallEventKind.DOWNLOADING -> OcrModelStatus(OcrModelPhase.DOWNLOADING, "Загрузка модели распознавания…", event.downloaded, event.total)
    InstallEventKind.PAUSED -> OcrModelStatus(OcrModelPhase.PAUSED, "Загрузка приостановлена Google Play. Проверьте Wi-Fi.", event.downloaded, event.total)
    InstallEventKind.INSTALLING, InstallEventKind.COMPLETED -> OcrModelStatus(OcrModelPhase.INSTALLING, "Загрузка завершена. Проверяем модель…", event.downloaded, event.total)
    InstallEventKind.FAILED -> OcrModelStatus(OcrModelPhase.FAILED, modelInstallError(event.error))
    InstallEventKind.CANCELED -> OcrModelStatus(OcrModelPhase.FAILED, "Google Play отменил загрузку модели.")
}

/** Exactly one installation request per explicit invocation. Acknowledgement is not readiness. */
internal suspend fun prepareOcrModel(
    port: OcrInstallPort,
    onStatus: (OcrModelStatus) -> Unit,
    nowMillis: () -> Long,
    overallTimeoutMillis: Long = 180_000L,
    rpcTimeoutMillis: Long = 15_000L,
    pollMillis: Long = 2_500L,
): Boolean {
    var last: OcrModelStatus? = null
    fun emit(status: OcrModelStatus) { if (status != last) { last = status; onStatus(status) } }
    fun fail(message: String): Boolean { emit(OcrModelStatus(OcrModelPhase.FAILED, message)); return false }
    suspend fun checkAvailable() = withTimeoutOrNull(rpcTimeoutMillis) { port.available() }
    suspend fun success(): Boolean {
        emit(OcrModelStatus(OcrModelPhase.INSTALLING, "Проверяем работу модели распознавания…"))
        if (withTimeoutOrNull(rpcTimeoutMillis) { port.verify() } != true)
            return fail("Google Play сообщил, что модель установлена, но распознавание пока недоступно. Повторите позже.")
        emit(OcrModelStatus(OcrModelPhase.READY, "Модель распознавания готова"))
        return true
    }
    return try {
        emit(OcrModelStatus(OcrModelPhase.CHECKING, "Проверяем модель распознавания…"))
        val available = checkAvailable()
        if (available == null) return fail("Google Play не ответил при проверке модели. Повторите позже.")
        if (available) return success()
        emit(OcrModelStatus(OcrModelPhase.REQUESTING, "Запрашиваем загрузку модели у Google Play…"))
        val ack = withTimeoutOrNull(rpcTimeoutMillis) { port.requestInstall() }
            ?: return fail("Google Play не подтвердил запрос. Проверьте сеть и повторите позже.")
        emit(OcrModelStatus(if (ack.alreadyInstalled) OcrModelPhase.INSTALLING else OcrModelPhase.PENDING,
            if (ack.alreadyInstalled) "Проверяем установленную модель…" else "Google Play ожидает начала загрузки…"))
        val ready = withTimeoutOrNull(overallTimeoutMillis) {
            var nextPoll = nowMillis() // recheck immediately, then no faster than pollMillis even on noisy callbacks
            var completedNotificationSeen = false
            while (true) {
                val wait = (nextPoll - nowMillis()).coerceAtLeast(0L)
                if (wait == 0L) {
                    if (checkAvailable() == true) return@withTimeoutOrNull true
                    nextPoll = nowMillis() + pollMillis
                }
                val event = withTimeoutOrNull((nextPoll - nowMillis()).coerceAtLeast(1L)) { port.receive() } ?: continue
                if (ack.sessionId != 0 && event.sessionId != ack.sessionId) continue
                val status = modelInstallEventStatus(event)
                // Ignore unknown/pending notifications after a more specific download/install status.
                if (event.kind !in setOf(InstallEventKind.UNKNOWN, InstallEventKind.PENDING) ||
                    last?.phase !in setOf(OcrModelPhase.DOWNLOADING, OcrModelPhase.PAUSED, OcrModelPhase.INSTALLING)) emit(status)
                when (event.kind) {
                    InstallEventKind.FAILED, InstallEventKind.CANCELED -> return@withTimeoutOrNull false
                    InstallEventKind.COMPLETED -> if (!completedNotificationSeen) {
                        completedNotificationSeen = true
                        nextPoll = nowMillis() // completed isn't accepted as ready without SDK check
                    }
                    else -> Unit
                }
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        when (ready) {
            true -> success()
            false -> false // terminal SDK failure was already shown
            null -> fail("Модель ещё не готова. Google Play может продолжить загрузку в фоне. Повторите позже.")
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: OcrInstallException) {
        fail(modelInstallError(failure.statusCode))
    } catch (_: Exception) {
        fail("Не удалось связаться с Google Play для загрузки модели. Повторите позже.")
    }
}
