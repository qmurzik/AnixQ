package ru.qmods.anixq.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import ru.qmods.anixq.tv.data.Store
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.tv.material3.LocalContentColor
import ru.qmods.anixq.tv.data.DubCompare
import ru.qmods.anixq.tv.data.Episode
import ru.qmods.anixq.tv.data.Title

/**
 * "Какую озвучку выбрать": a card per team — up to which episode, ad-free or Kodik, how fast its episodes come out.
 * OK picks the team for watching. [card] draws a focusable card in the current interface's style.
 */
@Composable
fun DubTable(title: Title, episodes: List<Episode>, selected: Int?, scope: String, accent: Color, muted: Color,
             card: @Composable (onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) -> Unit,
             header: @Composable () -> Unit, onPick: (Int) -> Unit) {
    val rows by produceState<List<DubCompare.Row>?>(null, title.id, episodes.size) { value = runCatching { DubCompare.load(title, episodes) }.getOrDefault(emptyList()) }
    val list = rows?.takeIf { it.size > 1 } ?: return
    val mode by TvAppearance.mode.collectAsState()
    val glass = mode == TvAppearance.Mode.GLASS
    Column(Modifier.padding(bottom = 24.dp)) {
        header()
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(list.take(14), key = { it.team.id }) { r ->
                card({ onPick(r.team.id) }, Modifier.width(if (glass) 274.dp else 250.dp).memo(scope, "dub/${r.team.id}")) {
                    if (glass) GlassDubDetails(r, selected == r.team.id) else Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.team.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (r.team.id == selected) Text("✓", fontSize = 16.sp, color = accent, fontWeight = FontWeight.Bold)
                        }
                        Text(if (r.team.isSubtitles) "субтитры" else "озвучка", fontSize = 11.sp, color = muted)
                        Text(if (r.latestIndex == r.total - 1) "есть все вышедшие серии" else "до серии ${r.latest}", fontSize = 13.sp,
                            color = if (r.latestIndex == r.total - 1) Color(0xFF30D158) else Color(0xFFFF9F0A), modifier = Modifier.padding(top = 8.dp))
                        Text(if (r.adFree) "без рекламы" else "плеер Kodik (реклама)", fontSize = 12.sp, color = if (r.adFree) accent else muted)
                        r.delayLabel?.let { Text("новые серии $it", fontSize = 12.sp, color = muted) }
                    }
                }
            }
        }
    }
}

/** The card is still supplied by the screen, with one focus target and the same OK callback.
 * Never imply that a team has every individual episode merely from the last checked index. */
@Composable
private fun GlassDubDetails(row: DubCompare.Row, picked: Boolean) {
    val ink = LocalContentColor.current
    val motion by TvAppearance.motion.collectAsState()
    val animate = motion == TvAppearance.Motion.FULL || (motion == TvAppearance.Motion.AUTO && !Store.weakDevice)
    val supporting = ink.copy(alpha = .86f)
    val lightInk = ink.luminance() > .5f
    val paleAccent = if (lightInk) Color(0xFFB8CFFF) else Color(0xFF142039)
    val availability = if (lightInk) Color(0xFFBDE4D9) else Color(0xFF195B48)
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(row.team.name, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Crossfade(picked, animationSpec = tween(if (animate) 180 else 0), label = "selectedDub") { selected ->
                Box(Modifier.padding(start = 9.dp).size(28.dp), contentAlignment = Alignment.Center) {
                    if (selected) Box(Modifier.fillMaxSize().background(paleAccent.copy(alpha = .21f), RoundedCornerShape(14.dp))
                        .border(1.dp, paleAccent.copy(alpha = .68f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        Text("✓", fontSize = 18.sp, color = paleAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text(if (row.team.isSubtitles) "СУБТИТРЫ" else "ОЗВУЧКА", fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp, color = supporting)
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = .12f)))
        Text(if (row.latestIndex == row.total - 1) "есть все вышедшие серии" else "до серии ${row.latest}",
            fontSize = 15.sp, fontWeight = FontWeight.Medium,
            color = if (row.latestIndex == row.total - 1) availability else supporting)
        Text(if (row.adFree) "Без рекламы" else "Плеер Kodik (реклама)",
            fontSize = 14.sp, color = if (row.adFree) paleAccent else supporting)
        row.delayLabel?.let { Text("Новые серии $it", fontSize = 13.sp, color = supporting) }
    }
}
