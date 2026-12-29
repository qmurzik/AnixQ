package ru.qmods.anixq.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import ru.qmods.anixq.core.BuildConfig
import java.text.Normalizer
import java.util.Locale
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

    /** Explicit batch endpoint support. No per-block HTTP fallback when a batch is unavailable. */
    interface BatchTransport : Transport {
        suspend fun translateBatch(texts: List<String>, source: String): List<String>?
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

    /** One request per frame, deduplicating text and sharing the bounded session cache.
     * Results preserve original input indexes; missing/invalid/untranslated entries stay null.
     * Input consists solely of OCR strings; neither a Bitmap nor a video URL can enter this API.
     */
    suspend fun translateBatch(texts: List<String>, source: String): List<String?> = lock.withLock {
        val output = MutableList<String?>(texts.size) { null }
        val language = source.trim().lowercase(Locale.ROOT).substringBefore('-')
        if (texts.isEmpty() || texts.size > MAX_BATCH_ITEMS || language !in LANGUAGE_CODES) return@withLock output
        val pending = LinkedHashMap<String, MutableList<Int>>()
        for ((index, raw) in texts.withIndex()) {
            val label = FrameMenuTranslation.translate(raw, language)
            if (label != null) { output[index] = label; continue }
            val normalized = normalize(raw) ?: continue
            // A selected OCR script controls the one server source. Do not mix detected other scripts into the batch.
            if (sourceLanguage(normalized, language) != language) continue
            val cached = cache[language to normalized]
            if (cached != null) { output[index] = cached; continue }
            pending.getOrPut(normalized) { mutableListOf() }.add(index)
        }
        if (pending.isEmpty()) { lastDiagnostic = null; return@withLock output }
        val client = transport as? BatchTransport
        if (client == null) {
            lastDiagnostic = CloudOcrDiagnostic(CloudOcrIssue.NOT_CONFIGURED)
            return@withLock output
        }
        if (clock() < retryAt) return@withLock output
        // Bound by Unicode code points and keep phrases intact. Oversize entries are not fragmented or sent separately.
        var total = 0
        val requested = pending.keys.filter { value ->
            val count = value.codePointCount(0, value.length)
            if (total + count > MAX_BATCH_CODEPOINTS) false else { total += count; true }
        }
        if (requested.isEmpty()) return@withLock output
        val started = clock()
        fun failure(issue: CloudOcrIssue, status: Int? = null, code: String? = null) {
            lastDiagnostic = CloudOcrDiagnostic(issue, status, code, (clock() - started).coerceAtLeast(0))
        }
        val translated = try {
            client.translateBatch(requested, language)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimited) {
            failure(e.issue, e.status, e.code)
            retryAt = clock() + e.retryAfterMs.coerceIn(5_000, 86_400_000)
            return@withLock output
        } catch (e: HttpFailure) {
            failure(FrameCloudOcrClient.classifyHttp(e.status, e.code), e.status, e.code)
            retryAt = clock() + 5_000
            return@withLock output
        } catch (e: Exception) {
            failure(FrameCloudOcrClient.classifyTransport(e))
            retryAt = clock() + 5_000
            return@withLock output
        }
        if (translated == null || translated.size != requested.size) {
            failure(CloudOcrIssue.BAD_RESPONSE)
            retryAt = clock() + 2_000
            return@withLock output
        }
        var invalid = false
        for ((index, original) in requested.withIndex()) {
            val result = validatedBatchTranslation(translated[index], original)
            if (result == null) { invalid = true; continue }
            val key = language to original
            cache[key] = result
            while (cache.size > CACHE_LIMIT) cache.remove(cache.keys.first())
            pending[original]?.forEach { position -> output[position] = result }
        }
        if (invalid) {
            failure(CloudOcrIssue.BAD_RESPONSE)
            retryAt = clock() + 2_000
        } else lastDiagnostic = null
        output
    }

    private class HttpTransport(private val url: String, private val client: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()) : BatchTransport {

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

        override suspend fun translateBatch(texts: List<String>, source: String): List<String>? {
            val endpoint = url.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/v1/frame-translate-batch")?.build()
                ?: return null
            val body = JSONObject().put("texts", JSONArray(texts)).put("source", source).put("target", "ru")
            val request = Request.Builder().url(endpoint)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            return client.newCall(request).awaitResult { response ->
                val payload = response.body?.source()?.let { src ->
                    src.request(MAX_BATCH_RESPONSE_BYTES + 1L)
                    if (src.buffer.size > MAX_BATCH_RESPONSE_BYTES) null else src.readUtf8()
                }
                if (response.code != 200) {
                    val baseCode = FrameCloudOcrClient.knownServerError(payload)
                    val detail = if (baseCode == "model_output") payload?.let { raw ->
                        runCatching { JSONObject(raw).optString("detail") }.getOrNull()?.takeIf {
                            it in setOf("empty", "tool", "truncated", "format", "schema", "content")
                        }
                    } else null
                    val code = if (detail != null) "$baseCode/$detail" else baseCode
                    val issue = FrameCloudOcrClient.classifyHttp(response.code, baseCode)
                    if (response.code == 429 || response.code == 409) {
                        val seconds = response.header("Retry-After")?.toLongOrNull()?.coerceIn(5L, 86400L)
                            ?: if (issue == CloudOcrIssue.BUSY) 5L else 60L
                        throw RateLimited(seconds * 1000L, issue, code, response.code)
                    }
                    throw HttpFailure(response.code, code)
                }
                payload?.let { parseBatchResponse(it, source, texts.size) }
            }
        }
    }

    companion object {
        private const val MAX_BATCH_ITEMS = 6
        private const val MAX_BATCH_CODEPOINTS = 1000
        private const val MAX_BATCH_RESPONSE_BYTES = 32 * 1024
        private const val CACHE_LIMIT = 128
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

        /** Test-only TLS client injection; URL validation and production request framing remain identical. */
        internal fun withHttpClientForTest(url: String, client: OkHttpClient): FrameTextTranslator =
            FrameTextTranslator(url, transport = validatedUrl(url)?.let { HttpTransport(it, client) })

        /** Strict ordered contract: no coercing numbers, objects, nulls or extra/missing elements. */
        internal fun parseBatchResponse(payload: String, source: String, count: Int): List<String>? {
            if (payload.length > MAX_BATCH_RESPONSE_BYTES || count !in 1..MAX_BATCH_ITEMS) return null
            return runCatching {
                val json = JSONObject(payload)
                if (json.opt("source") != source || json.opt("target") != "ru") return null
                val values = json.optJSONArray("translations") ?: return null
                if (values.length() != count) return null
                (0 until count).map { index -> values.opt(index) as? String ?: return null }
            }.getOrNull()
        }

        internal fun validatedBatchTranslation(text: String?, original: String): String? = text?.trim()?.takeIf {
            it.length in 1..1600 && it != original && CYRILLIC.containsMatchIn(it) && it.none { c ->
                (c.isISOControl() && c != '\n' && c != '\t') || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069'
            }
        }

        internal fun normalize(text: String): String? {
            if (text.length > 2000) return null
            var value = Normalizer.normalize(text, Normalizer.Form.NFC)
                .replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\uFEFF]"), "")
                .replace(Regex("\\s+"), " ").trim()
            // CJK OCR often inserts a newline or spaces between characters. For Japanese/Chinese,
            // join adjacent Han/kana without spaces; preserve Korean word boundaries.
            val eastern = "[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}ー々]"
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
