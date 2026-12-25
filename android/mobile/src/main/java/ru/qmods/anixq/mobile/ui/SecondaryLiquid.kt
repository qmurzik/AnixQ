package ru.qmods.anixq.mobile.ui

import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import ru.qmods.anixq.mobile.ui.liquid.GlassBackdrop
import ru.qmods.anixq.mobile.ui.liquid.GlassSurface

/** Only the scrolling content is captured; legends and toolbar actions stay optically sharp. */
@Composable
internal fun SecondaryGlassFrame(title: String, subtitle: String, back: () -> Unit,
    trailing: @Composable () -> Unit = {}, body: @Composable (Dp) -> Unit) {
    var height by remember { mutableIntStateOf(0) }
    val top = if (height == 0) 86.dp else with(LocalDensity.current) { height.toDp() } + 18.dp
    val orbit = Looks.design == Looks.Design.ORBIT
    GlassBackdrop(Modifier.fillMaxSize().background(Pal.bg).statusBarsPadding().navigationBarsPadding(),
        content = { body(top) },
        overlay = {
            val rail = Modifier.align(Alignment.TopCenter).padding(horizontal = 14.dp, vertical = 6.dp)
                .fillMaxWidth().onSizeChanged { height = it.height }
            if (orbit) {
                Row(rail, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassSurface(radius = 28.dp, clear = true) {
                        IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Pal.text) }
                    }
                    GlassSurface(Modifier.weight(1f), radius = 25.dp) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                                Text(title, color = Pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(subtitle, color = Pal.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            trailing()
                        }
                    }
                }
            } else {
                GlassSurface(rail, radius = 13.dp) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(end = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Pal.text) }
                        Box(Modifier.width(2.dp).height(27.dp).background(Pal.pink))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 5.dp)) {
                            Text(subtitle.uppercase(), color = Pal.muted, fontSize = 10.sp, letterSpacing = 1.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(title, color = Pal.text, fontSize = 23.sp, lineHeight = 25.sp,
                                fontFamily = FontFamily.Serif, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        trailing()
                    }
                }
            }
        })
}

@Composable
internal fun SecondaryChoice(text: String, selected: Boolean, onClick: () -> Unit) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val shape = RoundedCornerShape(if (orbit) 24.dp else 5.dp)
    Column(Modifier.clip(shape).selectable(selected, role = Role.Tab, onClick = onClick)
        .heightIn(min = 48.dp).padding(vertical = 3.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, modifier = Modifier.clip(shape).background(if (orbit && selected) Pal.pink else if (orbit) Pal.card else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 6.dp),
            color = if (orbit && selected) MaterialTheme.colorScheme.onPrimary else if (!orbit && selected) Pal.pink else Pal.text,
            fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        if (!orbit) Box(Modifier.width(19.dp).height(2.dp).background(if (selected) Pal.pink else androidx.compose.ui.graphics.Color.Transparent))
    }
}
