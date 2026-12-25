package ru.qmods.anixq.mobile.ui.cinema

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.tv.data.Title

/** Lumen treats the title like a film credit rather than a metadata form. */
@Composable
internal fun LumenTitleCover(title: Title, backdrop: String?, source: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = 318.dp)) {
        CinemaArt(backdrop ?: title.poster, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            Color.Black.copy(alpha = .34f), Color.Black.copy(alpha = .2f), Color.Black.copy(alpha = .94f)))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().statusBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 128.dp, bottom = 25.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(34.dp, 2.dp).background(Film.ticket))
            Text(source.uppercase(), color = Color.White, fontSize = 11.sp, letterSpacing = 1.7.sp)
            Text(title.title, color = Color.White, fontSize = 36.sp, lineHeight = 39.sp,
                fontWeight = FontWeight.Medium, fontFamily = FontFamily.Serif)
            if (title.meta.isNotBlank()) Text(title.meta, color = Color.White, fontSize = 14.sp)
            title.episodeInfo?.let { Text(it, color = Color.White.copy(alpha = .84f), fontSize = 13.sp) }
        }
    }
}

/** Orbit: both the key art and title remain visible on a phone, even with no backdrop. */
@Composable
internal fun OrbitTitleCover(title: Title, source: String) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = Film.edge, end = Film.edge,
        top = 72.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        Box(Modifier.fillMaxWidth(.33f).widthIn(max = 144.dp).aspectRatio(.70f)
            .clip(RoundedCornerShape(16.dp)).border(1.dp, Film.rule, RoundedCornerShape(16.dp))) {
            CinemaArt(title.poster, Modifier.matchParentSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            CinemaLabel(source.uppercase(), color = Film.ticket)
            Text(title.title, color = Film.paper, fontSize = 24.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
            val facts = listOfNotNull(title.typeLabel, title.year?.toString(), title.age).filter { it.isNotBlank() }
            if (facts.isNotEmpty()) CinemaLabel(facts.joinToString(" · "))
            title.rating?.takeIf { it > 0 }?.let {
                Text("★ %.1f".format(it), Modifier.clip(RoundedCornerShape(8.dp))
                    .background(Film.ticket.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 4.dp),
                    color = Film.paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            title.episodeInfo?.let { CinemaLabel(it) }
        }
    }
}

@Composable
internal fun EditionSegments(choices: List<Pair<String,String>>, selected: String, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Film.edge, vertical = 8.dp)
        .clip(RoundedCornerShape(16.dp)).background(Film.raised).padding(3.dp).selectableGroup()) {
        choices.forEach { (key, label) ->
            val on = key == selected
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(13.dp))
                .background(if (on) Film.ticket else Color.Transparent)
                .selectable(selected = on, role = Role.Tab) { change(key) }
                .padding(horizontal = 2.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (on) Film.ink else Film.paper, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp, lineHeight = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
