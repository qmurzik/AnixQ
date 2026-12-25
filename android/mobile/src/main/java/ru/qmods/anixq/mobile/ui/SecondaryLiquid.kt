package ru.qmods.anixq.mobile.ui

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
    GlassBackdrop(Modifier.fillMaxSize().background(Pal.bg).statusBarsPadding().navigationBarsPadding(),
        content = { body(top) },
        overlay = {
            GlassSurface(Modifier.align(Alignment.TopCenter).padding(horizontal = 14.dp, vertical = 6.dp)
                .fillMaxWidth().onSizeChanged { height = it.height }, radius = 22.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(start = 4.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Pal.text) }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 6.dp)) {
                        Text(subtitle, color = Pal.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(title, color = Pal.text, fontSize = 20.sp, lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    trailing()
                }
            }
        })
}

@Composable
internal fun SecondaryChoice(text: String, selected: Boolean, onClick: () -> Unit) {
    // The painted pill is compact, the selectable hit target is at least 48dp.
    Box(Modifier.clip(RoundedCornerShape(16.dp)).selectable(selected, role = Role.Tab, onClick = onClick)
        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(text, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) Pal.pink else Pal.card)
            .padding(horizontal = 13.dp, vertical = 7.dp),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Pal.text,
            fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}
