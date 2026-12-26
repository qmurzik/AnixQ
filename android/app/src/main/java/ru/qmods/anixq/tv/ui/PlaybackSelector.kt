package ru.qmods.anixq.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import ru.qmods.anixq.tv.data.*

/** Each TV field has one focus target; dialogs contain only values for that field. */
@Composable
fun PlaybackSelector(options: List<TeamOption>, selectedId: Int?, onSelect: (TeamOption) -> Unit) {
    val selected = options.firstOrNull { it.team.id == selectedId } ?: options.firstOrNull() ?: return
    val sources = PlaybackChoices.sources(options)
    val balancers = PlaybackChoices.balancers(options, selected)
    val dubs = PlaybackChoices.dubs(options, selected)
    var picker by remember { mutableStateOf<String?>(null) }
    val mode by TvAppearance.mode.collectAsState()
    val glass = mode == TvAppearance.Mode.GLASS
    Row(Modifier.fillMaxWidth().testTag("tv-playback-selector").padding(top = if (glass) 18.dp else 14.dp), horizontalArrangement = Arrangement.spacedBy(if (glass) 14.dp else 10.dp)) {
        PlaybackField("Источник", selected.sourceLabel, sources.size > 1, Modifier.weight(1f).testTag("playback-source")) { picker = "source" }
        PlaybackField("Балансер", selected.balancerLabel, balancers.size > 1, Modifier.weight(1f).testTag("playback-balancer")) { picker = "balancer" }
        PlaybackField("Озвучка", selected.dubLabel, dubs.size > 1, Modifier.weight(1.5f).testTag("playback-dub")) { picker = "dub" }
    }
    when(picker) {
        "source" -> ChoiceDialog("Источник", sources.map { Choice(it.label, it.key == selected.source, "Доступно: ${it.count}") }, { picker = null }) { i ->
            picker = null; PlaybackChoices.chooseSource(options, selected, sources[i].key)?.let(onSelect)
        }
        "balancer" -> ChoiceDialog("Балансер", balancers.map { Choice(it.label, it.key == selected.balancerKey, "Доступно: ${it.count}") }, { picker = null }) { i ->
            picker = null; PlaybackChoices.chooseBalancer(options, selected, balancers[i].key)?.let(onSelect)
        }
        "dub" -> ChoiceDialog("Озвучка", dubs.map { Choice(it.dubLabel, it.team.id == selected.team.id, if (it.team.isSubtitles) "Субтитры" else null) }, { picker = null }) { i ->
            picker = null; onSelect(dubs[i])
        }
    }
}

@Composable
private fun PlaybackField(label: String, value: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val mode by TvAppearance.mode.collectAsState()
    if (mode == TvAppearance.Mode.GLASS) {
        // Keep the focus node + click from Focusable, and let the shared glass style
        // supply the material. The read-only single-option fields deliberately have
        // no focus ring or dropdown indicator so D-pad never lands on a dead end.
        if (enabled) Focusable(onClick = onClick, modifier = modifier, radius = 20.dp,
            scale = 1.025f, container = C.card) {
            GlassPlaybackValue(label, value, enabled = true, modifier = Modifier.fillMaxWidth())
        } else TvGlassMaterial(modifier = modifier, radius = 20.dp, clear = true) {
            GlassPlaybackValue(label, value, enabled = false, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    if (enabled) Focusable(onClick = onClick, modifier = modifier, radius = 14.dp, scale = 1.025f, container = C.card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, color = C.muted, fontSize = 12.sp)
            Text(value, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else Column(modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, color = C.muted, fontSize = 12.sp)
        Text(value, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GlassPlaybackValue(label: String, value: String, enabled: Boolean, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    val motion by TvAppearance.motion.collectAsState()
    val animate = motion == TvAppearance.Motion.FULL || (motion == TvAppearance.Motion.AUTO && !Store.weakDevice)
    Column(modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = ink.copy(alpha = .80f), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (enabled) Icon(Icons.Rounded.ExpandMore, null, tint = ink.copy(alpha = .86f),
                modifier = Modifier.size(19.dp))
            else Spacer(Modifier.size(19.dp))
        }
        Crossfade(value, animationSpec = tween(if (animate) 190 else 0), label = "playbackField") { current ->
            Text(current, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, maxLines = 1,
                color = ink, overflow = TextOverflow.Ellipsis)
        }
    }
}
