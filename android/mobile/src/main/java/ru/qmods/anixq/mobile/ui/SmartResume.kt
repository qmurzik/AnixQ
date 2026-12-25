package ru.qmods.anixq.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.WatchEntry

/** Describes the stored session, not a promise that the next episode has the same dub. */
internal data class SmartResume(val episode: String, val choice: String?, val action: String, val openTitle: Boolean)

internal fun savedEpisodeIndex(episodes: List<Episode>, entry: WatchEntry, sameCatalog: Boolean) =
    ContinueRules.index(episodes, { it.id }, { it.number }, entry.episodeId, entry.ep, sameCatalog)

internal fun followingEpisode(episodes: List<Episode>, current: Int, watched: (Episode) -> Boolean) =
    ContinueRules.following(episodes, current, { it.number }, { watched(it) })

internal fun WatchEntry.smartResume(): SmartResume {
    val number = ep.trim().takeIf { it.isNotEmpty() }
    val label = number?.let { "Серия $it" } ?: "Последний просмотр"
    // Unknown source is deliberately unnamed (the generic core label defaults to AnimeLib).
    val source = when (playbackSource.lowercase(java.util.Locale.ROOT)) {
        "yummy" -> "YummyAnime"; "animego" -> "AnimeGO"; "shiki" -> "Шикимори"
        "anilibria" -> "AniLibria"; "animelib" -> "AnimeLib"; else -> null
    }
    val choice = listOfNotNull(teamName.trim().takeIf(String::isNotEmpty), source).distinct()
        .joinToString(" · ").takeIf(String::isNotEmpty)
    if (!ContinueRules.finished(pos, dur)) {
        val time = ContinueRules.remaining(pos, dur)
            ?: pos.takeIf { it.isFinite() && it > 0 }?.let { "с ${fmt(it)}" }
        return SmartResume(listOfNotNull(label, time).joinToString(" · "), choice, "Продолжить", false)
    }

    // Only already-loaded lists are used on the homescreen. Verify the download title before
    // consulting its id-keyed episode list. Title counts/air dates aren't evidence of an episode.
    val episodes = TitleCache.episodes[title.slug] ?: Downloads.items.value.values
        .firstOrNull { it.title.id == title.id && it.title.slug == title.slug }
        ?.let { Downloads.episodes(title.id) }.orEmpty()
    val current = savedEpisodeIndex(episodes, this, true)
    val next = followingEpisode(episodes, current) { Store.isWatched(title, it.number) }
    val nextLabel = episodes.getOrNull(next)?.number?.takeIf(String::isNotBlank)
    return SmartResume("$label · просмотрено", choice,
        if (nextLabel == null) "К списку серий" else "Далее · серия $nextLabel", nextLabel == null)
}

internal fun Nav.continueFrom(entry: WatchEntry, info: SmartResume = entry.smartResume()) {
    // Resume route revalidates against fresh sync + current actual catalog and handles downloads.
    if (info.openTitle) open(entry.title) else play(PlayerRoute(entry.title, resume = true))
}

@Composable
internal fun SmartResumeDetails(info: SmartResume, color: Color) {
    Text(info.episode, color = color, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    info.choice?.let { Text(it, color = color, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
