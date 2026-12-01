package ru.qmods.anixq.mobile.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.data.sources.SourceIds
import java.util.concurrent.ConcurrentHashMap

/** Phone policy for automatic watch records and history surfaces. */
internal object PlaybackHistory {
    private const val RETRY_MS = 60 * 1000L
    @Volatile private var prefs: SharedPreferences? = null
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val retryAt = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(4)
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("playback_metadata", Context.MODE_PRIVATE)
    }

    fun canRecord(title: Title): Boolean {
        val cards = Store.catalogAliases(title) + title
        if (cards.any { cached(it) == false || ratingPolicy(it) == false }) return false
        return SourceIds.isYummy(title.slug) || cards.any {
            cached(it) == true || ratingPolicy(it) == true || prefs?.getBoolean("rating:${it.slug}", false) == true
        }
    }

    fun lastEntry(title: Title) = Store.lastEntry(title)?.takeIf { canRecord(title) }

    fun entries(): List<ru.qmods.anixq.tv.data.WatchEntry> = buildList {
        Store.history.sortedByDescending { it.at }.forEach { entry ->
            if (canRecord(entry.title)) {
                val aliases = Store.catalogAliases(entry.title).map { it.slug }.toSet()
                if (none { it.title.slug in aliases }) add(entry)
            }
        }
    }

    fun continueEntries() = entries().take(20)

    internal fun permitsGenres(genres: List<String>): Boolean? {
        if (genres.any { it.trim().equals("Хентай", true) || it.trim().equals("Hentai", true) }) return false
        return true.takeIf { genres.any(String::isNotBlank) }
    }

    private fun ratingPolicy(title: Title): Boolean? =
        when (title.age?.trim()?.uppercase(java.util.Locale.ROOT)?.replace('_', '-')) {
            "RX", "R-X" -> false
            "G", "PG", "PG-13", "R-17", "0+", "6+", "12+", "13+", "16+" -> true
            else -> null
        }

    private fun cached(title: Title): Boolean? = when (prefs?.getString(title.slug, null)) {
        "allow" -> true
        "hide" -> false
        else -> null
    }

    fun remember(title: Title, genres: List<String>) {
        if (SourceIds.isYummy(title.slug)) return
        val allowed = if (ratingPolicy(title) == false) false else permitsGenres(genres) ?: return
        val previous = cached(title)
        if (previous == allowed || previous == false) return
        prefs?.edit()?.putString(title.slug, if (allowed) "allow" else "hide")?.apply()
        changes.update { it + 1 }
    }

    suspend fun classify(
        title: Title,
        loadDetail: suspend (String) -> Detail = Api::detail,
        loadShikiDetail: suspend (Int) -> Detail = AnimeSources.shiki::detail,
    ) {
        if (SourceIds.isYummy(title.slug) || cached(title) != null) return
        val now = System.currentTimeMillis()
        if ((retryAt[title.slug] ?: 0) > now || !pending.add(title.slug)) return
        try {
            slots.withPermit {
                val detail = fetchDetail(5_000) { loadDetail(title.slug) }
                if (detail != null) {
                    val card = title.copy(age = detail.title.age ?: title.age)
                    remember(card, detail.genres)
                    if (cached(title) == null && ratingPolicy(card) == true) rememberRating(title)
                }
                if (cached(title) == null && !SourceIds.isShiki(title.slug)) {
                    val id = SourceIds.shikiId(title)
                    if (id != null) {
                        val fallback = fetchDetail(5_000) { loadShikiDetail(id) }
                            ?.takeIf { AnimeSources.sameCatalogTitle(title, it.title) }
                        if (fallback != null) {
                            val rating = ratingPolicy(fallback.title)
                            // An explicit exclusion takes precedence across matching catalog cards.
                            if (rating == false || permitsGenres(fallback.genres) == false) {
                                remember(title.copy(age = fallback.title.age), fallback.genres)
                            } else if (rating == true) {
                                rememberRating(title)
                            }
                        }
                    }
                }
            }
            if (cached(title) == null) retryAt[title.slug] = now + RETRY_MS
        } finally {
            pending.remove(title.slug)
        }
    }

    private fun rememberRating(title: Title) {
        val storage = prefs ?: return
        val key = "rating:${title.slug}"
        if (storage.getBoolean(key, false)) return
        storage.edit().putBoolean(key, true).apply()
        changes.update { it + 1 }
    }

    private suspend fun fetchDetail(timeout: Long, load: suspend () -> Detail): Detail? = try {
        withTimeoutOrNull(timeout) { load() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun classifyHistory() = coroutineScope {
        val titles = Store.history.sortedByDescending { it.at }.map { it.title }.distinctBy { it.slug }
        for (batch in titles.chunked(4)) batch.map { async { classify(it) } }.awaitAll()
    }
}
