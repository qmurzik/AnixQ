package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.qmods.anixq.tv.ui.FrameMeasuredLabel
import ru.qmods.anixq.tv.ui.FrameTranslationState
import ru.qmods.anixq.tv.ui.layoutFrameTranslation
import ru.qmods.anixq.tv.ui.placeMeasuredFrameLabels

/** Paint independent translations on their original OCR/model coordinates, using actual SurfaceView bounds. */
@Composable
fun FrameTranslationOverlay(state:FrameTranslationState,modifier:Modifier=Modifier,outerScale:Float=1f,landscape:Boolean=false) {
    val result=state.resultText ?: return
    SubcomposeLayout(modifier.testTag("frame-translation-overlay")) { constraints ->
        val width=constraints.maxWidth;val height=constraints.maxHeight
        if(width<=0||height<=0||width==Constraints.Infinity||height==Constraints.Infinity){
            layout(0,0){}
        } else {
            val anchors=layoutFrameTranslation(state.translatedLabels,state.videoViewport,width,height,outerScale,38.dp.roundToPx())
            val font=(height.toDp().value*.046f).coerceIn(if(landscape)15f else 13f,if(landscape)21f else 16f)
            val measured=anchors?.mapIndexed{index,anchor->
                subcompose("localized-$index"){MobileLocalizedFrameLabel(anchor.label.translated,font,index)}
                    .single().measure(Constraints(maxWidth=anchor.maxWidth))
            }
            val placement=if(anchors!=null && measured!=null && measured.indices.all{measured[it].height<=anchors[it].maxHeight})
                placeMeasuredFrameLabels(anchors,measured.map{FrameMeasuredLabel(it.width,it.height)}) else null
            if(placement!=null && measured!=null) {
                layout(width,height){
                    placement.forEachIndexed{index,p->measured[index].place(p.left,p.top)}
                }
            } else {
                val card=subcompose("fallback"){FrameTranslationResultCard(result,landscape=landscape)}.single()
                    .measure(Constraints(maxWidth=(width*.86f).toInt().coerceAtLeast(1),maxHeight=(height*.92f).toInt().coerceAtLeast(1)))
                layout(width,height){card.place((width-card.width)/2,(height-card.height)/2)}
            }
        }
    }
}

@Composable
private fun MobileLocalizedFrameLabel(text:String,font:Float,index:Int) {
    val shape=RoundedCornerShape(8.dp)
    Box(Modifier.testTag("frame-translation-label-$index").background(Color(0xE8171D28),shape)
        .border(1.dp,Color.White.copy(alpha=.22f),shape).padding(horizontal=7.dp,vertical=3.dp),
        contentAlignment=Alignment.Center) {
        Text(text,fontSize=font.sp,lineHeight=(font*1.17f).sp,color=Color.White,fontWeight=FontWeight.Medium,
            textAlign=TextAlign.Center)
    }
}
