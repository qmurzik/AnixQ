package ru.qmods.anixq.mobile.data

import org.json.JSONObject
import ru.qmods.anixq.tv.data.int
import ru.qmods.anixq.tv.data.str
import java.text.Normalizer
import java.util.Locale

/** Resolve headlines by the identities explicitly referenced by a news article, never by broad search. */
internal object NewsTitleNames {
    data class Key(val type: String, val id: Int)
    data class Ref(val key: Key, val name: String? = null, val russian: String? = null, val aliases: List<String> = emptyList())
    private val tags = Regex("""\[(anime|manga|ranobe)=(\d+)]""", RegexOption.IGNORE_CASE)
    private val taggedLabels = Regex("""\[(anime|manga|ranobe)=(\d+)]([\s\S]*?)\[/\1]""", RegexOption.IGNORE_CASE)
    private val quotes = Regex("«([^»]+)»|“([^”]+)”|\"([^\"]+)\"")
    private val cyrillic = Regex("[А-Яа-яЁё]")
    private val latin = Regex("[A-Za-z]")
    private val seasonContext = Regex("""сезон|продолжен|франшиз|част[ьи]|сиквел""", RegexOption.IGNORE_CASE)
    private val seasonTail = Regex("""(?i)\s+(?:season\s*\d+|\d+(?:st|nd|rd|th)?\s+season|part\s*\d+|\d+|ii|iii|iv|v)(?:\s+(?:part\s*\d+|season\s*\d+))*\s*$""")
    private val russianTail = Regex("""(?:[.\s]+часть\s*\d+|\s+\d+|\s+ii|\s+iii|\s+iv|\s+v|\s+\d+[-–]й\s+сезон)\s*$""", RegexOption.IGNORE_CASE)
    private val words = Regex("""[^\p{L}\p{N}]+""")
    private fun normalize(value: String) = words.replace(Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace('ё', 'е'), " ").trim()
    private fun ru(value: String?) = value?.trim()?.takeIf { it.isNotBlank() && cyrillic.containsMatchIn(it) }
    private fun quoted(match: MatchResult) = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()
    private fun wantsRussian(value: String) = !cyrillic.containsMatchIn(value) && (latin.containsMatchIn(value) || value.any { it.code in 0x3040..0x9fff })
    fun fromRow(type: String, row: JSONObject): Ref? {
        val id = row.int("id")?.takeIf { it in 1..99_999_999 } ?: return null
        if (type !in setOf("anime", "manga", "ranobe")) return null
        return Ref(Key(type, id), row.str("name"), ru(row.str("russian")))
    }
    fun references(linkedType: String?, linked: JSONObject?, body: String): List<Ref> {
        val primary = linked?.let { fromRow(linkedType.orEmpty().lowercase(Locale.ROOT), it) }
        val refs = tags.findAll(body).mapNotNull {
            val id = it.groupValues[2].toIntOrNull()?.takeIf { id -> id in 1..99_999_999 } ?: return@mapNotNull null
            Ref(Key(it.groupValues[1].lowercase(Locale.ROOT), id))
        }.take(14).toList()
        val labels = taggedLabels.findAll(body).mapNotNull {
            val id = it.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val label = it.groupValues[3].trim().takeIf { text ->
                text.length in 2..400 && !text.contains('[') && wantsRussian(text)
            } ?: return@mapNotNull null
            Key(it.groupValues[1].lowercase(Locale.ROOT), id) to label
        }.groupBy({ it.first }, { it.second })
        return (listOfNotNull(primary) + refs).distinctBy { it.key }.map { it.copy(aliases = labels[it.key].orEmpty()) }
    }
    fun exactUntranslated(headline: String, refs: List<Ref>): Boolean =
        quotes.findAll(headline).map(::quoted).any { value ->
            wantsRussian(value) && refs.none { ref -> ref.russian != null && matches(ref, normalize(value)) }
        }
    private fun matches(ref: Ref, desired: String) = (listOfNotNull(ref.name) + ref.aliases).any { normalize(it) == desired }
    fun mergeRefs(initial: List<Ref>, known: Map<Key, Ref>) = initial.map { original ->
        val fetched = known[original.key]
        Ref(original.key, fetched?.name ?: original.name, fetched?.russian ?: original.russian, original.aliases)
    }

    /** Exact aliases first; context-aware season/franchise roots only after all referenced IDs are considered. */
    fun headline(value: String, refs: List<Ref>): String {
        val context = seasonContext.containsMatchIn(value)
        return quotes.replace(value) { match ->
            val label = quoted(match)
            val desired = normalize(label)
            if (!wantsRussian(label) || desired.isBlank()) return@replace match.value
            val exact = refs.filter { ref -> ref.russian != null && matches(ref, desired) }
                .mapNotNull { it.russian }.distinctBy(::normalize)
            val localized = if (exact.size == 1) exact.single() else if (exact.isNotEmpty()) null else {
                val shortened = label.trim().endsWith("...") || label.trim().endsWith("…")
                val alternatives = refs.mapNotNull { ref ->
                    val original = ref.name ?: return@mapNotNull null
                    val translated = ref.russian ?: return@mapNotNull null
                    val n = normalize(original)
                    if (shortened && desired.length >= 25 && n.startsWith("$desired ")) return@mapNotNull translated
                    if (!context || desired.length < 3) return@mapNotNull null
                    val stripped = seasonTail.replace(original, "").trim()
                    val root = original.substringBefore(':').trim()
                    if (normalize(stripped) == desired || (root != original && normalize(root) == desired)) {
                        var base = translated
                        // A headline already carrying the season number shouldn't read "Title 2 season 2".
                        repeat(3) { base = russianTail.replace(base, "").trim() }
                        if (root != original && normalize(root) == desired) base = base.substringBefore(':').trim()
                        base.takeIf { it.isNotBlank() }
                    } else null
                }.distinctBy(::normalize)
                alternatives.singleOrNull()
            }
            localized?.let { "«$it»" } ?: match.value
        }
    }
    fun related(headline: String, refs: List<Ref>): String? {
        if (!quotes.findAll(headline).map(::quoted).any(::wantsRussian)) return null
        // Show the catalogue name separately if we cannot safely rewrite the editorial headline.
        return refs.firstOrNull()?.russian?.takeIf { !headline.contains(it, ignoreCase = true) }
            ?: refs.mapNotNull { it.russian }.distinctBy(::normalize).singleOrNull()
    }
}
