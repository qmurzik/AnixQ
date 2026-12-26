package ru.qmods.anixq.tv.ui.panorama

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import ru.qmods.anixq.tv.data.Title
import ru.qmods.anixq.tv.data.WatchEntry
import ru.qmods.anixq.tv.data.playbackSourceLabel
import ru.qmods.anixq.tv.ui.*
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

/**
 * Aperture's secondary pages use small editorial mastheads instead of another
 * navigation rail or a wall of boxes. Only artwork is sampled by CinemaArtwork;
 * labels, controls and cards remain razor sharp in its foreground.
 */
@Composable
internal fun ApertureMasthead(
    title: String, subtitle: String, artwork: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val ink = P.bg
    CinemaArtwork(
        modifier.fillMaxWidth().heightIn(min = 120.dp),
        optical = artwork != null,
        art = {
            Box(Modifier.matchParentSize().background(ink))
            if (!artwork.isNullOrBlank()) {
                Crossfade(artwork, animationSpec = tween(motionMillis(220)), modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(.56f), label = "aperture-heading-art") { url ->
                    Cover(url, Modifier.fillMaxSize())
                }
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to ink, .40f to ink, .75f to ink.copy(alpha = .64f), 1f to ink.copy(alpha = .42f))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, 1f to ink)))
            }
        },
        overlay = {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = P.ink, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                        if (subtitle.isNotBlank()) Text(subtitle, color = P.muted, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    TvGlassMaterial(radius = 22.dp, optical = artwork != null, clear = true) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 7.dp)) { PClock() }
                    }
                }
                actions()
            }
        }
    )
}

@Composable
internal fun ApertureStats(values: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        values.forEachIndexed { index, (value, label) ->
            if (index != 0) Box(Modifier.height(38.dp).width(1.dp).background(P.line.copy(alpha = .5f)))
            Column(Modifier.weight(1f)) {
                Text(value, color = P.ink, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(label, color = P.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Film-strip history card; no glass texture is applied to media itself. */
@Composable
internal fun ApertureHistoryCard(
    entry: WatchEntry, left: Int?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier,
) {
    val finished = entry.progress > .92
    val caption = when {
        finished && left == 0 -> "Ждём новую серию"
        finished -> "Следующая серия"
        else -> "Серия ${entry.ep} · ${fmt(entry.pos)} / ${fmt(entry.dur)}"
    }
    PSurface(onClick, modifier.fillMaxWidth(), onLongClick = onLongClick, radius = 14.dp, artCard = true) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(P.panel)) {
            Cover(entry.title.poster, Modifier.fillMaxSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, .32f to Color.Black.copy(alpha = .16f), 1f to Color.Black.copy(alpha = .92f))))
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 15.dp)) {
                Text(entry.title.title, color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(caption, color = Color.White.copy(alpha = .92f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                Box(Modifier.fillMaxWidth().padding(top = 9.dp).height(3.dp).background(Color.White.copy(alpha = .27f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(entry.progress.toFloat().coerceIn(0f,1f)).background(Color.White))
                }
            }
        }
    }
}

/**
 * A D-pad keyboard with its own vertically scrollable region. All keys and
 * actions stay usable on compact TV viewports without shrinking touch targets
 * to fit; the results grid remains independent and retains the normal cards.
 */
@Composable
internal fun ApertureSearchPanels(
    query: String, latin: Boolean, source: String, busy: Boolean, corrected: String?, error: String?,
    results: List<Title>, popular: List<Title>, recent: List<String>, hasVoice: Boolean,
    onQuery: (String) -> Unit, onLatin: () -> Unit, onSource: (String) -> Unit, onVoice: () -> Unit, onOpen: (Title) -> Unit,
) {
    val shown = if (query.trim().length < 2) popular else results
    BoxWithConstraints(Modifier.fillMaxSize().testTag("panorama-search")) {
        val compact = maxWidth < 850.dp
        val keyboardWidth = (maxWidth * (if (compact) .43f else .36f)).coerceIn(260.dp, 430.dp)
        Row(Modifier.fillMaxSize().padding(start = if (compact) 26.dp else 48.dp, end = if (compact) 26.dp else 48.dp)) {
            Column(Modifier.width(keyboardWidth).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 3.dp, end = 20.dp, top = 22.dp, bottom = 30.dp)) {
                Text("Поиск", color = P.ink, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                TvGlassMaterial(Modifier.fillMaxWidth().padding(top = 17.dp), radius = 26.dp, optical = false, clear = true) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(24.dp), tint = P.muted)
                        Text(query.ifBlank { "Название аниме…" }, color = if (query.isBlank()) P.muted else P.ink, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 18.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tvCatalogSources.forEach { key -> PButton(playbackSourceLabel(key), selected = source == key) { onSource(key) } }
                }
                val rows = if (latin) listOf("abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890")
                    else listOf("абвгде", "ёжзийк", "лмнопр", "стуфхц", "чшщъыь", "эюя123", "4567890")
                rows.forEachIndexed { row, chars ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        chars.forEachIndexed { col, ch ->
                            ApertureKey(ch.toString(), modifier = Modifier.weight(1f).memo("panorama:search", "key/$row/$col", initial = row == 0 && col == 0)) { onQuery(query + ch) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ApertureKey("Пробел", Icons.Rounded.SpaceBar, Modifier.weight(1f)) { onQuery(query + " ") }
                    ApertureKey("Стереть", Icons.AutoMirrored.Rounded.Backspace, Modifier.weight(1f)) { onQuery(query.dropLast(1)) }
                    ApertureKey(if (latin) "РУС" else "ENG", modifier = Modifier.weight(1f), textSize = 14) { onLatin() }
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasVoice) PButton("Голос", Icons.Rounded.Mic, onClick = onVoice)
                    PButton("Очистить") { onQuery("") }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(P.line.copy(alpha = .45f)))
            LazyVerticalGrid(columns = GridCells.Adaptive(if (compact) 115.dp else 142.dp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(start = 24.dp, end = 2.dp, top = 28.dp, bottom = 42.dp),
                horizontalArrangement = Arrangement.spacedBy(17.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "search-header") {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(when { busy -> "Ищем…"; query.trim().length < 2 -> "Сейчас смотрят"; else -> "Результаты · ${results.size}" },
                                color = P.ink, fontSize = 27.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            PClock()
                        }
                        corrected?.let { Text("По запросу «$it»", color = P.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp)) }
                        if (query.isBlank() && recent.isNotEmpty()) {
                            Text("Недавние запросы", color = P.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 15.dp))
                            Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                recent.take(4).forEach { q -> PButton(q) { onQuery(q) } }
                            }
                        }
                    }
                }
                items(shown, key = { it.id }) { title ->
                    PPoster(title, { onOpen(title) }, Modifier.memo("panorama:search", "result/${title.id}"), width = null)
                }
                if (!busy && query.trim().length >= 2 && shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    PMessage(if (error != null) "Поиск недоступен" else "Не удалось найти аниме", error ?: "Попробуйте другое название или другой каталог.")
                }
            }
        }
    }
}

/** Keyboard glyphs use a lightweight solid focus surface; no optical work per key. */
@Composable
private fun ApertureKey(label: String, icon: ImageVector? = null, modifier: Modifier = Modifier, textSize: Int = 19, onClick: () -> Unit) {
    PSurface(onClick, modifier.height(43.dp).semantics { contentDescription = label }, radius = 9.dp, artCard = true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, Modifier.size(22.dp))
            else Text(label, fontSize = textSize.sp, fontWeight = FontWeight.Medium)
        }
    }
}
