package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.tv.material3.Text

/** Labels are measured before placement; invalid/missing or overlapping positions use the complete card.
 * This is a Compose overlay over the same actual video rectangle, never a native SurfaceView child. */
@Composable
fun FrameTranslationOverlay(state:FrameTranslationState,modifier:Modifier=Modifier,outerScale:Float=1f) {
    val result=state.resultText ?: return
    SubcomposeLayout(modifier.testTag("frame-translation-overlay")) { constraints ->
        val width=constraints.maxWidth; val height=constraints.maxHeight
        if(width<=0 || height<=0 || width==Constraints.Infinity || height==Constraints.Infinity) {
            layout(0,0){}
        } else {
            val anchors=layoutFrameTranslation(state.translatedLabels,state.videoViewport,width,height,outerScale,54.dp.roundToPx())
            val font=(height.toDp().value*.044f).coerceIn(20f,28f)
            val measured=anchors?.mapIndexed { index,anchor ->
                subcompose("localized-$index") {
                    TvLocalizedFrameLabel(anchor.label.translated,font,index)
                }.single().measure(Constraints(maxWidth=anchor.maxWidth))
            }
            val placement=if(anchors!=null && measured!=null && measured.indices.all{measured[it].height<=anchors[it].maxHeight})
                placeMeasuredFrameLabels(anchors,measured.map{FrameMeasuredLabel(it.width,it.height)}) else null
            if(placement!=null && measured!=null) {
                layout(width,height){ placement.forEachIndexed{index,p->measured[index].place(p.left,p.top)} }
            } else {
                val card=subcompose("fallback") { FrameTranslationResultCard(result) }.single()
                    .measure(Constraints(maxWidth=(width*.86f).toInt().coerceAtLeast(1),maxHeight=(height*.90f).toInt().coerceAtLeast(1)))
                layout(width,height){card.place((width-card.width)/2,(height-card.height)/2)}
            }
        }
    }
}

@Composable
private fun TvLocalizedFrameLabel(text:String,font:Float,index:Int) {
    val shape=RoundedCornerShape(11.dp)
    Box(Modifier.testTag("frame-translation-label-$index").background(Color(0xE8171D28),shape)
        .border(1.dp,Color.White.copy(alpha=.22f),shape).padding(horizontal=11.dp,vertical=5.dp),
        contentAlignment=Alignment.Center) {
        Text(text,fontSize=font.sp,lineHeight=(font*1.17f).sp,color=Color.White,fontWeight=FontWeight.Medium,
            textAlign=TextAlign.Center)
    }
}
