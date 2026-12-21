package ru.qmods.anixq.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.qmods.anixq.tv.data.*

@Composable
internal fun Ambient(m:PlayerModel) {
    val engine=m.exo ?: return
    var upper by remember { mutableStateOf(Color.Transparent) }
    var lower by remember { mutableStateOf(Color.Transparent) }
    LaunchedEffect(engine,m.playing) {
        while(m.playing) {
            engine.captureFrame({ b ->
                if(b!=null) {
                    fun tone(y:Int):Color {
                        var r=0; var g=0; var blue=0
                        for(x in 0 until 24) {
                            val p=b.getPixel(x,y)
                            r+=android.graphics.Color.red(p)
                            g+=android.graphics.Color.green(p)
                            blue+=android.graphics.Color.blue(p)
                        }
                        return Color(r/24,g/24,blue/24,110)
                    }
                    upper=tone(2)
                    lower=tone(11)
                    b.recycle()
                }
            },24,14)
            delay(650)
        }
    }
    val a by animateColorAsState(upper,tween(640),label="top")
    val b by animateColorAsState(lower,tween(640),label="bottom")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(0f to a,.17f to Color.Transparent,.83f to Color.Transparent,1f to b))
    }
}

@Composable
internal fun EveningQueue(nav:Nav,tv:TvNow?) {
    val revision by Store.version.collectAsState()
    val entries=remember(revision) { ru.qmods.anixq.mobile.data.PlaybackHistory.continueEntries() }
    val queue=remember { mutableStateListOf<WatchEntry>() }
    var expanded by remember { mutableStateOf(false) }
    Text("Очередь на ТВ · ${queue.size}",color=Pal.pink,modifier=Modifier.clickable { expanded=!expanded }.padding(16.dp))
    if(expanded) {
        if(entries.isEmpty()) Hint("В истории пока нет серий")
        queue.toList().forEachIndexed { index,e ->
            Text("${index+1}. ${e.title.title} · ${e.ep}    ×",color=Pal.text,modifier=Modifier.clickable { queue.remove(e) }.padding(12.dp))
        }
        queue.firstOrNull()?.let { e ->
            Text("▶ Отправить следующую на ТВ",color=Pal.pink,modifier=Modifier.clickable {
                Remote.playOnTv(e.title,e.episodeId,e.teamId,e.pos)
                queue.remove(e)
            }.padding(12.dp))
        }
        entries.filter { e -> queue.none { it.episodeId==e.episodeId } }.take(8).forEach { e ->
            Text("+  ${e.title.title} · серия ${e.ep}",color=Pal.muted,modifier=Modifier.clickable { queue.add(e) }.padding(12.dp))
        }
    }
    tv?.title?.shikiId?.let { id ->
        var people by remember(id) { mutableStateOf(false) }
        Text("Второй экран · персонажи и актёры",color=Pal.pink,modifier=Modifier.clickable { people=!people }.padding(16.dp))
        if(people) PeopleShelves(id,nav)
    }
}

internal fun borderZoom(width:Int,height:Int,pixel:(Int,Int)->Int):Float {
    fun lit(x:Int,y:Int):Boolean {
        val p=pixel(x,y)
        return maxOf(p and 255,p shr 8 and 255,p shr 16 and 255)>24
    }
    if(width<12 || height<12 || (0 until width).count { lit(it,height/2) }<width/3) return 1f
    var edge=0
    while(edge<height/7 && (1 until width-1).none { lit(it,edge) || lit(it,height-edge-1) }) edge++
    if(edge<2 || (1 until width-1).count { lit(it,edge) }<width/4) return 1f
    return (height.toFloat()/(height-2*edge)).coerceAtMost(1.30f)
}

@Composable
internal fun zoomFor(m:PlayerModel):Float {
    val engine=m.exo ?: return 1f
    var zoom by remember(engine,m.index) { mutableFloatStateOf(1f) }
    LaunchedEffect(engine,m.index,m.playing) {
        var previous=1f
        var hits=0
        while(m.playing) {
            engine.captureFrame({ frame ->
                if(frame!=null) {
                    val ratio=borderZoom(frame.width,frame.height,frame::getPixel)
                    if(ratio==previous) hits++ else hits=1
                    previous=ratio
                    if(hits>=3) zoom=ratio
                    frame.recycle()
                }
            },64,36)
            delay(1800)
        }
    }
    return androidx.compose.animation.core.animateFloatAsState(zoom,tween(400),label="zoom").value
}
