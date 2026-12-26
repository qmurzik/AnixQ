package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** Local TV slideshow preferences; no change to the existing video-saver or wake controls. */
@Composable
internal fun AmbientPresetSettings() {
    val style by TvAppearance.ambientStyle.collectAsState()
    val duration by TvAppearance.ambientInterval.collectAsState()
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp).testTag("tv-ambient-settings"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Стиль фотозаставки", fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
        Text("Три оформления для кадров и артов. Стиль применяется к фотозаставке, интервал — также к видео. Анимации учитывают режим экономии.",
            color = ApertureMuted, fontSize = 15.sp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 660.dp) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAppearance.AmbientStyle.entries.chunked(columns).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        group.forEach { candidate ->
                            val selected = candidate == style
                            ApertureSystemControl(onClick = { TvAppearance.chooseAmbientStyle(candidate) },
                                selected = selected, radius = 20.dp,
                                modifier = Modifier.weight(1f).testTag("tv-ambient-preset-${candidate.name}")
                                    .memo("settings", "ambient-style-${candidate.name}")) {
                                Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    AmbientPresetPreview(candidate, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                                    Text(candidate.title, fontWeight = FontWeight.SemiBold, fontSize = 18.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(candidate.detail, fontSize = 13.sp, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(if (selected) "Выбрано  ✓" else "Выбрать", fontSize = 13.sp)
                                }
                            }
                        }
                        repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Text("Время кадра / видеоклипа", fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvAppearance.AmbientInterval.entries.forEach { candidate ->
                ApertureSystemControl(onClick = { TvAppearance.chooseAmbientInterval(candidate) },
                    selected = candidate == duration, radius = 22.dp,
                    modifier = Modifier.weight(1f).testTag("tv-ambient-interval-${candidate.name}")
                        .memo("settings", "ambient-interval-${candidate.name}")) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Text("${candidate.seconds} сек.", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Tiny original preview drawings, no network images or media. */
@Composable
private fun AmbientPresetPreview(style: TvAppearance.AmbientStyle, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(11.dp)).background(Color(0xFF101A31))) {
        val x = size.width
        val y = size.height
        val pearl = Color(0xFFF9F5F0)
        val silver = Color(0xFFB8CFFF)
        fun art(l: Float, t: Float, w: Float, h: Float) {
            val start = Offset(l*x,t*y)
            val bounds = Size(w*x,h*y)
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFF556D9C), Color(0xFF8F7198), Color(0xFF243E5F)),
                start = start, end = Offset((l+w)*x,(t+h)*y)), start,bounds,CornerRadius(3.dp.toPx()))
            drawCircle(Color(0xFFF6D6AD).copy(alpha=.86f), radius = h*y*.16f,
                center = Offset((l+w*.74f)*x,(t+h*.31f)*y))
            repeat(3) { i ->
                drawLine(Color(0xFF253E60).copy(alpha=.75f), Offset((l+w*.07f)*x,(t+h*(.62f+i*.105f))*y),
                    Offset((l+w*.93f)*x,(t+h*(.40f+i*.15f))*y), strokeWidth = y*.018f)
            }
        }
        fun block(l: Float,t: Float,w: Float,h: Float,color: Color) {
            drawRoundRect(color, Offset(l*x,t*y), Size(w*x,h*y), CornerRadius(2.dp.toPx()))
        }
        when(style) {
            TvAppearance.AmbientStyle.CINEMA -> {
                art(0f,0f,1f,1f)
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD080B14))), size = size)
                block(.07f,.70f,.23f,.12f,pearl);block(.07f,.84f,.12f,.025f,pearl.copy(alpha=.78f))
                block(.67f,.72f,.27f,.16f,Color(0x7787A7CD));block(.70f,.77f,.18f,.02f,pearl)
            }
            TvAppearance.AmbientStyle.GALLERY -> {
                drawCircle(Brush.radialGradient(listOf(Color(0x885B7CAF),Color.Transparent)), radius=x*.45f)
                art(.16f,.06f,.68f,.65f)
                drawRoundRect(silver.copy(alpha=.58f),Offset(.16f*x,.06f*y), Size(.68f*x,.65f*y),
                    CornerRadius(3.dp.toPx()), style=Stroke(1.dp.toPx()))
                block(.23f,.75f,.54f,.018f,silver.copy(alpha=.28f))
                block(.07f,.81f,.15f,.065f,pearl);block(.69f,.78f,.24f,.13f,silver.copy(alpha=.26f))
            }
            TvAppearance.AmbientStyle.CLOCK -> {
                art(0f,0f,1f,1f)
                drawRect(Color(0xC9080B14))
                block(.26f,.39f,.48f,.19f,pearl);block(.39f,.62f,.22f,.035f,silver)
                block(.07f,.89f,.17f,.016f,pearl.copy(alpha=.72f))
            }
        }
    }
}
