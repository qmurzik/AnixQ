package ru.qmods.anixq.mobile.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.qmods.anixq.tv.data.int
import ru.qmods.anixq.tv.data.str
import ru.qmods.anixq.tv.data.sources.SourceHttp
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Read-only public Shikimori API. No account, cookies or viewing history is sent. */
internal object AnimeNews {
    enum class Kind(val label: String) {
        ANNOUNCEMENT("Анонс"), DATE("Дата премьеры"), START("Уже вышло"), DELAY("Перенос")
    }
    data class Entry(
        val key: String, val kind: Kind, val headline: String, val detail: String?,
        val at: Long, val source: String, val image: String?,
        val animeIds: List<Int>, val title: String?, val originalName: String?,
        val rawHeadline: String = headline, val nameRefs: List<NewsTitleNames.Ref> = emptyList(),
        val relatedName: String? = null,
    )
    data class Feed(val entries: List<Entry>, val incomplete: Boolean, val cached: Boolean)
    private const val SITE = "https://shikimori.io"
    private const val DAY = 86_400_000L
    private const val TTL = 30 * 60_000L
    private const val RETRY = 2 * 60_000L
    private val http = SourceHttp()
    private val mutex = Mutex()
    private data class Endpoint(val key: String, val path: String, val topic: Boolean)
    private val endpoints = listOf(
        Endpoint("news", "topics?forum=news&limit=30&page=1", true),
        Endpoint("news2", "topics?forum=news&limit=30&page=2", true),
        Endpoint("ongoing", "animes?status=ongoing&order=aired_on&limit=50", false),
        Endpoint("released", "animes?status=released&order=aired_on&limit=50", false)
    )
    private val lastAttempts = mutableMapOf<String, Long>()
    private val quote = Regex("«[^»]*»|“[^”]*”")
    private val announcement = Regex("""(?:анонсирова[\p{L}\p{N}_]*\s+(?:нов[\p{L}\p{N}_]*\s+проект[\p{L}\p{N}_]*|аниме(?:[- ](?:сериал|фильм))?\b|(?:нов[\p{L}\p{N}_]*|\d+[-–]?(?:й|го)?)\s+сезон[\p{L}\p{N}_]*|продолжен[\p{L}\p{N}_]*)|(?:получ[\p{L}\p{N}_]*|объяв[\p{L}\p{N}_]*)[^.]{0,95}(?:продолжен[\p{L}\p{N}_]*|нов[\p{L}\p{N}_]*\s+сезон[\p{L}\p{N}_]*|\d+[-–]?(?:й|го)?\s+сезон[\p{L}\p{N}_]*|(?:аниме[- ]?)?адаптац[\p{L}\p{N}_]*|аниме[- ]фильм[\p{L}\p{N}_]*)|(?:анонс|объявлен[\p{L}\p{N}_]*)\s+(?:аниме\b|нов[\p{L}\p{N}_]*\s+(?:сезон[\p{L}\p{N}_]*|проект[\p{L}\p{N}_]*)|[^.]{0,30}продолжен[\p{L}\p{N}_]*))""", RegexOption.IGNORE_CASE)
    private val date = Regex("""(?:дат[ауы]|месяц[\p{L}\p{N}_]*|сезон[\p{L}\p{N}_]*|срок[\p{L}\p{N}_]*|год[\p{L}\p{N}_]*)\s+(?:премьер[\p{L}\p{N}_]*|показ[\p{L}\p{N}_]*|выход[\p{L}\p{N}_]*|трансляц[\p{L}\p{N}_]*)|(?:премьер[\p{L}\p{N}_]*|показ[\p{L}\p{N}_]*|трансляц[\p{L}\p{N}_]*)\s+(?:(?:аниме|фильма|сериала)\s+)?(?:состо[\p{L}\p{N}_]*|начн[\p{L}\p{N}_]*|запланир[\p{L}\p{N}_]*|возобнов[\p{L}\p{N}_]*)""", RegexOption.IGNORE_CASE)
    private val delay = Regex("""(?:(?:премьер[\p{L}\p{N}_]*|выход[\p{L}\p{N}_]*|показ[\p{L}\p{N}_]*|трансляц[\p{L}\p{N}_]*|аниме)\s+(?:перенес[\p{L}\p{N}_]*|отлож[\p{L}\p{N}_]*|приостан[\p{L}\p{N}_]*|отмен[\p{L}\p{N}_]*)|(?:перенос[\p{L}\p{N}_]*|задержк[\p{L}\p{N}_]*|отмен[\p{L}\p{N}_]*)\s+(?:премьер[\p{L}\p{N}_]*|выход[\p{L}\p{N}_]*|показ[\p{L}\p{N}_]*|аниме\b|трансляц[\p{L}\p{N}_]*)|возобнов[\p{L}\p{N}_]*\s+(?:показ[\p{L}\p{N}_]*|трансляц[\p{L}\p{N}_]*))""", RegexOption.IGNORE_CASE)
    private val start = Regex("""(?:старт[\p{L}\p{N}_]*|начал[ао]сь|начался|начат[\p{L}\p{N}_]*)\s+(?:показ[\p{L}\p{N}_]*|трансляц[\p{L}\p{N}_]*)|(?:аниме|фильм)\s+(?:выш[её]л[\p{L}\p{N}_]*|стартова[\p{L}\p{N}_]*)|перв[\p{L}\p{N}_]*\s+сери[\p{L}\p{N}_]*\s+вышл[\p{L}\p{N}_]*""", RegexOption.IGNORE_CASE)
    private val timing = Regex("""(?:\d{1,2}\s+(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)(?:\s+20\d{2})?|(?:в\s+)?(?:январе|феврале|марте|апреле|мае|июне|июле|августе|сентябре|октябре|ноябре|декабре|зимой|весной|летом|осенью)(?:\s+20\d{2})?|20\d{2}\s*(?:год[\p{L}\p{N}_]*)?)""", RegexOption.IGNORE_CASE)
    private val animeTag = Regex("""\[anime=(\d+)]""", RegexOption.IGNORE_CASE)
    private val tags = Regex("""\[/?[a-z_]+(?:=[^\]]*)?]""", RegexOption.IGNORE_CASE)
    private val bold = Regex("""\[b]([\s\S]*?)\[/b]""", RegexOption.IGNORE_CASE)
    private fun plain(text: String) = tags.replace(text, "").replace(Regex("\\s+"), " ").trim()
    private fun outsideTitle(text: String) = quote.replace(text, " ").replace(Regex("\\s+"), " ").trim()
    private fun classify(text: String): Kind? = when {
        delay.containsMatchIn(text) -> Kind.DELAY
        announcement.containsMatchIn(text) -> Kind.ANNOUNCEMENT
        date.containsMatchIn(text) -> Kind.DATE
        start.containsMatchIn(text) -> Kind.START
        else -> null
    }
    private fun animeId(value: Int?) = value?.takeIf { it in 1..99_999_999 }
    private fun apiUrl(raw: String?, path: String): String? {
        val value = raw ?: return null
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val resolved = if (!uri.isAbsolute && value.startsWith("/") && !value.startsWith("//")) URI(SITE).resolve(uri) else uri
        if (resolved.scheme != "https" || resolved.userInfo != null || resolved.port != -1 ||
            resolved.host !in setOf("shikimori.io", "shikimori.one", "shikimori.org") ||
            !resolved.path.orEmpty().startsWith(path)) return null
        // Canonicalize old hostnames, preserve escaped paths and query.
        return SITE + resolved.rawPath + (resolved.rawQuery?.let { "?$it" } ?: "")
    }
    private fun image(row: JSONObject?): String? {
        val img = row?.optJSONObject("image") ?: return null
        return sequenceOf(img.str("preview"), img.str("original")).mapNotNull {
            if (it.containsMissing()) null else apiUrl(it, "/uploads/") ?: apiUrl(it, "/system/")
        }.firstOrNull()
    }
    private fun String?.containsMissing() = this.isNullOrBlank() || this.contains("missing", true)
    internal fun parseMillis(value: String?): Long? {
        if (value == null) return null
        val fixed = value.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        return listOf("yyyy-MM-dd'T'HH:mm:ss.SSSZ", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd").firstNotNullOfOrNull {
            runCatching {
                val f = SimpleDateFormat(it, Locale.ROOT).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
                val p = java.text.ParsePosition(0)
                f.parse(fixed, p)?.time?.takeIf { p.index == fixed.length }
            }.getOrNull()
        }
    }
    internal fun parseTopic(row: JSONObject, now: Long): Entry? {
        if (row.str("type") != "Topics::NewsTopic") return null
        val id = row.int("id")?.takeIf { it > 0 } ?: return null
        val headline = row.str("topic_title")?.take(400) ?: return null
        val body = row.str("body").orEmpty().take(18000)
        val linked = row.optJSONObject("linked")
        val linkedAnime = row.str("linked_type") == "Anime"
        val refs = animeTag.findAll(body).mapNotNull { animeId(it.groupValues[1].toIntOrNull()) }.distinct().take(8).toList()
        val ids = (listOfNotNull(animeId(linked?.int("id")).takeIf { linkedAnime }) + refs).distinct()
        if (ids.isEmpty()) return null
        val subject = outsideTitle(headline)
        if (Regex("""\b(?:слух[\p{L}]*|фейк[\p{L}]*|опроверг[\p{L}]*|не\s+анонсирова[\p{L}]*)\b""", RegexOption.IGNORE_CASE).containsMatchIn(subject)) return null
        // A purely visual post is excluded, even if the body repeats a known premiere date.
        // Franchise roundups with a generic headline can qualify only via emphasized concrete milestones.
        val evidence = bold.findAll(body).map { outsideTitle(plain(it.groupValues[1])) }.toList()
        val kind = classify(subject) ?: if (subject.contains("подробност", true)) evidence.firstNotNullOfOrNull { classify(it) } else null
        if (kind == null) return null
        if (!linkedAnime && row.str("linked_type") != null && kind != Kind.ANNOUNCEMENT) return null
        if (!linkedAnime && row.str("linked_type") != null && !subject.contains("аниме", true)) return null
        val at = parseMillis(row.str("created_at"))?.takeIf { it in (now - 30 * DAY)..now } ?: return null
        val source = apiUrl(row.str("url"), "/forum/news/") ?: "$SITE/forum/news/$id"
        val ru = linked?.str("russian")
        val name = linked?.str("name")
        val nameRefs = NewsTitleNames.references(row.str("linked_type"), linked, body)
        val display = NewsTitleNames.headline(headline, nameRefs)
        val dateText = if (kind == Kind.START || kind == Kind.DELAY) null else
            (evidence + body.lineSequence().take(6).map { outsideTitle(plain(it)) }.toList()).filter { date.containsMatchIn(it) }.flatMap { timing.findAll(it).map { hit -> hit.value }.toList() }.distinct().take(3)
                .takeIf { it.isNotEmpty() }?.joinToString(" · ")
        return Entry("topic:$id", kind, display, dateText?.let { "Срок премьеры: $it" }, at,
            source, image(linked), ids, if (linkedAnime) ru ?: name else null, name.takeIf { linkedAnime },
            rawHeadline = headline, nameRefs = nameRefs, relatedName = NewsTitleNames.related(display, nameRefs))
    }
    internal fun parsePremiere(row: JSONObject, now: Long): Entry? {
        val id = animeId(row.int("id")) ?: return null
        val kind = row.str("kind")
        if (kind !in setOf("tv", "movie", "ona", "ova", "tv_special")) return null
        val status = row.str("status")
        if (status != "released" && (status != "ongoing" || (row.int("episodes_aired") ?: 0) < 1)) return null
        val at = parseMillis(row.str("aired_on"))?.takeIf { it in (now - 14 * DAY)..now } ?: return null
        val title = row.str("russian") ?: row.str("name") ?: return null
        val type = if (kind == "movie") "Премьера фильма" else "Старт показа"
        return Entry("premiere:$id", Kind.START, title, "$type · по данным Шикимори", at,
            apiUrl(row.str("url"), "/animes/") ?: "$SITE/animes/$id", image(row), listOf(id), title, row.str("name"))
    }
    internal fun parseRows(raw: String, topics: Boolean, now: Long): List<Entry> {
        val a = JSONArray(raw)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull {
            if (topics) parseTopic(it, now) else parsePremiere(it, now)
        }
    }
    internal fun merge(entries: List<Entry>): List<Entry> {
        val sorted = entries.distinctBy { it.key }.sortedByDescending { it.at }
        // If an editorial post already reports the start, suppress its catalogue duplicate.
        val editorialStarts = sorted.filter { it.kind == Kind.START && it.key.startsWith("topic:") }.flatMap { it.animeIds }.toSet()
        return sorted.filterNot { it.key.startsWith("premiere:") && it.animeIds.any { id -> id in editorialStarts } }
    }
    private var lastNameLookup = 0L

