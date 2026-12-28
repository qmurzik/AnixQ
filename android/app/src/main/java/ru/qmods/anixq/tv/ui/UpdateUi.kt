package ru.qmods.anixq.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import ru.qmods.anixq.tv.BuildConfig
import ru.qmods.anixq.tv.data.TvUpdateTrack
import ru.qmods.anixq.tv.data.UpdateState
import ru.qmods.anixq.tv.data.Updater

/** Banner on the home screen while a new version is waiting. */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val state by Updater.state.collectAsState()
    val context = LocalContext.current
    val r = Updater.available ?: return
    if (apertureSystemActive()) {
        ApertureTextPanel(modifier.padding(start = 48.dp, bottom = 22.dp).widthIn(max = 920.dp), radius = 30.dp) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                when (val s = state) {
                    is UpdateState.Downloading -> UpdateProgress("Скачиваем ${r.name}…", s.progress)
                    is UpdateState.Installing -> Text("Устанавливаем ${r.name}…", fontSize = 19.sp)
                    else -> {
                        PillButton("Обновить до ${r.name}${if (r.isBeta) " · Бета" else ""}", Icons.Rounded.SystemUpdate, primary = true) { Updater.install(context) }
                        if (s is UpdateState.Failed) Text(s.message, fontSize = 17.sp, color = Color(0xFFFFBCA9), modifier = Modifier.weight(1f))
                        else if (r.notes.isNotBlank()) Text(r.notes, fontSize = 17.sp, color = ApertureMuted,
                            maxLines = 1, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        return
    }
    Row(modifier.padding(start = 48.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        when (val s = state) {
            is UpdateState.Downloading -> UpdateProgress("Скачиваем ${r.name}…", s.progress)
            is UpdateState.Installing -> Text("Устанавливаем ${r.name}…", fontSize = 19.sp)
            else -> {
                PillButton("Обновить до ${r.name}${if (r.isBeta) " · Бета" else ""}", Icons.Rounded.SystemUpdate, primary = true) { Updater.install(context) }
                if (s is UpdateState.Failed) Text(s.message, fontSize = 17.sp, color = C.pink, modifier = Modifier.width(560.dp))
                else if (r.notes.isNotBlank()) Text(r.notes, fontSize = 17.sp, color = C.muted, maxLines = 1, modifier = Modifier.width(560.dp))
            }
        }
    }
}

/** "Обновления" block in Settings. */
@Composable
fun UpdateSection() {
    val state by Updater.state.collectAsState()
    val context = LocalContext.current
    val glass = apertureSystemActive()
    val track by Updater.tvTrack.collectAsState()
    val changingAllowed = state !is UpdateState.Downloading && state !is UpdateState.Installing
    val muted = if (glass) ApertureMuted else C.muted
    Column {
        Text("Установлена версия ${BuildConfig.VERSION_NAME}", fontSize = 18.sp, color = if (glass) ApertureMuted else C.muted)
        Spacer(Modifier.height(12.dp))
        Text("Канал обновлений", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (changingAllowed) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton(if (track == TvUpdateTrack.STABLE) "✓ Стабильный" else "Стабильный", primary = track == TvUpdateTrack.STABLE) {
                    Updater.selectTvTrack(context, TvUpdateTrack.STABLE)
                }
                PillButton(if (track == TvUpdateTrack.BETA) "✓ Бета" else "Бета", primary = track == TvUpdateTrack.BETA) {
                    Updater.selectTvTrack(context, TvUpdateTrack.BETA)
                }
            }
        } else Text(if (track == TvUpdateTrack.BETA) "Бета" else "Стабильный", color = muted)
        Text(if (track == TvUpdateTrack.BETA) "Тестовые версии могут содержать ошибки. Если стабильная версия новее, она тоже будет доступна."
            else "Только стабильные релизы. После беты дождитесь стабильной версии с большим номером — Android не устанавливает старый APK поверх нового.",
            fontSize = 16.sp, color = muted, modifier = Modifier.padding(vertical = 8.dp))
        Spacer(Modifier.height(12.dp))
        when (val s = state) {
            is UpdateState.Downloading -> UpdateProgress("Скачиваем ${s.release.name}…", s.progress)
            is UpdateState.Installing -> Text("Открываем установщик…", fontSize = 19.sp)
            is UpdateState.Available -> Column {
                Text("Доступна версия ${s.release.name}${if (s.release.isBeta) " · Бета" else " · Стабильная"}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (s.release.notes.isNotBlank()) Text(s.release.notes, fontSize = 17.sp, color = C.muted, modifier = Modifier.padding(vertical = 6.dp))
                PillButton("Установить", Icons.Rounded.SystemUpdate, primary = true) { Updater.install(context) }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton(if (s is UpdateState.Checking) "Проверяем…" else "Проверить обновления") { Updater.check() }
                when (s) {
                    UpdateState.UpToDate -> Text("Нет более новых версий в выбранном канале", fontSize = 18.sp, color = Color(0xFF5BE08F))
                    is UpdateState.Failed -> Column {
                        Text(s.message, fontSize = 17.sp, color = C.pink, modifier = Modifier.width(620.dp))
                        if (s.release != null) PillButton("Повторить") { Updater.install(context) }
                    }
                    else -> {}
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Новые версии приходят сами — ставить вручную нужно было только первый раз.", fontSize = 16.sp, color = C.muted)
    }
}

@Composable
private fun UpdateProgress(label: String, p: Float) {
    if (apertureSystemActive()) {
        val duration = apertureMotionMillis()
        val progress by animateFloatAsState(p.coerceIn(0f, 1f), tween(duration), label = "updateProgress")
        Column(Modifier.width(420.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 18.sp, modifier = Modifier.weight(1f))
                Text("${(p * 100).toInt()}%", fontSize = 19.sp, color = ApertureSilver)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .14f))) {
                Box(Modifier.fillMaxWidth(progress).height(8.dp).background(Brush.horizontalGradient(listOf(Color.White, ApertureSilver))))
            }
        }
        return
    }
    Column(Modifier.width(420.dp)) {
        Text("$label ${(p * 100).toInt()}%", fontSize = 19.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(8.dp).background(C.grad))
        }
    }
}
