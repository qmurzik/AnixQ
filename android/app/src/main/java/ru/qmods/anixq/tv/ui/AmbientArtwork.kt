package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import ru.qmods.anixq.tv.data.Detail
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Title
import kotlin.math.min
import kotlin.math.roundToInt

internal data class AmbientArtworkChoice(val wide: String?, val poster: String?)

/** Only actual wide metadata counts as backdrop; a different thumbnail URL is still a portrait. */
internal fun ambientArtworkChoice(title: Title, detail: Detail?): AmbientArtworkChoice {
    val matching = detail?.takeIf { it.title.id == title.id && it.title.slug == title.slug }
    val posterCandidates = listOf(matching?.title?.cover, title.cover, matching?.title?.coverThumb, title.coverThumb)
        .filterNotNull().filter { it.isNotBlank() }
    val wide = matching?.background?.takeIf { it.isNotBlank() && it !in posterCandidates && !it.contains("/placeholders/") }
    return AmbientArtworkChoice(wide, posterCandidates.firstOrNull())
}

/** Decode visible pixel size plus modest zoom headroom, capped by the device budget. */
internal fun ambientArtworkDecodeSize(widthPx: Int, heightPx: Int, weak: Boolean, animated: Boolean): Pair<Int, Int> {
    val w = widthPx.coerceAtLeast(1)
    val h = heightPx.coerceAtLeast(1)
    val capW = if (weak) 1920f else 3840f
    val capH = if (weak) 1080f else 2160f
    val factor = min(if (animated) 1.15f else 1f, min(capW / w, capH / h))
    return (w * factor).roundToInt().coerceIn(1, capW.toInt()) to (h * factor).roundToInt().coerceIn(1, capH.toInt())
}

/** Shared photo/video fallback. No new sources or live media requests: use detail metadata and cover URLs. */
@Composable
internal fun AmbientTitleArtwork(title: Title, animated: Boolean) {
    val detail by produceState(TitleCache.detail[title.slug] ?: Spotlight.cached(title.slug), title.slug) {
        val cached = TitleCache.detail[title.slug] ?: Spotlight.cached(title.slug)
        value = cached ?: Spotlight.get(title.slug)
    }
    val choice = ambientArtworkChoice(title, detail)
    var failedWide by remember(choice.wide) { mutableStateOf(false) }
    var loadedWide by remember(choice.wide) { mutableStateOf(false) }
    val weak = Store.weakDevice
    val fallback = C.bg
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val dimensions = with(density) { maxWidth.roundToPx() to maxHeight.roundToPx() }
        val decodeSize = remember(dimensions, weak, animated) {
            ambientArtworkDecodeSize(dimensions.first, dimensions.second, weak, animated)
        }
        val poster = choice.poster
        // Intentionally soft canvas behind a sharp, correctly proportioned poster.
        if (poster != null && !loadedWide) {
            Ambient(poster, Modifier.fillMaxSize(), alpha = .62f)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                listOf(fallback.copy(alpha = .80f), Color.Transparent, fallback.copy(alpha = .72f)))))
            Cover(poster, Modifier.align(Alignment.Center).fillMaxHeight(.88f).fillMaxWidth(.65f),
                contentScale = ContentScale.Fit,
                decodeSize = ambientArtworkDecodeSize(
                    (dimensions.first * .65f).roundToInt(), (dimensions.second * .88f).roundToInt(), weak, animated))
        }
        val wide = choice.wide
        if (wide != null && !failedWide) {
            Cover(wide, Modifier.fillMaxSize(), decodeSize = decodeSize, onError = { failedWide = true; loadedWide = false }, onSuccess = { loadedWide = true })
        }
    }
}
