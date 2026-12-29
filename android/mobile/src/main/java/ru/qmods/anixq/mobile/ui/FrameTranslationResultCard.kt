package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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

/** Compose paints the result above the actual video surface; no touch handler or focus target. */
@Composable
fun FrameTranslationResultCard(text:String,modifier:Modifier=Modifier,landscape:Boolean=false) {
    if(text.isBlank()) return
    val shape=RoundedCornerShape(14.dp)
    Column(modifier.widthIn(max=520.dp).testTag("frame-translation-result")
        .background(Color(0xF0171D28),shape).border(1.dp,Color.White.copy(alpha=.24f),shape)
        .padding(horizontal=14.dp,vertical=10.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Text("ПЕРЕВОД НАДПИСЕЙ",fontSize=10.sp,color=Color(0xFFB4DBFF),fontWeight=FontWeight.SemiBold,letterSpacing=.9.sp)
        Text(text,fontSize=if(landscape)18.sp else 15.sp,lineHeight=if(landscape)23.sp else 19.sp,
            color=Color.White,fontWeight=FontWeight.Medium,textAlign=TextAlign.Center,
            maxLines=if(landscape)7 else 5,overflow=TextOverflow.Ellipsis)
    }
}


