package ru.qmods.anixq.mobile.ui

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.R
import ru.qmods.anixq.mobile.ui.liquid.GlassBackdrop
import ru.qmods.anixq.mobile.ui.liquid.GlassSurface

@Composable
internal fun LiquidWelcome(nav: Nav, done: () -> Unit) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val start = { done() }
    val sync = { done(); nav.push(SyncRoute) }
    val login = { done(); nav.push(LibLoginRoute) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.bg).statusBarsPadding().navigationBarsPadding()) {
        var footerPixels by remember { mutableIntStateOf(0) }
        val actualFooter = with(LocalDensity.current) { footerPixels.toDp() }
        // In landscape, or with large accessibility text, keep all actions reachable by scrolling.
        val inline = maxHeight < 440.dp || LocalDensity.current.fontScale > 1.55f
        GlassBackdrop(content = {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(24.dp))
                if (orbit) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                        .background(Brush.horizontalGradient(listOf(Pal.card, Pal.pink.copy(alpha = .17f)))).padding(17.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(52.dp).clip(RoundedCornerShape(17.dp)))
                        Column {
                            Text("AnixQ", fontSize = 29.sp, fontWeight = FontWeight.SemiBold, color = Pal.text)
                            Text("Кино всегда с собой", fontSize = 14.sp, color = Pal.muted)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.width(32.dp).height(2.dp).background(Pal.pink))
                            Text("ВАШ ДОМАШНИЙ КИНОТЕАТР", fontSize = 10.sp, letterSpacing = 1.5.sp, color = Pal.pink)
                        }
                        Text("AnixQ", fontSize = 56.sp, lineHeight = 60.sp, fontFamily = FontFamily.Serif, color = Pal.text)
                        Text("От телефона до большого экрана. Продолжайте с того же кадра.", fontSize = 17.sp, color = Pal.muted)
                    }
                }
                Spacer(Modifier.height(18.dp))
                WelcomeFeature(Icons.Default.PlayArrow, "Смотреть в своём темпе", "Пропускайте опенинги и сохраняйте серии офлайн.")
                WelcomeFeature(Icons.Default.Tv, "Перенести серию на ТВ", "Телефон станет пультом. Позиция просмотра сохранится.")
                WelcomeFeature(Icons.Default.Bookmarks, "Собрать свою медиатеку", "Списки, оценки и рекомендации Shikimori в одном месте.")
                if (inline) WelcomeActions(start, sync, login)
                Spacer(Modifier.height(if (inline) 20.dp else (if (footerPixels > 0) actualFooter else 178.dp) + 24.dp))
            }
        }, overlay = {
            if (!inline) GlassSurface(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth().onSizeChanged { footerPixels = it.height }, radius = if (orbit) 26.dp else 13.dp) {
                WelcomeActions(start, sync, login)
            }
        }, active = !inline)
    }
}

@Composable
private fun WelcomeActions(start: () -> Unit, sync: () -> Unit, login: () -> Unit) {
    val orbit = Looks.design == Looks.Design.ORBIT
    Column(Modifier.fillMaxWidth().padding(10.dp)) {
        Button(onClick = start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(if (orbit) 24.dp else 9.dp)) { Text("Начать без входа") }
        TextButton(onClick = sync, modifier = Modifier.fillMaxWidth()) { Text("Синхронизировать устройства") }
        TextButton(onClick = login, modifier = Modifier.fillMaxWidth()) { Text("Войти в AnimeLib") }
    }
}

@Composable
private fun WelcomeFeature(icon: ImageVector, label: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Pal.card), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Pal.pink, modifier = Modifier.size(21.dp))
        }
        Column {
            Text(label, fontWeight = FontWeight.SemiBold, color = Pal.text)
            Text(detail, color = Pal.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
