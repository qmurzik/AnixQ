package ru.qmods.anixq.mobile.ui.cinema

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.mobile.ui.Looks
import ru.qmods.anixq.mobile.ui.Nav
import ru.qmods.anixq.mobile.ui.Pal
import ru.qmods.anixq.mobile.ui.Tab
import ru.qmods.anixq.mobile.ui.liquid.*

/** Height excluding OS bottom safe area. Kept identical to the mini-player offset. */
internal val LiquidDockHeight = 76.dp
internal val LocalLiquidDockInset = compositionLocalOf { 0.dp }

/**
 * A glass dock plus independent search lens. The root scene behind these surfaces
 * is live and scrollable, and the inset is only consumed by scroll content.
 */
@Composable
internal fun LiquidNavigation(nav: Nav, modifier: Modifier = Modifier) {
    Row(
        modifier.navigationBarsPadding().fillMaxWidth()
            .height(LiquidDockHeight).padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSurface(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            radius = 31.dp, clear = false, dark = !Looks.light,
        ) {
            val tabs = listOf(
                Triple(Tab.HOME, "Смотреть", Icons.Default.PlayCircle),
                Triple(Tab.CATALOG, "Открыть", Icons.Default.AutoAwesome),
                Triple(Tab.LIBRARY, "Моё", Icons.Default.CollectionsBookmark),
            )
            BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
                val buttonWidth = (maxWidth - 4.dp) / 3f
                val selected = tabs.indexOfFirst { it.first == nav.tab }
                val target = (buttonWidth + 2.dp) * selected.coerceAtLeast(0).toFloat()
                val offset by animateDpAsState(target, spring(stiffness = 350f), label = "dockLensPosition")
                val fill by animateColorAsState(
                    if (selected >= 0) Pal.pink.copy(alpha = if (Looks.light) .15f else .23f) else Color.Transparent,
                    label = "dockLensFill",
                )
                Box(Modifier.offset(x = offset).width(buttonWidth).fillMaxHeight()
                    .clip(RoundedCornerShape(26.dp)).background(fill))
                Row(Modifier.fillMaxSize().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEach { (tab, title, icon) ->
                        LiquidDockItem(
                            title = title, icon = icon, selected = nav.tab == tab,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) { nav.tab = tab }
                    }
                }
            }
        }
        GlassSurface(
            modifier = Modifier.size(60.dp),
            radius = 30.dp, clear = true, dark = !Looks.light,
        ) {
            LiquidDockItem(
                title = "Поиск", icon = Icons.Default.Search,
                selected = nav.tab == Tab.SEARCH, modifier = Modifier.fillMaxSize(),
                circular = true,
            ) { nav.openSearch() }
        }
    }
}

@Composable
private fun LiquidDockItem(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier,
    circular: Boolean = false,
    onClick: () -> Unit,
) {
    val tint by animateColorAsState(if (selected) Pal.pink else Pal.text, label = "dockTint")
    val indicator by animateColorAsState(
        if (selected && circular) Pal.pink.copy(alpha = if (Looks.light) 0.12f else 0.18f) else Color.Transparent,
        label = "dockIndicator",
    )
    val sy by animateFloatAsState(if (selected) 1.06f else 1f, spring(), label = "dockSelectedScale")
    Column(
        modifier.clip(if (circular) CircleShape else RoundedCornerShape(25.dp))
            .background(indicator)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(if (circular) 23.dp else 21.dp).graphicsLayer {
            scaleX = sy; scaleY = sy
        }, tint = tint)
        Text(title, color = tint, maxLines = 1, fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}
