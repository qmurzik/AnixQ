package ru.qmods.anixq.tv.data

import okio.ByteString.Companion.toByteString
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.io.InterruptedIOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import ru.qmods.anixq.core.BuildConfig
import ru.qmods.anixq.tv.data.ocr.OcrScript
import ru.qmods.anixq.tv.data.ocr.OcrText
import java.util.concurrent.TimeUnit

enum class CloudOcrIssue {
    NOT_CONFIGURED, INVALID_FRAME, LIMIT, BUSY, HTTP, BAD_RESPONSE, DNS, TIMEOUT, TLS, NETWORK
}

/** Diagnostics contain only fixed/allowlisted codes, timing and image dimensions/size. Never original text or bytes. */
data class CloudOcrDiagnostic(
    val issue:CloudOcrIssue?=null, val httpStatus:Int?=null, val serverCode:String?=null,
    val elapsedMs:Long=0, val width:Int=0, val height:Int=0, val jpegBytes:Int=0, val strippedMetadata:Int=0,
) {
    fun safeString():String=buildString {
        append("result=").append(issue?.name ?: "OK")
        httpStatus?.let{append(" http=").append(it)}
        serverCode?.let{append(" code=").append(it)}
        append(" timeMs=").append(elapsedMs)
        if(width>0&&height>0)append(" jpeg=").append(width).append('x').append(height).append('/').append(jpegBytes).append("B metadataRemoved=").append(strippedMetadata)
    }
    fun userMessage():String {
        val message=when(issue) {
            CloudOcrIssue.NOT_CONFIGURED -> "Сервер OCR не настроен"
            CloudOcrIssue.INVALID_FRAME -> "Не удалось подготовить безопасный JPEG кадра"
            CloudOcrIssue.LIMIT -> "Лимит облачного перевода исчерпан. Попробуйте позже"
            CloudOcrIssue.BUSY -> "Сервер OCR занят. Попробуйте позже"
            CloudOcrIssue.BAD_RESPONSE -> "Сервер OCR вернул неподходящий ответ"
            CloudOcrIssue.DNS -> "Не удалось найти сервер OCR (DNS)"
            CloudOcrIssue.TIMEOUT -> "Сервер OCR не ответил вовремя"
            CloudOcrIssue.TLS -> "Не удалось установить защищённое соединение с сервером OCR"
            CloudOcrIssue.NETWORK -> "Нет соединения с сервером OCR"
            CloudOcrIssue.HTTP -> when(httpStatus) {
                400,413,415 -> "Сервер OCR отклонил формат кадра"
                401,403 -> "Сервер OCR запретил запрос. Проверьте подключение"
                404 -> "Адрес сервера OCR не найден"
                else -> "Облачный перевод временно недоступен"
            }
            null -> "Облачный перевод получен"
        }
        return buildString {
            append(message)
            if(httpStatus!=null) append(" · HTTP ").append(httpStatus)
            if(serverCode!=null) append(" / ").append(serverCode)
            if(elapsedMs>0) append(" · ").append(elapsedMs).append(" мс")
        }
    }
}

sealed interface CloudOcrResult {
    val diagnostic:CloudOcrDiagnostic
    data class Success(val labels:List<CloudOcrLabel>,override val diagnostic:CloudOcrDiagnostic):CloudOcrResult
    data class Failure(override val diagnostic:CloudOcrDiagnostic):CloudOcrResult
}

