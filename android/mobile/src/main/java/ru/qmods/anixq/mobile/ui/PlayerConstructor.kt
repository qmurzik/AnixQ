package ru.qmods.anixq.mobile.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

private fun dockKey(orbit: Boolean) = if (orbit) "player_dock_orbit_v1" else "player_dock_lumen_v1"

@Composable
internal fun rememberPlayerDock(orbit: Boolean): PlayerDockSpec {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("looks", Context.MODE_PRIVATE) }
    val key = dockKey(orbit)
    fun read() = PlayerDockSpec.decode(prefs.getString(key, null), orbit)
    var result by remember(prefs, key) { mutableStateOf(read()) }
    DisposableEffect(prefs, key) {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key || changed == null) result = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        result = read()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    return result
}

internal val DockAction.icon: ImageVector get() = when (this) {
    DockAction.EPISODES -> Icons.Default.ViewList
    DockAction.VOICE -> Icons.Default.GraphicEq
    DockAction.NEXT -> Icons.Default.SkipNext
    DockAction.PREVIOUS -> Icons.Default.SkipPrevious
    DockAction.BACK_10 -> Icons.Default.Replay10
    DockAction.FORWARD_10 -> Icons.Default.Forward10
    DockAction.QUALITY -> Icons.Default.HighQuality
    DockAction.SUBTITLES -> Icons.Default.ClosedCaption
    DockAction.SPEED -> Icons.Default.Speed
    DockAction.SLEEP -> Icons.Default.Bedtime
    DockAction.SCALE -> Icons.Default.ZoomOutMap
    DockAction.LOCK -> Icons.Default.Lock
    DockAction.PIP -> Icons.Default.PictureInPictureAlt
    DockAction.TV -> Icons.Default.Tv
    DockAction.ROOM -> Icons.Default.Groups
    DockAction.SOURCE -> Icons.Default.Layers
    DockAction.BALANCER -> Icons.Default.Tune
    DockAction.AV -> Icons.Default.Equalizer
}

@Composable fun PlayerConstructorGroup() {
    val orbit = Looks.playerStyle == Looks.PlayerStyle.ORBIT
    val name = Looks.playerStyle.title
    val context = LocalContext.current
    val spec = rememberPlayerDock(orbit)
    var expanded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable(orbit) { mutableStateOf(false) }
    val save: (PlayerDockSpec) -> Unit = { next ->
        context.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putString(dockKey(orbit), next.encode()).apply()
    }
    Group("Конструктор плеера", if (expanded) "Изменения сохраняются для $name. Если места мало, последние кнопки доступны в меню действий. Назад, пауза, перемотка и полный экран остаются всегда." else null) {
        GroupRow("Быстрые действия · $name", "Состав, порядок и расположение", value = if (expanded) "Свернуть" else "Настроить",
            divider = expanded) { expanded = !expanded }
        if (expanded) {
            DockPreview(orbit, spec, Looks.playerLeftHanded)
            if (orbit) GroupRow("Расположение рукояти", value = if (Looks.playerLeftHanded) "Слева" else "Справа") {
                Looks.choosePlayerLeftHanded(!Looks.playerLeftHanded)
            } else GroupRow("Кнопки на шкале", value = if (spec.leading) "Перед временем" else "После времени") {
                save(spec.copy(leading = !spec.leading))
            }
            spec.slots.forEachIndexed { i, action ->
                key(action) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i+1}. ${action.label}", Modifier.weight(1f), color = Pal.text, fontSize = 14.sp)
                        EditorButton(Icons.Default.KeyboardArrowUp, "Выше: ${action.label}", i > 0) { save(spec.move(action,-1)) }
                        EditorButton(Icons.Default.KeyboardArrowDown, "Ниже: ${action.label}", i < spec.slots.lastIndex) { save(spec.move(action,1)) }
                        EditorButton(Icons.Default.Close, "Убрать: ${action.label}") { save(spec.remove(action)) }
                    }
                }
            }
            if (spec.slots.size < PlayerDockSpec.MAX) {
                GroupRow(if (picking) "Скрыть список действий" else "Добавить действие",
                    value = "${spec.slots.size}/${PlayerDockSpec.MAX}", icon = Icons.Default.Add) { picking = !picking }
                if (picking) DockAction.entries.filterNot { it in spec.slots }.forEach { action ->
                    GroupRow(action.label, icon = action.icon) { save(spec.add(action)); picking = false }
                }
            }
            SavedDockVariants(orbit, spec) { restored ->
                save(restored)
                if (orbit) Looks.choosePlayerLeftHanded(restored.leading)
            }
            GroupRow("Вернуть стандартную раскладку", subtitle = "Только $name", divider = false) {
                save(PlayerDockSpec.defaults(orbit))
                if (orbit) Looks.choosePlayerLeftHanded(false)
                picking = false
            }
        }
    }
}

