package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** All four interfaces remain reachable on a remote, including after switching. */
@Composable
fun TvInterfaceSettings() {
    val mode by TvAppearance.mode.collectAsState()
    val motion by TvAppearance.motion.collectAsState()
    val quality by TvAppearance.glassQuality.collectAsState()
    val textSize by TvAppearance.textSize.collectAsState()
    if (mode == TvAppearance.Mode.GLASS) {
        ApertureInterfaceSettings(motion, quality, textSize)
        return
    }
    Column(Modifier.fillMaxWidth().testTag("tv-interface-settings")) {
        Text("Интерфейс телевизора", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
        Text("Одна библиотека и один плеер. Оформление можно поменять в любой момент.", fontSize = 13.sp, color = C.muted,
            modifier = Modifier.padding(bottom = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          TvAppearance.Mode.entries.chunked(2).forEach { pair ->
          Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            pair.forEach { item ->
                val selected = item == mode
                Focusable(onClick = { TvAppearance.select(item) }, modifier = Modifier.weight(1f).testTag("tv-style-${item.name}").memo("settings", "interface-${item.name}", initial = selected), scale = 1.02f,
                    container = if (selected) C.cardHi else C.card) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        InterfaceThumbnail(item, Modifier.width(112.dp).height(63.dp))
                        Column(Modifier.weight(1f)) {
                            Text(when (item) { TvAppearance.Mode.CLASSIC -> "Классический"; TvAppearance.Mode.PANORAMA -> "Панорама"; TvAppearance.Mode.NEON -> "Неон-Токио"; TvAppearance.Mode.GLASS -> "Aperture" },
                                fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Text(when (item) { TvAppearance.Mode.CLASSIC -> "Знакомый интерфейс AnixQ"; TvAppearance.Mode.PANORAMA -> "Крупные арты и боковая навигация"
                                TvAppearance.Mode.NEON -> "Ночной город: дождь, вывески, метро"
                                TvAppearance.Mode.GLASS -> "Aperture · кинотеатр Liquid Glass" }, fontSize = 12.sp, maxLines = 2,
                                modifier = Modifier.padding(top = 5.dp))
                            Text(if (selected) "✓ ВЫБРАН" else "ВЫБРАТЬ", fontSize = 10.sp, letterSpacing = 1.sp, modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                }
            }
          }
          }
        }
        if (mode != TvAppearance.Mode.CLASSIC) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("Анимации: " + when (motion) { TvAppearance.Motion.AUTO -> "авто"; TvAppearance.Motion.FULL -> "полные"; TvAppearance.Motion.OFF -> "выключены" },
                motion != TvAppearance.Motion.OFF, modifier = Modifier.testTag("tv-panorama-motion")) { TvAppearance.cycleMotion() }
            Text("Авто учитывает производительность устройства", fontSize = 12.sp, color = C.muted)
        }
        if (mode == TvAppearance.Mode.GLASS) Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Качество стекла", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvAppearance.GlassQuality.entries.forEach { candidate ->
                    Chip(when (candidate) {
                        TvAppearance.GlassQuality.AUTO -> "Авто"
                        TvAppearance.GlassQuality.FULL -> "Полное"
                        TvAppearance.GlassQuality.ECONOMY -> "Экономия"
                    }, candidate == quality, modifier = Modifier.testTag("tv-glass-quality-${candidate.name}")) {
                        TvAppearance.chooseGlassQuality(candidate)
                    }
                }
            }
            Text("Полное — оптика на совместимых устройствах. Экономия — лёгкое стекло без реального преломления.", color = C.muted, fontSize = 12.sp)
        }
    }
}

