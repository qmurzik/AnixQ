package ru.qmods.anixq.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.WatchEntry

/** One menu per screen, outside recycled lazy row cards. Short OK still resumes playback. */
@Composable
internal fun rememberContinueMenu(nav: Nav, onRemoved: (WatchEntry) -> Unit = {}): (WatchEntry) -> Unit {
    var selected by remember { mutableStateOf<WatchEntry?>(null) }
    selected?.let { entry ->
        ChoiceDialog(
            title = entry.title.title,
            choices = listOf(
                Choice("Открыть страницу тайтла"),
                Choice("Убрать из «Продолжить просмотр»", hint = "Позиция и просмотренные серии сохранятся"),
                Choice("Отмена")
            ),
            onDismiss = { selected = null }
        ) { index ->
            selected = null
            when (index) {
                0 -> nav.open(entry.title)
                1 -> { Store.removeFromHistory(entry.title.id); onRemoved(entry) }
                else -> Unit
            }
        }
    }
    return { selected = it }
}
