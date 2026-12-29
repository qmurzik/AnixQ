package ru.qmods.anixq.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** A real Compose layer, noninteractive: it sits above renderer and player chrome. */
@Composable
fun FrameTranslationResultCard(text:String,modifier:Modifier=Modifier) {
    if(text.isBlank()) return
    val shape=RoundedCornerShape(18.dp)
    Column(modifier.widthIn(max=760.dp).testTag("frame-translation-result")
        .background(Color(0xF0171D28),shape).border(1.dp,Color.White.copy(alpha=.24f),shape)
        .padding(horizontal=24.dp,vertical=17.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Text("ПЕРЕВОД НАДПИСЕЙ",fontSize=12.sp,color=Color(0xFFB4DBFF),fontWeight=FontWeight.SemiBold,letterSpacing=1.1.sp)
        Text(text,fontSize=24.sp,lineHeight=30.sp,color=Color.White,fontWeight=FontWeight.Medium,
            textAlign=TextAlign.Center,maxLines=10,overflow=TextOverflow.Ellipsis)
    }
}