    /** Batched catalogue lookups for references in headlines only; cached separately from news. */
    private suspend fun localize(context: Context, entries: List<Entry>, now: Long, canFetch: Boolean): List<Entry> {
        val prefs = context.applicationContext.getSharedPreferences("anime_news_names_v1", Context.MODE_PRIVATE)
        val known = mutableMapOf<NewsTitleNames.Key, NewsTitleNames.Ref>()
        val refresh = mutableSetOf<NewsTitleNames.Key>()
        fun key(k: NewsTitleNames.Key) = "${k.type}:${k.id}"
        val unresolved = entries.filter { NewsTitleNames.exactUntranslated(it.rawHeadline, it.nameRefs) }
        for (ref in unresolved.flatMap { it.nameRefs }.distinctBy { it.key }) {
            val k = key(ref.key)
            val saved = prefs.getString(k, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val cached = saved?.let { NewsTitleNames.fromRow(ref.key.type, it) }
            if (cached?.key == ref.key) known[ref.key] = cached
            val ttl = if (cached?.russian == null) 12 * 60 * 60_000L else 7 * DAY
            if (saved == null || now - prefs.getLong(k + "_at", 0) >= ttl) refresh.add(ref.key)
        }
        if (canFetch && refresh.isNotEmpty() && now - lastNameLookup >= RETRY) {
            lastNameLookup = now
            for ((type, keys) in refresh.take(100).groupBy { it.type }) {
                val path = when (type) { "anime" -> "animes"; "manga" -> "mangas"; "ranobe" -> "ranobe"; else -> continue }
                for (chunk in keys.chunked(50)) {
                    try {
                        val ids = chunk.joinToString(",") { it.id.toString() }
                        val reply = http.request("$SITE/api/$path?ids=$ids&limit=50",
                            mapOf("User-Agent" to "AnixQ", "Accept" to "application/json")).text
                        require(reply.length <= 1_000_000)
                        val data = JSONArray(reply)
                        val edit = prefs.edit()
                        for (i in 0 until data.length()) {
                            val row = data.optJSONObject(i) ?: continue
                            val ref = NewsTitleNames.fromRow(type, row) ?: continue
                            if (ref.key !in chunk) continue
                            known[ref.key] = ref
                            val k = key(ref.key)
                            edit.putString(k, JSONObject().put("id", ref.key.id)
                                .put("name", ref.name ?: JSONObject.NULL).put("russian", ref.russian ?: JSONObject.NULL).toString())
                                .putLong(k + "_at", now)
                        }
                        // Empty responses or missing IDs are not cached as successful lookups.
                        edit.apply()
                    } catch (ex: CancellationException) { throw ex }
                    catch (_: Exception) { /* Optional localization must not break the news feed. */ }
                }
            }
            val stamps = prefs.all.entries.filter { it.key.endsWith("_at") && it.value is Long }.sortedByDescending { it.value as Long }
            val trim = prefs.edit()
            for ((i, entry) in stamps.withIndex()) {
                if (i >= 350 || now - (entry.value as Long) > 30 * DAY)
                    trim.remove(entry.key).remove(entry.key.removeSuffix("_at"))
            }
            trim.apply()
        }
        return entries.map { entry ->
            if (entry.nameRefs.isEmpty()) return@map entry
            val refs = NewsTitleNames.mergeRefs(entry.nameRefs, known)
            val display = NewsTitleNames.headline(entry.rawHeadline, refs)
            entry.copy(headline = display, relatedName = NewsTitleNames.related(display, refs))
        }
    }
    suspend fun load(context: Context, force: Boolean = false): Feed = mutex.withLock {
        withContext(Dispatchers.IO) {
            val prefs = context.applicationContext.getSharedPreferences("anime_news_v1", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            var incomplete = false
            var cached = false
            val all = mutableListOf<Entry>()
            for (endpoint in endpoints) {
                val last = prefs.getLong(endpoint.key + "_at", 0)
                val raw = prefs.getString(endpoint.key, null)
                val shouldFetch = (force || raw == null || now - last >= TTL) &&
                    now - (lastAttempts[endpoint.key] ?: 0L) >= RETRY
                if (shouldFetch) {
                    lastAttempts[endpoint.key] = now
                    try {
                        val response = http.request("$SITE/api/${endpoint.path}", mapOf("User-Agent" to "AnixQ", "Accept" to "application/json")).text
                        require(response.length <= 3_000_000)
                        val rows = parseRows(response, endpoint.topic, now)
                        prefs.edit().putString(endpoint.key, response).putLong(endpoint.key + "_at", now).apply()
                        all.addAll(rows)
                        continue
                    } catch (ex: CancellationException) { throw ex }
                    catch (_: Exception) { incomplete = true }
                }
                if (raw == null) { incomplete = true; continue }
                cached = cached || now - last >= TTL
                if (now - last >= TTL) incomplete = true
                try { all.addAll(parseRows(raw, endpoint.topic, now)) } catch (_: Exception) { incomplete = true }
            }
            Feed(merge(localize(context, all, now, !incomplete)), incomplete, cached)
        }
    }
}
