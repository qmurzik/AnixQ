package ru.qmods.anixq.mobile.ui
import ru.qmods.anixq.tv.data.Remote

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import ru.qmods.anixq.tv.data.Store

@Composable
internal fun LiquidRemote(nav: Nav, tv: TvNow?, online: Boolean, send: (String, JSONObject) -> Unit) {
    val ctx = LocalContext.current
    val channel = Remote.available
    val pairedLabel = if (!channel) "Подключение устройств" else if (online) "Канал подключён" else "Ожидание связи"
    val orbit = Looks.design == Looks.Design.ORBIT
    // Independent destinations keep a one-handed transport short; A is a continuous programme.
    var panel by rememberSaveable { mutableStateOf(0) }
    val section = if (channel) panel else 2
    SecondaryGlassFrame("Пульт", pairedLabel, nav::pop, {
        if(!ru.qmods.anixq.tv.data.AnixqId.bound) IconButton(onClick = { scanWindowsRemote(ctx) }) { Icon(Icons.Default.QrCodeScanner, "Подключить пульт Windows по QR-коду", tint = Pal.text) }
    }) { inset ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = inset, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (orbit && channel) {
                LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(0 to "Эфир", 1 to "Очередь", 2 to "Устройства")) { (index, name) ->
                        SecondaryChoice(name, section == index) { panel = index }
                    }
                }
            }
            if(channel && ru.qmods.anixq.tv.data.AnixqId.active) AccountDevicePicker()
            if (channel && tv != null && (!orbit || section == 0)) RemoteTransport(nav, tv, send)
            if ((!channel || tv == null) && (!orbit || section == 0 || !channel)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(if (orbit) 24.dp else 8.dp))
                    .background(Pal.card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Tv, null, tint = Pal.pink)
                    Text(if (!channel) "Подключите телевизор" else "На телевизоре пока тихо", fontSize = 20.sp,
                        fontFamily = if (orbit) FontFamily.Default else FontFamily.Serif, color = Pal.text)
                    Text(if (!channel) "Войдите в один аккаунт на обоих устройствах или выберите «Взять вход с телевизора» в настройках."
                         else "Откройте тайтл на телефоне и нажмите «На ТВ».", color = Pal.muted)
                    if (!channel) TextButton(onClick = { nav.push(SettingsRoute) }) { Text("Открыть настройки") }
                }
            }
            if (channel) {
                val showQueue = !orbit || section == 1
                if (showQueue) Box(Modifier.padding(horizontal = 16.dp)) { TvSearchBar() }
                // EveningQueue owns pending picks in remember. A tab switch must not clear them.
                Column(if (showQueue) Modifier else Modifier.height(0.dp).clipToBounds().clearAndSetSemantics {}) {
                    EveningQueue(nav, tv)
                }
            }
            if (!orbit || section == 2) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Связанные устройства", fontSize = 19.sp, color = Pal.text,
                        fontFamily = if (orbit) FontFamily.Default else FontFamily.Serif)
                    if(!ru.qmods.anixq.tv.data.AnixqId.bound) OutlinedButton(onClick = { scanWindowsRemote(ctx) }) {
                        Icon(Icons.Default.QrCodeScanner, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Пульт Windows по QR")
                    }
                    PhonePeers(nav)
                }
            }
        }
    }
}

@Composable
private fun RemoteTransport(nav: Nav, tv: TvNow, send: (String, JSONObject) -> Unit) {
    var drag by remember(tv.title.id, tv.episodeId, tv.device) { mutableStateOf<Float?>(null) }
    val position = drag?.toDouble() ?: tv.pos
    val orbit = Looks.design == Looks.Design.ORBIT
    var advanced by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(if (orbit) 24.dp else 8.dp)).background(if (orbit) Pal.card else Pal.bg)
        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { nav.open(tv.title) }.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PosterImage(tv.title.thumb, Modifier.width(if (orbit) 44.dp else 68.dp), if (orbit) 14.dp else 5.dp)
            Column(Modifier.weight(1f)) {
                Text(tv.device, fontSize = 12.sp, color = Pal.pink)
                Text(tv.title.title, fontWeight = FontWeight.SemiBold, fontFamily = if (orbit) FontFamily.Default else FontFamily.Serif, fontSize = if (orbit) 18.sp else 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Pal.text)
                Text(listOf("Серия ${tv.ep}", tv.team).filter(String::isNotBlank).joinToString(" · "), fontSize = 13.sp, color = Pal.muted)
            }
        }
        if (tv.dur > 0) {
            Slider(value = (position / tv.dur).toFloat().coerceIn(0f, 1f), onValueChange = { drag = (it * tv.dur).toFloat() },
                onValueChangeFinished = { drag?.let { send("seekTo", JSONObject().put("to", it.toDouble())) }; drag = null })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(position), color = Pal.muted, fontSize = 12.sp); Text(fmt(tv.dur), color = Pal.muted, fontSize = 12.sp)
            }
        }
        // On A keep the primary actions in a low editorial strip; B gives the thumb a central transport.
        @Composable fun toggle() {
            FilledIconButton(onClick = { send("toggle", JSONObject()) }, modifier = Modifier.size(if (orbit) 56.dp else 48.dp)) {
                Icon(if (tv.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (tv.playing) "Пауза" else "Воспроизвести", Modifier.size(26.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (!orbit) toggle()
            RemoteKey(Icons.Default.Replay10, "Назад на 10 секунд") { send("seek", JSONObject().put("by", -10)) }
            if (orbit) toggle()
            RemoteKey(Icons.Default.Forward10, "Вперёд на 10 секунд") { send("seek", JSONObject().put("by", 10)) }
            if (!orbit) RemoteKey(Icons.Default.Stop, "Остановить воспроизведение") { send("stop", JSONObject()) }
        }
        if (orbit) TextButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) {
            Text(if (advanced) "Свернуть управление" else "Серии, громкость и стоп")
        }
        if (!orbit || advanced) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RemoteKey(Icons.Default.SkipPrevious, "Предыдущая серия", tv.hasPrev) { send("prev", JSONObject()) }
            RemoteKey(Icons.AutoMirrored.Filled.VolumeDown, "Тише") { send("volume", JSONObject().put("dir", -1)) }
            if (orbit) RemoteKey(Icons.Default.Stop, "Остановить воспроизведение") { send("stop", JSONObject()) }
            RemoteKey(Icons.AutoMirrored.Filled.VolumeUp, "Громче") { send("volume", JSONObject().put("dir", 1)) }
            RemoteKey(Icons.Default.SkipNext, "Следующая серия", tv.hasNext) { send("next", JSONObject()) }
        }
        if (tv.inOpening) TextButton(onClick = { send("skip", JSONObject()) }, modifier = Modifier.fillMaxWidth()) { Text("Пропустить опенинг") }
        OutlinedButton(onClick = {
            if (tv.playing) send("pause", JSONObject())
            nav.pop(); nav.play(PlayerRoute(tv.title, tv.episodeId.takeIf { it != 0 }, startAt = tv.pos))
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PhoneAndroid, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Досмотреть на телефоне")
        }
    }
}

@Composable
private fun RemoteKey(icon: ImageVector, label: String, enabled: Boolean = true, act: () -> Unit) {
    IconButton(onClick = act, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, label, tint = if (enabled) Pal.text else Pal.muted.copy(alpha = .58f))
    }
}