/** Explicit opt-in only, separate from the text-only translator. No account credentials or disk cache. */
class FrameCloudOcrClient(
    gatewayUrl: String? = BuildConfig.ANIXQ_FRAME_TRANSLATE_URL,
    private val clock:()->Long={System.nanoTime()/1_000_000L},
) {
    private val url = validatedFrameOcrUrl(gatewayUrl)
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
    @Volatile private var retryAt = 0L
    @Volatile private var backoff:CloudOcrDiagnostic?=null
    val isConfigured: Boolean get() = url != null
    val isRateLimited: Boolean get() = clock() < retryAt
    fun currentBackoff():CloudOcrDiagnostic?=backoff?.takeIf{isRateLimited}

    suspend fun recognize(jpeg: ByteArray, script: OcrScript): CloudOcrResult {
        val started=clock()
        fun fail(issue:CloudOcrIssue)=CloudOcrResult.Failure(CloudOcrDiagnostic(issue,elapsedMs=(clock()-started).coerceAtLeast(0)))
        val endpoint=url ?: return fail(CloudOcrIssue.NOT_CONFIGURED)
        currentBackoff()?.let{return CloudOcrResult.Failure(it)}
        if(script !in setOf(OcrScript.JAPANESE,OcrScript.CHINESE,OcrScript.KOREAN)) return fail(CloudOcrIssue.INVALID_FRAME)
        val clean=sanitizeCloudJpeg(jpeg) ?: return fail(CloudOcrIssue.INVALID_FRAME)
        fun diagnostic(issue:CloudOcrIssue?=null,status:Int?=null,code:String?=null)=CloudOcrDiagnostic(issue,status,code,
            (clock()-started).coerceAtLeast(0),clean.width,clean.height,clean.bytes.size,clean.strippedSegments)
        val body = JSONObject().put("image",clean.bytes.toByteString().base64())
            .put("source",script.languageTag).put("target","ru")
        val request = Request.Builder().url(endpoint).header("Accept","application/json")
            .header("Cache-Control","no-store")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        return try {
            client.newCall(request).awaitResult { response ->
                val status=response.code
                val payload=response.body?.source()?.let { src ->
                    src.request(MAX_RESPONSE_BYTES+1L)
                    if(src.buffer.size>MAX_RESPONSE_BYTES) null else src.readUtf8()
                }
                if(!response.isSuccessful) {
                    val code=knownServerError(payload)
                    val issue=classifyHttp(status,code)
                    val details=diagnostic(issue,status,code)
                    if(status==429 || status==409) {
                        val defaultSeconds=if(issue==CloudOcrIssue.LIMIT)60L else 5L
                        retryAt=clock()+(response.header("Retry-After")?.toLongOrNull()?.coerceIn(5L,86400L) ?: defaultSeconds)*1000L
                        backoff=details
                    }
                    return@awaitResult CloudOcrResult.Failure(details)
                }
                val labels=payload?.let{parseCloudLabels(it,script)}
                if(labels==null) CloudOcrResult.Failure(diagnostic(CloudOcrIssue.BAD_RESPONSE,status))
                else CloudOcrResult.Success(labels,diagnostic(status=status))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            CloudOcrResult.Failure(diagnostic(classifyTransport(e)))
        }
    }

    companion object {
        const val MAX_FRAME_BYTES = 180 * 1024
        private const val MAX_RESPONSE_BYTES = 16 * 1024

        // Treat response text as untrusted. Never expose arbitrary provider error strings.
        internal fun knownServerError(payload:String?):String?=payload?.let {
            runCatching { JSONObject(it).optString("error") }.getOrNull()?.takeIf { code -> code in setOf(
                "invalid","invalid_json","invalid_jpeg","invalid_dimensions","invalid_request","invalid_image",
                "limit","busy","unavailable","provider_timeout","provider_error","invalid_output","model_timeout","model_unavailable","model_output","budget_unavailable","server_disabled","server_config",
                "disabled","not_found","method"
            ) }
        }
        internal fun classifyHttp(status:Int,code:String?):CloudOcrIssue=when {
            code=="busy" || status==409 -> CloudOcrIssue.BUSY
            code=="model_timeout" || status==504 -> CloudOcrIssue.TIMEOUT
            status==429 || code=="limit" -> CloudOcrIssue.LIMIT
            else -> CloudOcrIssue.HTTP
        }
        internal fun classifyTransport(error:Throwable):CloudOcrIssue=when(error) {
            is UnknownHostException -> CloudOcrIssue.DNS
            is SSLException -> CloudOcrIssue.TLS
            is SocketTimeoutException,is InterruptedIOException -> CloudOcrIssue.TIMEOUT
            else -> CloudOcrIssue.NETWORK
        }

        internal fun validatedFrameOcrUrl(value: String?): String? =
            value?.trim()?.toHttpUrlOrNull()?.takeIf {
                it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
                    it.query == null && it.fragment == null && it.encodedPath in
                    setOf("/v1/frame-translate","/v1/frame-ocr")
            }?.newBuilder()?.encodedPath("/v1/frame-ocr")?.build()?.toString()

        internal fun hasJpegEnvelope(bytes: ByteArray): Boolean = bytes.size >= 4 &&
            bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
            bytes[bytes.lastIndex-1] == 0xff.toByte() && bytes.last() == 0xd9.toByte()

        internal fun parseCloudLabels(payload: String, script: OcrScript): List<CloudOcrLabel>? {
            if (payload.length > MAX_RESPONSE_BYTES) return null
            return runCatching {
                val json = JSONObject(payload)
                if (json.optString("source") != script.languageTag || json.optString("target") != "ru") return null
                val items = json.optJSONArray("labels") ?: return null
                if (items.length() > 8) return null
                buildList {
                    for (i in 0 until items.length()) {
                        val label = items.optJSONObject(i) ?: continue
                        val original = cleanLabel(label.optString("original"),400) ?: continue
                        if (!original.any { script.accepts(it) }) continue
                        val translated = cleanLabel(label.optString("translated"),1000) ?: continue
                        if (!translated.any { it in 'А'..'я' || it=='Ё' || it=='ё' }) continue
                        val coords = label.optJSONArray("box")
                        val box = if (coords?.length() == 4) {
                            val v = List(4) { coords.optDouble(it,Double.NaN) }
                            if (v.all { it.isFinite() && it in 0.0..1000.0 && it % 1.0 == 0.0 } &&
                                v[2]>v[0] && v[3]>v[1] && (v[2]-v[0])*(v[3]-v[1]) <= 750000.0
                            ) OcrText(original,(v[0]/1000).toFloat(),(v[1]/1000).toFloat(),(v[2]/1000).toFloat(),(v[3]/1000).toFloat())
                            else null
                        } else null
                        add(CloudOcrLabel(original,translated,box))
                    }
                }
            }.getOrNull()
        }

        private fun cleanLabel(value: String, limit: Int): String? =
            value.trim().takeIf { it.length in 1..limit && it.none { c ->
                (c.isISOControl() && c != '\n' && c != '\t') || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069'
            } }
    }
}

data class CloudOcrLabel(val original: String,val translated: String,val box: OcrText?)