/** Four visual choices and an always reachable quality/motion control row. */
@Composable
private fun ApertureInterfaceSettings(motion: TvAppearance.Motion, quality: TvAppearance.GlassQuality, textSize: TvAppearance.TextSize) {
    Column(Modifier.fillMaxWidth().testTag("tv-interface-settings"), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Интерфейс телевизора", fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
        Text("Выбирайте оформление. Библиотека и плеер остаются прежними.", fontSize = 17.sp, color = ApertureMuted)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 730.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TvAppearance.Mode.entries.chunked(columns).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                        group.forEach { item ->
                            val selected = item == TvAppearance.Mode.GLASS
                            ApertureSystemControl(onClick = { TvAppearance.select(item) }, selected = selected,
                                modifier = Modifier.weight(1f).testTag("tv-style-${item.name}")
                                    .memo("settings", "interface-${item.name}", initial = selected), radius = 20.dp) {
                                Column(Modifier.fillMaxWidth().padding(11.dp)) {
                                    InterfaceThumbnail(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                                    Spacer(Modifier.height(9.dp))
                                    Text(when (item) {
                                        TvAppearance.Mode.CLASSIC -> "Классический"
                                        TvAppearance.Mode.PANORAMA -> "Панорама"
                                        TvAppearance.Mode.NEON -> "Неон-Токио"
                                        TvAppearance.Mode.GLASS -> "Aperture"
                                    }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (selected) "Выбрано  ✓" else "Выбрать", fontSize = 14.sp,
                                        color = if (selected) ApertureSilver else ApertureMuted,
                                        modifier = Modifier.padding(top = 5.dp, bottom = 3.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        SettingsGlassPanel {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Размер текста", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Для чтения с дивана. Применяется сразу во всём Aperture, включая плеер.",
                    fontSize = 16.sp, color = ApertureMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvAppearance.TextSize.entries.forEach { candidate ->
                        ApertureSystemControl(onClick = { TvAppearance.chooseTextSize(candidate) },
                            selected = candidate == textSize, radius = 23.dp,
                            modifier = Modifier.weight(1f).testTag("tv-text-size-${candidate.name}")
                                .memo("settings", "text-size-${candidate.name}")) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                                Text(when (candidate) {
                                    TvAppearance.TextSize.COMPACT -> "Компактный"
                                    TvAppearance.TextSize.STANDARD -> "Обычный"
                                    TvAppearance.TextSize.LARGE -> "Крупный"
                                }, fontSize = 18.sp, fontWeight = if (candidate == textSize) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Text("Пример · Продолжить просмотр", fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Color.White)
            }
        }
        SettingsGlassPanel {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Анимации", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Авто учитывает производительность устройства", fontSize = 15.sp, color = ApertureMuted)
            }
            ApertureSystemControl(onClick = { TvAppearance.cycleMotion() }, modifier = Modifier.testTag("tv-panorama-motion"),
                selected = motion != TvAppearance.Motion.OFF, radius = 26.dp) {
                Text(when (motion) { TvAppearance.Motion.AUTO -> "Авто"; TvAppearance.Motion.FULL -> "Полные"; TvAppearance.Motion.OFF -> "Выключены" },
                    fontSize = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 13.dp))
            }
        }
        }
        SettingsGlassPanel {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Качество стекла", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAppearance.GlassQuality.entries.forEach { candidate ->
                    ApertureSystemControl(onClick = { TvAppearance.chooseGlassQuality(candidate) }, selected = candidate == quality,
                        modifier = Modifier.weight(1f).testTag("tv-glass-quality-${candidate.name}")
                            .memo("settings", "glass-quality-${candidate.name}"), radius = 25.dp) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text(when (candidate) {
                                TvAppearance.GlassQuality.AUTO -> "Авто"
                                TvAppearance.GlassQuality.FULL -> "Полное"
                                TvAppearance.GlassQuality.ECONOMY -> "Экономия"
                            }, fontSize = 18.sp, fontWeight = if (candidate == quality) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            Text("Полное — аппаратная оптика на совместимых устройствах. Экономия — лёгкое стекло без преломления.", color = ApertureMuted, fontSize = 15.sp)
        }
        }
    }
}

@Composable
private fun InterfaceThumbnail(mode: TvAppearance.Mode, modifier: Modifier) {
    if (mode == TvAppearance.Mode.NEON) { NeonThumbnail(modifier); return }
    if (mode == TvAppearance.Mode.GLASS) { CrystalThumbnail(modifier); return }
    val modern = mode == TvAppearance.Mode.PANORAMA
    val accent = if (modern) Color(0xFFFFB69A) else C.pink
    Canvas(modifier.background(if (modern) Color(0xFF090D15) else C.bg, RoundedCornerShape(8.dp))) {
        val x = size.width; val y = size.height
        fun block(left: Float, top: Float, width: Float, height: Float, color: Color) = drawRoundRect(color,
            Offset(left*x, top*y), Size(width*x,height*y), CornerRadius(2.dp.toPx()))
        if (modern) {
            block(.04f,.07f,.035f,.045f,accent)
            repeat(5) { block(.04f,.25f+it*.12f,.035f,.045f,if(it==0) accent else C.muted) }
        } else repeat(5) { block(.06f+it*.16f,.1f,.11f,.025f,if(it==0) accent else C.muted) }
        val inset = if(modern) .14f else .06f
        block(inset,.25f,.36f,.07f,C.text)
        block(inset,.37f,.28f,.022f,C.muted)
        block(inset,.44f,.32f,.022f,C.muted)
        block(inset,.52f,.17f,.08f,accent)
        block(.62f,.22f,.3f,.37f,accent.copy(alpha=.18f))
        repeat(5) { block(inset+it*.16f,.71f,.13f,.22f,accent.copy(alpha=.12f+it*.025f)) }
    }
}

/** Night street: billboard in a pink frame, rain, cyan signs on the right. */
@Composable
private fun NeonThumbnail(modifier: Modifier) {
    val pink = Color(0xFFFF2E88); val cyan = Color(0xFF00E5FF); val amber = Color(0xFFFFB000)
    Canvas(modifier.background(Color(0xFF07060F), RoundedCornerShape(8.dp))) {
        val x = size.width; val y = size.height
        repeat(16) { i -> val px = (i * 37 % 100) / 100f * x; val py = (i * 53 % 100) / 100f * y
            drawLine(Color.White.copy(alpha = .15f), Offset(px, py), Offset(px - 2f, py + 8f), 1f) }
        drawRoundRect(pink, Offset(.40f * x, .12f * y), Size(.42f * x, .48f * y), CornerRadius(3f), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f))
        drawRoundRect(pink.copy(alpha = .2f), Offset(.40f * x, .12f * y), Size(.42f * x, .48f * y), CornerRadius(3f))
        repeat(5) { drawRoundRect(if (it == 0) cyan else cyan.copy(alpha = .35f), Offset(.90f * x, (.08f + it * .17f) * y), Size(.06f * x, .13f * y), CornerRadius(2f)) }
        drawRect(Color.White, Offset(.06f * x, .44f * y), Size(.26f * x, .06f * y))
        drawRect(amber, Offset(.06f * x, .56f * y), Size(.12f * x, .05f * y))
        repeat(6) { drawRect(Color(0xFF151129), Offset((.06f + it * .14f) * x, (.82f - (it % 3) * .06f) * y), Size(.12f * x, .3f * y)) }
    }
}

/** Aperture preview: edge-to-edge artwork and floating top navigation. */
@Composable
private fun CrystalThumbnail(modifier: Modifier) {
    Canvas(modifier.background(ApertureInk, RoundedCornerShape(8.dp))) {
        val x = size.width; val y = size.height
        fun pane(left: Float, top: Float, width: Float, height: Float, color: Color, radius: Float = 3f) =
            drawRoundRect(color, Offset(left*x, top*y), Size(width*x, height*y), CornerRadius(radius))
        pane(.36f,.02f,.62f,.70f,Color(0xFF34496B))
        pane(.56f,.08f,.37f,.60f,Color(0xFF6D658C))
        pane(.63f,.08f,.28f,.45f,Color(0xFFB098A8))
        pane(.04f,.05f,.12f,.06f,Color.White.copy(alpha=.87f))
        pane(.23f,.04f,.54f,.11f,Color(0x99394D70),5f)
        repeat(5) { pane(.26f+it*.098f,.08f,.052f,.025f,if(it==0) ApertureSilver else Color.White.copy(alpha=.42f)) }
        pane(.05f,.27f,.40f,.07f,Color.White)
        pane(.05f,.38f,.29f,.07f,Color.White.copy(alpha=.9f))
        pane(.05f,.49f,.31f,.026f,Color(0xFFBBC5D8))
        pane(.05f,.57f,.19f,.105f,ApertureSilver,5f)
        pane(.26f,.57f,.10f,.105f,Color(0x9960718D),5f)
        repeat(5) { pane(.05f+it*.19f,.77f,.168f,.19f,Color(0xFF455875).copy(alpha=.70f+it*.055f)) }
    }
}
