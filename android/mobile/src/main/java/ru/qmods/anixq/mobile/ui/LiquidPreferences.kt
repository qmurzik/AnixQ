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
    Group("Жидкое стекло", "Оптика реагирует на цвета живого фона; на Android 13+ работает преломление. В плеере оттенок берётся из сохранённой обложки, а не видеокадров. Содержимое остаётся резким.") {
        GlassQuality.entries.forEachIndexed { index, value ->
            val (label, hint) = when (value) {
                GlassQuality.AUTO -> "Автоматически" to "Подстраивается под фон. При нагреве или экономии батареи упрощает эффекты."
                GlassQuality.HIGH -> "Детально" to "Преломление и более чёткая кромка на совместимых устройствах"
                GlassQuality.ECONOMY -> "Экономно" to "Упрощённая обработка для плавной прокрутки"
                GlassQuality.OFF -> "Без стекла" to "Сплошные панели без оптических эффектов"
            }
            GroupRow(label, hint, value = if (current == value) "Выбран" else null,
                divider = index < GlassQuality.entries.lastIndex) { GlassPreferences.set(context, value) }
        }
    }
}

/** Both selections are saved independently. A preview illustrates arrangement, not a fake screenshot. */
@Composable internal fun AppearanceChoices() {
    Group("Дизайн приложения", "Настройте стиль всех экранов, включая медиатеку, расписание, пульт и загрузки.") {
        Looks.Design.entries.forEach { d ->
            val selected = Looks.interfaceMode == Looks.Interface.CINEMA && Looks.design == d
            val tone = if (d == Looks.Design.LUMEN) androidx.compose.ui.graphics.Color(0xFFD9A774) else androidx.compose.ui.graphics.Color(0xFF8DE9C5)
            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                Looks.chooseDesign(d)
                if (Looks.interfaceMode != Looks.Interface.CINEMA) Looks.setInterface(Looks.Interface.CINEMA)
            }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(64.dp, 76.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (d == Looks.Design.LUMEN) androidx.compose.ui.graphics.Color(0xFF15121A)
                        else androidx.compose.ui.graphics.Color(0xFF251E2E))) {
                    Column(Modifier.fillMaxSize().padding(7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (d == Looks.Design.LUMEN) {
                            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(4.dp))
                                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tone, tone.copy(alpha=.13f)))))
                        } else {
                            Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tone.copy(alpha=.6f)))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.fillMaxWidth().height(5.dp).background(tone.copy(alpha=.75f)))
                                    Box(Modifier.fillMaxWidth(.7f).height(5.dp).background(tone.copy(alpha=.32f)))
                                }
                            }
                            repeat(2) { Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(3.dp)).background(tone.copy(alpha=.20f))) }
                        }
                        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(tone))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = Pal.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(d.subtitle, color = Pal.muted, fontSize = 13.sp, lineHeight = 17.sp)
                }
                androidx.compose.material3.RadioButton(selected, onClick = null)
            }
        }
        GroupRow("Классический", "Резервный интерфейс", value = if (Looks.interfaceMode == Looks.Interface.CLASSIC) "Выбран" else null,
            divider = false) { Looks.setInterface(Looks.Interface.CLASSIC) }
    }
    Group("Управление плеером", "Выбирайте независимо от дизайна приложения.") {
        Looks.PlayerStyle.entries.forEach { style ->
            val selected = Looks.playerStyle == style
            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { Looks.choosePlayerStyle(style) }
                .padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val color = if (style == Looks.PlayerStyle.LUMEN) androidx.compose.ui.graphics.Color(0xFFD9A774) else androidx.compose.ui.graphics.Color(0xFF8DE9C5)
                Box(Modifier.size(90.dp, 51.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color(0xFF252131))) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(6.dp).fillMaxWidth().height(2.dp).background(color))
                    if (style == Looks.PlayerStyle.ORBIT) {
                        Column(Modifier.align(Alignment.CenterEnd).padding(end=7.dp).size(13.dp,35.dp)
                            .clip(RoundedCornerShape(7.dp)).background(color.copy(alpha=.23f)),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                            repeat(3) { Box(Modifier.size(4.dp).background(color, androidx.compose.foundation.shape.CircleShape)) }
                        }
                    } else Row(Modifier.align(Alignment.BottomCenter).padding(start=8.dp,end=8.dp,bottom=10.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(4) { Box(Modifier.size(4.dp).background(color, androidx.compose.foundation.shape.CircleShape)) }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(style.title, color = Pal.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(style.subtitle, color = Pal.muted, fontSize = 13.sp, lineHeight = 17.sp)
                }
                androidx.compose.material3.RadioButton(selected, onClick = null)
            }
        }
        if (Looks.playerStyle == Looks.PlayerStyle.ORBIT) {
            GroupRow("Рукоять слева", "Переместить панель Orbit под левую руку",
                trailing = { androidx.compose.material3.Switch(Looks.playerLeftHanded, { Looks.choosePlayerLeftHanded(it) }) },
                divider = false, onClick = { Looks.choosePlayerLeftHanded(!Looks.playerLeftHanded) })
        }
    }
}
