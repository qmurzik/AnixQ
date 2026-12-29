package ru.qmods.anixq.tv.data

import android.util.Base64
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

/** Explicit opt-in only, separate from the text-only translator. No account credentials or disk cache. */
class FrameCloudOcrClient(gatewayUrl: String? = BuildConfig.ANIXQ_FRAME_TRANSLATE_URL) {
    private val url = validatedFrameOcrUrl(gatewayUrl)
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()
    private var retryAt = 0L
    val isConfigured: Boolean get() = url != null
    val isRateLimited: Boolean get() = android.os.SystemClock.elapsedRealtime() < retryAt

    /** A null return means request failed/unavailable, empty labels mean no relevant text. */
    suspend fun recognize(jpeg: ByteArray, script: OcrScript): List<CloudOcrLabel>? {
        val endpoint = url ?: return null
        if (script !in setOf(OcrScript.JAPANESE,OcrScript.CHINESE,OcrScript.KOREAN) ||
            jpeg.size !in 4..MAX_FRAME_BYTES || !hasJpegEnvelope(jpeg) || isRateLimited
        ) return null
        val body = JSONObject().put("image",Base64.encodeToString(jpeg,Base64.NO_WRAP))
            .put("source",script.languageTag).put("target","ru")
        val request = Request.Builder().url(endpoint).header("Accept","application/json")
            .header("Cache-Control","no-store")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        return try {
            client.newCall(request).awaitResult { response ->
                if (response.code == 429) {
                    retryAt = android.os.SystemClock.elapsedRealtime() +
                        (response.header("Retry-After")?.toLongOrNull()?.coerceIn(5,3600) ?: 60) * 1000L
                    return@awaitResult null
                }
                if (!response.isSuccessful || response.body == null) return@awaitResult null
                val payload = response.body!!.source().let { src ->
                    src.request(MAX_RESPONSE_BYTES+1L)
                    if (src.buffer.size > MAX_RESPONSE_BYTES) return@awaitResult null
                    src.readUtf8()
                }
                parseCloudLabels(payload,script)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_FRAME_BYTES = 180 * 1024
        private const val MAX_RESPONSE_BYTES = 16 * 1024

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
