package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.ui.cinema.*
import ru.qmods.anixq.mobile.ui.liquid.*

internal enum class PrefSection(val title: String) { APPEARANCE("Внешний вид"), PLAY("Просмотр"), DEVICES("Подключения"), APP("Приложение") }

@Composable internal fun PreferenceFrame(liquid: Boolean, section: PrefSection, choose: (PrefSection) -> Unit,
                                          back: () -> Unit, body: @Composable () -> Unit) {
    if (!liquid) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            TopBar("Настройки", back)
            body()
        }
        return
    }
    var toolbarHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val scroll = key(section) { rememberScrollState() }
    GlassBackdrop(Modifier.fillMaxSize().background(Film.canvas), content = {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(
            top = with(density) { toolbarHeight.toDp() },
            bottom = 22.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        )) { body() }
    }, overlay = {
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { toolbarHeight = it.height }
            .statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 5.dp)) {
            GlassSurface(Modifier.fillMaxWidth(), radius = 25.dp) {
                Column(Modifier.fillMaxWidth().padding(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CinemaIcon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", back)
                        CinemaHeading("Настройки", size = 26)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        PrefSection.entries.forEach { item ->
                            val selected = item == section
                            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp))
                                .selectable(selected, role = Role.Tab) { choose(item) }
                                .padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(item.title, Modifier.background(if (selected) Film.ticket else androidx.compose.ui.graphics.Color.Transparent,
                                    RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                                    color = if (selected) Film.ink else Film.paper,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    })
}

@Composable internal fun GlassQualityGroup() {
    val context = LocalContext.current
    val current = GlassPreferences.quality
    Group("Жидкое стекло", "Эффект применяется к плавающим панелям и управлению. Содержимое остаётся резким.") {
        GlassQuality.entries.forEachIndexed { index, value ->
            val (label, hint) = when (value) {
                GlassQuality.AUTO -> "Автоматически" to "Подобрать качество для устройства"
                GlassQuality.HIGH -> "Детально" to "Преломление и более чёткая кромка на совместимых устройствах"
                GlassQuality.ECONOMY -> "Экономно" to "Упрощённая обработка для плавной прокрутки"
                GlassQuality.OFF -> "Без стекла" to "Сплошные панели без оптических эффектов"
            }
            GroupRow(label, hint, value = if (current == value) "Выбран" else null,
                divider = index < GlassQuality.entries.lastIndex) { GlassPreferences.set(context, value) }
        }
    }
}
