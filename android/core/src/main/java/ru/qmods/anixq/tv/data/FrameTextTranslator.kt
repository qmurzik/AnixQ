package ru.qmods.anixq.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import ru.qmods.anixq.core.BuildConfig
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** Text-only translation for an explicitly enabled, local video OCR session.
 *  Create one instance per player session; no disk persistence, account headers, or frame uploads.
 */
class FrameTextTranslator(
    gatewayUrl: String? = BuildConfig.ANIXQ_FRAME_TRANSLATE_URL,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val transport: Transport? = validatedUrl(gatewayUrl)?.let(::HttpTransport),
) {
    interface Transport {
        suspend fun translate(text: String, source: String): String?
    }

    class RateLimited(val retryAfterMs: Long, val issue:CloudOcrIssue=CloudOcrIssue.LIMIT,val code:String?=null,val status:Int=429) : Exception()
    private class HttpFailure(val status:Int,val code:String?) : Exception()

    private val lock = Mutex()
    private val cache = LinkedHashMap<Pair<String, String>, String>(128, .75f, true)
    private var retryAt = 0L
    var lastDiagnostic:CloudOcrDiagnostic?=null; private set
    val isConfigured: Boolean get() = transport != null

    /**
     * [source] is optional if the source language is unknown (ja/zh/ko only).
     * Returns null on unavailable service, uncertain/no foreign text, or failed translation.
     * Caller's scope must be cancelled on exit, seek, or disabling the feature.
     */
    suspend fun translate(text: String, source: String? = null): String? {
        val normalized = normalize(text) ?: return null
        val language = sourceLanguage(normalized, source) ?: return null
        val client = transport ?: return null
        return lock.withLock {
            val key = language to normalized
            cache[key]?.let { lastDiagnostic=null; return@withLock it }
            if (clock() < retryAt) return@withLock null
            val started=clock()
            fun failure(issue:CloudOcrIssue,status:Int?=null,code:String?=null){
                lastDiagnostic=CloudOcrDiagnostic(issue,status,code,(clock()-started).coerceAtLeast(0))
            }
            val translated = try {
                client.translate(normalized, language)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RateLimited) {
                failure(e.issue,e.status,e.code)
                retryAt = clock() + e.retryAfterMs.coerceIn(5_000, 86_400_000)
                return@withLock null
            } catch(e:HttpFailure) {
                failure(FrameCloudOcrClient.classifyHttp(e.status,e.code),e.status,e.code)
                retryAt=clock()+5_000
                return@withLock null
            } catch (e: Exception) {
                failure(FrameCloudOcrClient.classifyTransport(e))
                retryAt = clock() + 5_000
                return@withLock null
            }
            val result = translated?.trim()?.takeIf {
                it.length in 1..1600 && it != normalized && CYRILLIC.containsMatchIn(it) && !CJK.containsMatchIn(it)
            }
            if (result != null) {
                lastDiagnostic=null
                cache[key] = result
                if (cache.size > 128) cache.remove(cache.keys.first())
            } else {
                // Don't repeatedly send an unusable OCR block to the gateway.
                failure(CloudOcrIssue.BAD_RESPONSE)
                retryAt = clock() + 2_000
            }
            result
        }
    }

    private class HttpTransport(private val url: String) : Transport {
        private val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        override suspend fun translate(text: String, source: String): String? {
            val body = JSONObject().put("text", text).put("source", source).put("target", "ru")
            val request = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            return client.newCall(request).awaitResult { response ->
                val payload = response.body?.source()?.let { source ->
                    source.request(8193)
                    if(source.buffer.size>8192) null else source.readUtf8()
                }
                if(response.code!=200) {
                    val code=FrameCloudOcrClient.knownServerError(payload)
                    if(response.code==429 || response.code==409) throw RateLimited(
                        (response.header("Retry-After")?.toLongOrNull()?.coerceIn(5L,86400L) ?: 60L)*1000,
                        FrameCloudOcrClient.classifyHttp(response.code,code),code,response.code)
                    throw HttpFailure(response.code,code)
                }
                if(payload==null) return@awaitResult null
                val result = JSONObject(payload)
                if (result.optBoolean("translated", false) && result.optString("source") == body.optString("source")
                    && result.optString("target") == "ru") result.optString("text") else null
            }
        }
    }

    companion object {
        private val CJK = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}]")
        private val KANA = Regex("[\\p{IsHiragana}\\p{IsKatakana}]")
        private val HANGUL = Regex("\\p{IsHangul}")
        private val HAN = Regex("\\p{IsHan}")
        private val CYRILLIC = Regex("[А-Яа-яЁё]")
        private val LANGUAGE_CODES = setOf("ja", "zh", "ko")

        private fun validatedUrl(input: String?): String? = input?.trim()?.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null &&
                it.fragment == null && it.encodedPath == "/v1/frame-translate"
        }?.toString()

        internal fun normalize(text: String): String? {
            if (text.length > 2000) return null
            var value = Normalizer.normalize(text, Normalizer.Form.NFC)
                .replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\uFEFF]"), "")
                .replace(Regex("\\s+"), " ").trim()
            // CJK OCR often inserts a newline or spaces between characters. For Japanese/Chinese,
            // join adjacent Han/kana without spaces; preserve Korean word boundaries.
            val eastern = "[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]"
            value = value.replace(Regex("(?<=$eastern) (?=$eastern)"), "")
            return value.takeIf {
                it.codePointCount(0, it.length) in 1..400 &&
                    CJK.containsMatchIn(it) && it.none { c -> c.isISOControl() }
            }
        }

        internal fun sourceLanguage(text: String, hint: String?): String? {
            val normalizedHint = hint?.lowercase()?.substringBefore('-')
            if (normalizedHint != null && normalizedHint != "auto" && normalizedHint !in LANGUAGE_CODES) return null
            // Kana and Hangul are stronger evidence than a generic OCR model hint.
            return when {
                KANA.containsMatchIn(text) -> "ja"
                HANGUL.containsMatchIn(text) -> "ko"
                HAN.containsMatchIn(text) -> normalizedHint?.takeIf { it in LANGUAGE_CODES } ?: "zh"
                else -> null
            }
        }
    }
}
