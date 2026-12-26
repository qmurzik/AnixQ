package ru.qmods.anixq.tv.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.qmods.anixq.tv.data.Profiles
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

internal data class PlayerToolbarSlot(val action: GlassPlayerUtility, val visible: Boolean) {
    val mandatory: Boolean get() = action == GlassPlayerUtility.EPISODES || action == GlassPlayerUtility.MORE
}

/** Glass-only quick row, not playback settings. Missing/malformed prefs cannot hide essential actions. */
internal data class PlayerToolbarLayout private constructor(val slots: List<PlayerToolbarSlot>) {
    fun visibleActions(available: Set<GlassPlayerUtility>): List<GlassPlayerUtility> =
        slots.filter { (it.visible || it.mandatory) && (it.action in available || it.mandatory) }.map { it.action }

    fun toggle(action: GlassPlayerUtility): PlayerToolbarLayout = normalized(slots.map {
        if (it.action == action && !it.mandatory) it.copy(visible = !it.visible) else it
    })

    fun move(action: GlassPlayerUtility, offset: Int): PlayerToolbarLayout {
        val index = slots.indexOfFirst { it.action == action }
        if (index < 0 || offset == 0) return this
        val target = (index + offset.coerceIn(-1, 1)).coerceIn(0, slots.lastIndex)
        if (target == index) return this
        return normalized(slots.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun encode(): String = slots.joinToString(",") { "${it.action.name}:${if (it.visible) 1 else 0}" }

    companion object {
        private val defaultVisible = setOf(GlassPlayerUtility.EPISODES, GlassPlayerUtility.DUB, GlassPlayerUtility.QUALITY,
            GlassPlayerUtility.MORE, GlassPlayerUtility.SOURCE, GlassPlayerUtility.BALANCER,
            GlassPlayerUtility.SKIP_85, GlassPlayerUtility.RESTART)
        fun defaults() = normalized(emptyList())

        fun decode(raw: String?): PlayerToolbarLayout = normalized(raw.orEmpty().split(',').mapNotNull { item ->
            val parts = item.split(':')
            if (parts.size != 2 || parts[1] !in setOf("0", "1")) return@mapNotNull null
            val action = runCatching { GlassPlayerUtility.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
            PlayerToolbarSlot(action, parts[1] == "1")
        })

        private fun normalized(input: List<PlayerToolbarSlot>): PlayerToolbarLayout {
            val unique = input.distinctBy { it.action }.toMutableList()
            // Any actions added by a future version are appended without disturbing user order.
            GlassPlayerUtility.entries.filter { action -> unique.none { it.action == action } }.forEach {
                unique.add(PlayerToolbarSlot(it, it in defaultVisible))
            }
            return PlayerToolbarLayout(unique.map { if (it.mandatory) it.copy(visible = true) else it })
        }
    }
}

/** Local, per-profile storage; not exported with library progress or applied on mobile/legacy modes. */
internal object PlayerToolbarPreferences {
    private const val KEY = "tv.glass.playerToolbar"
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    private fun prefs(context: Context, profileId: String) = context.applicationContext.getSharedPreferences(
        if (profileId == "main") "anixq" else "anixq-$profileId", Context.MODE_PRIVATE)

    fun read(context: Context, profileId: String): PlayerToolbarLayout = PlayerToolbarLayout.decode(
        runCatching { prefs(context, profileId).getString(KEY, null) }.getOrNull())
    fun save(context: Context, profileId: String, layout: PlayerToolbarLayout) {
        prefs(context, profileId).edit().putString(KEY, layout.encode()).apply()
        _revision.value += 1
    }
    fun reset(context: Context, profileId: String) {
        prefs(context, profileId).edit().remove(KEY).apply()
        _revision.value += 1
    }
}

@Composable
internal fun rememberPlayerToolbar(): PlayerToolbarLayout {
    val context = LocalContext.current
    val profile by Profiles.current.collectAsState()
    val revision by PlayerToolbarPreferences.revision.collectAsState()
    val profileId = profile?.id ?: "main"
    return remember(context, profileId, revision) { PlayerToolbarPreferences.read(context, profileId) }
}

private data class ConstructorLabel(val title: String, val hint: String)
private fun constructorLabel(a: GlassPlayerUtility): ConstructorLabel = when (a) {
    GlassPlayerUtility.EPISODES -> ConstructorLabel("Серии", "Открыть список серий")
    GlassPlayerUtility.DUB -> ConstructorLabel("Озвучка", "Если есть несколько вариантов")
    GlassPlayerUtility.QUALITY -> ConstructorLabel("Качество", "Разрешение и плеер")
    GlassPlayerUtility.MORE -> ConstructorLabel("Настройки", "Все действия всегда доступны здесь")
    GlassPlayerUtility.SOURCE -> ConstructorLabel("Источник", "Если есть несколько источников")
    GlassPlayerUtility.BALANCER -> ConstructorLabel("Балансер", "Если доступны разные плееры")
    GlassPlayerUtility.SKIP_85 -> ConstructorLabel("Пропустить 85 секунд", "Когда нет автоматического опенинга")
    GlassPlayerUtility.RESTART -> ConstructorLabel("С начала", "После первой минуты просмотра")
    GlassPlayerUtility.SPEED -> ConstructorLabel("Скорость", "Для встроенного плеера")
    GlassPlayerUtility.SLEEP -> ConstructorLabel("Таймер сна", "Пауза по времени или после серии")
    GlassPlayerUtility.SUBTITLES -> ConstructorLabel("Субтитры", "Если доступны в выбранном видео")
    GlassPlayerUtility.SOUND -> ConstructorLabel("Звук", "Режим обработки звука")
    GlassPlayerUtility.COLOR -> ConstructorLabel("Цвет картинки", "Цветовые профили")
    GlassPlayerUtility.UPSCALE -> ConstructorLabel("Улучшение изображения", "Режим апскейлера")
    GlassPlayerUtility.MARATHON -> ConstructorLabel("Марафон", "Серии подряд без опенингов")
    GlassPlayerUtility.ROOM -> ConstructorLabel("Смотреть вместе", "Комнаты просмотра")
    GlassPlayerUtility.FRAME -> ConstructorLabel("Кадр в заставку", "Для встроенного плеера")
}

private val ConstructorAccent = Color(0xFFB8CFFF)
private val ConstructorMuted = Color(0xFFB2BACC)

/** The same editor opens from Settings and from the player's mandatory Settings action. */
@Composable
internal fun PlayerConstructorDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val profile by Profiles.current.collectAsState()
    val profileId = profile?.id ?: "main"
    val layout = rememberPlayerToolbar()
    val list = rememberLazyListState()
    val requests = remember { GlassPlayerUtility.entries.associateWith { FocusRequester() } }
    var restoreAction by remember { mutableStateOf<GlassPlayerUtility?>(null) }

    fun commit(value: PlayerToolbarLayout) = PlayerToolbarPreferences.save(context, profileId, value)
    LaunchedEffect(profileId) {
        list.scrollToItem(0)
        delay(85)
        runCatching { requests.getValue(layout.slots.first().action).requestFocus() }
    }
    LaunchedEffect(layout, restoreAction) {
        val action = restoreAction ?: return@LaunchedEffect
        val index = layout.slots.indexOfFirst { it.action == action }
        if (index >= 0) {
            // Stable keys preserve the focused item even if it is reordered near a list boundary.
            if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
            delay(45)
            runCatching { requests.getValue(action).requestFocus() }
        }
        restoreAction = null
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .46f)), contentAlignment = Alignment.Center) {
            TvGlassMaterial(Modifier.width((maxWidth * .84f).coerceIn(320.dp, 790.dp))
                .height((maxHeight * .90f).coerceAtMost(490.dp)).testTag("glass-player-constructor"),
                radius = 30.dp, optical = false, strong = true, clear = true) {
                Column(Modifier.fillMaxSize().padding(22.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Конструктор плеера", fontSize = 25.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            val count = layout.slots.count { it.visible }
                            Text("$count быстрых действий · сохранено для профиля", fontSize = 14.sp, color = ConstructorMuted)
                        }
                        ConstructorButton("Сбросить", "glass-player-constructor-reset") {
                            PlayerToolbarPreferences.reset(context, profileId)
                        }
                        ConstructorButton("Готово", "glass-player-constructor-done", primary = true, onClick = onClose)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("↑ ↓ выбрать   ·   ← → переместить   ·   OK показать или скрыть", fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = ConstructorAccent)
                    Text("Серии и настройки остаются всегда. Остальные скрытые действия доступны в настройках плеера.",
                        fontSize = 13.sp, color = ConstructorMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(layout.slots, key = { _, slot -> slot.action.name }) { index, slot ->
                            val label = constructorLabel(slot.action)
                            var focused by remember { mutableStateOf(false) }
                            Surface(
                                onClick = { if (!slot.mandatory) commit(layout.toggle(slot.action)) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                                    .focusRequester(requests.getValue(slot.action))
                                    .onFocusChanged { focused = it.isFocused }
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                                            val next = layout.move(slot.action, if (e.key == Key.DirectionLeft) -1 else 1)
                                            if (next != layout) { restoreAction = slot.action; commit(next) }
                                            true
                                        } else false
                                    }
                                    .semantics { selected = slot.visible }
                                    .testTag("glass-player-constructor-${slot.action.name.lowercase()}").tick(),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                                colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = if (slot.visible) .08f else .025f),
                                    contentColor = Color.White, focusedContainerColor = Color.Transparent, focusedContentColor = Color.White,
                                    pressedContainerColor = Color.Transparent, pressedContentColor = Color.White),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                                border = ClickableSurfaceDefaults.border()) {
                                Box(Modifier.fillMaxWidth()) {
                                    if (focused) TvGlassMaterial(Modifier.matchParentSize(), radius = 14.dp, optical = false, clear = true,
                                        focused = true, readable = true)
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        Text((index + 1).toString().padStart(2, '0'), color = ConstructorMuted, fontSize = 15.sp,
                                            modifier = Modifier.width(28.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(label.title, fontSize = 17.sp, color = Color.White, fontWeight = FontWeight.Medium,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(label.hint, color = ConstructorMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(when { slot.mandatory -> "Всегда"; slot.visible -> "В панели"; else -> "Скрыто" },
                                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                            color = if (slot.visible) ConstructorAccent else ConstructorMuted,
                                            modifier = Modifier.width(87.dp))
                                        Text(if (focused) "← →" else "·", color = if (focused) Color.White else ConstructorMuted,
                                            fontSize = 17.sp, modifier = Modifier.width(40.dp))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Изменения применяются сразу · Назад — закрыть", color = ConstructorMuted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ConstructorButton(label: String, tag: String, primary: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(onClick = onClick, modifier = Modifier.height(45.dp).testTag(tag).tick(),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) ConstructorAccent.copy(alpha = .18f) else Color.White.copy(alpha = .06f),
            contentColor = Color.White, focusedContainerColor = ConstructorAccent, focusedContentColor = Color(0xFF132037),
            pressedContainerColor = ConstructorAccent, pressedContentColor = Color(0xFF132037)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape))) {
        Box(Modifier.padding(horizontal = 16.dp).height(45.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}
