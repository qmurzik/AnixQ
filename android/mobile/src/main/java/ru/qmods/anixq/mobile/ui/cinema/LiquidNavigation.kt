package ru.qmods.anixq.mobile.ui.cinema

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import ru.qmods.anixq.mobile.ui.icons.AnixIcon as Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.ui.Looks
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.Tab
import ru.qmods.anixq.mobile.ui.liquid.*

/** Height excluding the system safe area. Also used by the minimized player's offset. */
internal val LiquidDockHeight = 76.dp
internal val LocalLiquidDockInset = compositionLocalOf { 0.dp }

@Composable
internal fun LiquidNavigation(nav: Nav, modifier: Modifier = Modifier) {
    val orbit = Looks.design == Looks.Design.ORBIT
    val tabs = listOf(
        Triple(Tab.HOME, "Эфир", if (orbit) Icons.Default.Public else Icons.Default.Sensors),
        Triple(Tab.CATALOG, if (orbit) "Обзор" else "Афиша", if (orbit) Icons.Default.Explore else Icons.Default.ConfirmationNumber),
        Triple(Tab.NEWS, "Новости", Icons.Default.NewReleases),
        Triple(Tab.LIBRARY, "Полка", Icons.Default.CollectionsBookmark),
    )
    val shape = if (orbit) 32.dp else 17.dp
    Box(modifier.navigationBarsPadding().fillMaxWidth().height(LiquidDockHeight)
        .padding(horizontal = if (orbit) 13.dp else 9.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        GlassSurface(Modifier.widthIn(max = 530.dp).fillMaxWidth().fillMaxHeight(), radius = shape, clear = false) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = if (orbit) 6.dp else 2.dp, vertical = 3.dp)) {
                val cell = maxWidth / tabs.size
                val selected = tabs.indexOfFirst { it.first == nav.tab }
                val x by animateDpAsState(cell * selected.coerceAtLeast(0).toFloat(), spring(stiffness = 380f), label = "dock-cell")
                if (selected >= 0) {
                    if (orbit) {
                        Box(Modifier.offset(x = x).width(cell).fillMaxHeight().padding(2.dp)
                            .background(Film.ticket.copy(alpha = if (Looks.light) .17f else .14f), RoundedCornerShape(29.dp)))
                    } else {
                        Box(Modifier.align(Alignment.TopStart).offset(x = x).width(cell), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.width(28.dp).height(2.dp).background(Film.ticket, RoundedCornerShape(2.dp)))
                        }
                    }
                }
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    tabs.forEach { (tab, title, glyph) ->
                        val active = nav.tab == tab
                        val color by animateColorAsState(if (active) Film.ticket else Film.paper, label = "dock-tint")
                        Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(shape))
                            .selectable(selected = active, role = Role.Tab) { nav.tab = tab },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(glyph, null, Modifier.size(if (orbit) 23.dp else 20.dp), tint = color)
                            Spacer(Modifier.height(2.dp))
                            Text(title, color = color, maxLines = 1, fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}