/** Three explicit snapshots per player. Editing or restoring one never mutates the other saved variants. */
@Composable private fun SavedDockVariants(orbit: Boolean, spec: PlayerDockSpec, restore: (PlayerDockSpec) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("looks", Context.MODE_PRIVATE) }
    var editing by rememberSaveable(orbit) { mutableStateOf(false) }
    val active = if (orbit) spec.copy(leading = Looks.playerLeftHanded) else spec
    GroupRow("Мои раскладки", "Три варианта для ${if (orbit) "Orbit" else "Lumen"}",
        value = if (editing) "Свернуть" else "Открыть") { editing = !editing }
    if (editing) repeat(3) { index ->
        val key = "${dockKey(orbit)}_saved_$index"
        var raw by remember(key) { mutableStateOf(prefs.getString(key, null)) }
        val saved = raw?.let { PlayerDockSpec.decode(it, orbit) }
        val name = "Вариант ${index+1}"
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(name, fontSize = 15.sp, color = Pal.text)
                Text(saved?.slots?.joinToString(" · ") { it.label }?.ifEmpty { "Минимум кнопок" }
                    ?: "Свободно", fontSize = 12.sp, color = Pal.muted)
            }
            if (saved != null) EditorButton(Icons.Default.Check, "Применить: $name", active != saved) { restore(saved) }
            EditorButton(Icons.Default.Save, if (saved != null) "Перезаписать: $name" else "Сохранить: $name",
                active != saved) {
                val encoded = active.encode()
                prefs.edit().putString(key, encoded).apply()
                raw = encoded
            }
        }
    }
}

@Composable private fun EditorButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, label, Modifier.size(19.dp), tint = if (enabled) Pal.text else Pal.faint.copy(alpha = .45f))
    }
}

@Composable private fun DockPreview(orbit: Boolean, spec: PlayerDockSpec, left: Boolean) {
    val tint = if (orbit) Color(0xFF9CF0D2) else Color(0xFFF3CEA4)
    val label = if (orbit) "Orbit" else "Lumen"
    val summary = spec.slots.joinToString { it.label }.ifEmpty { "нет дополнительных кнопок" }
    val side = if (orbit) { if (left) "рукоять слева" else "рукоять справа" }
        else if (spec.leading) "до шкалы" else "после шкалы"
    val glyph: @Composable (ImageVector) -> Unit = { Icon(it, null, Modifier.padding(2.dp).size(14.dp), tint = tint) }
    Box(Modifier.fillMaxWidth().padding(12.dp).height(170.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF272637), Color(0xFF101017), tint.copy(alpha=.30f))))
        .clearAndSetSemantics { contentDescription = "Предпросмотр $label, $side: $summary" }.padding(10.dp)) {
        Text("ПРЕДПРОСМОТР   /   ${label.uppercase()}", Modifier.align(Alignment.TopStart),
            color = tint, fontSize = 10.sp, letterSpacing = 1.sp)
        if (orbit) Column(Modifier.align(if(left) Alignment.CenterStart else Alignment.CenterEnd)
            .background(Color.Black.copy(alpha=.48f), RoundedCornerShape(12.dp)).padding(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val first = spec.slots.take(1)
            first.forEach { glyph(it.icon) }
            glyph(Icons.Default.PlayArrow)
            spec.slots.drop(1).forEach { glyph(it.icon) }
        }
        Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter), verticalAlignment = Alignment.CenterVertically) {
            if (!orbit) { glyph(Icons.Default.PlayArrow); if (spec.leading) spec.slots.forEach { glyph(it.icon) } }
            Box(Modifier.weight(1f).padding(horizontal = 5.dp).height(3.dp).background(tint.copy(alpha=.25f))) {
                Box(Modifier.fillMaxWidth(.37f).fillMaxHeight().background(tint))
            }
            if (!orbit && !spec.leading) spec.slots.forEach { glyph(it.icon) }
            glyph(Icons.Default.Fullscreen)
        }
    }
}
