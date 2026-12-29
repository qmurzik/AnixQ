package ru.qmods.anixq.tv.ui

import android.graphics.Rect
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import ru.qmods.anixq.tv.data.ocr.OcrText
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Preserve the original normalized OCR/model box; never manufacture a box for uncertain text. */
data class FrameTranslatedLabel(val original:String,val translated:String,val box:OcrText?)

data class FrameVideoViewport(
    val viewWidth:Int,val viewHeight:Int,
    val left:Float,val top:Float,val width:Float,val height:Float,
)

/** Coordinates local to PlayerView, including negative offsets from Media3 ZOOM.
 * Compose's external smart-zoom transform is applied later, exactly once. */
@OptIn(UnstableApi::class)
fun ExoEngine.frameVideoViewport():FrameVideoViewport? {
    val surface=view.videoSurfaceView ?: return null
    if(!view.isLaidOut || !surface.isLaidOut || view.width<=0 || view.height<=0 ||
        surface.width<=0 || surface.height<=0) return null
    val rect=Rect(0,0,surface.width,surface.height)
    return runCatching {
        view.offsetDescendantRectToMyCoords(surface,rect)
        FrameVideoViewport(view.width,view.height,rect.left.toFloat(),rect.top.toFloat(),rect.width().toFloat(),rect.height().toFloat())
            .takeIf{it.width>0f && it.height>0f}
    }.getOrNull()
}

/** Reference aspect-fit/zoom layout, also used if native geometry hasn't arrived yet. */
fun aspectFrameViewport(viewWidth:Int,viewHeight:Int,videoWidth:Float,videoHeight:Float,zoom:Boolean):FrameVideoViewport? {
    if(viewWidth<=0||viewHeight<=0||!videoWidth.isFinite()||!videoHeight.isFinite()||videoWidth<=0f||videoHeight<=0f)return null
    val factor=if(zoom) max(viewWidth/videoWidth,viewHeight/videoHeight) else min(viewWidth/videoWidth,viewHeight/videoHeight)
    val width=videoWidth*factor; val height=videoHeight*factor
    return FrameVideoViewport(viewWidth,viewHeight,(viewWidth-width)/2,(viewHeight-height)/2,width,height)
}

data class FramePixelRect(val left:Int,val top:Int,val right:Int,val bottom:Int) {
    val width:Int get()=right-left
    val height:Int get()=bottom-top
    val centerX:Float get()=(left+right)/2f
    val centerY:Float get()=(top+bottom)/2f
}
data class FrameLabelAnchor(val label:FrameTranslatedLabel,val box:FramePixelRect,val visible:FramePixelRect,val maxWidth:Int,val maxHeight:Int)
data class FrameMeasuredLabel(val width:Int,val height:Int)
data class FramePlacedLabel(val anchor:FrameLabelAnchor,val left:Int,val top:Int,val width:Int,val height:Int)

/** Map detected coordinates to actual displayed video geometry. Null means positioning is unsafe;
 * caller shows the complete translation card. Labels entirely offscreen are also unsafe to paint. */
fun layoutFrameTranslation(
    labels:List<FrameTranslatedLabel>,viewport:FrameVideoViewport?,containerWidth:Int,containerHeight:Int,
    outerScale:Float=1f,minLabelWidth:Int=48,
):List<FrameLabelAnchor>? {
    val v=viewport ?: return null
    if(labels.isEmpty()||containerWidth<=0||containerHeight<=0||v.viewWidth<=0||v.viewHeight<=0||
        !outerScale.isFinite()||outerScale<=0f||!listOf(v.left,v.top,v.width,v.height).all{it.isFinite()}||
        v.width<=0f||v.height<=0f)return null
    fun x(value:Float)=((value/v.viewWidth*containerWidth-containerWidth/2f)*outerScale+containerWidth/2f)
    fun y(value:Float)=((value/v.viewHeight*containerHeight-containerHeight/2f)*outerScale+containerHeight/2f)
    val left=x(v.left); val top=y(v.top); val right=x(v.left+v.width); val bottom=y(v.top+v.height)
    val visible=FramePixelRect(max(0,left.roundToInt()),max(0,top.roundToInt()),
        min(containerWidth,right.roundToInt()),min(containerHeight,bottom.roundToInt()))
    if(visible.width<8||visible.height<8)return null
    return labels.map { label ->
        val box=label.box ?: return null
        if(!listOf(box.left,box.top,box.right,box.bottom).all{it.isFinite()&&it in 0f..1f}||
            box.right-box.left<.008f||box.bottom-box.top<.008f)return null
        val rect=FramePixelRect((left+(right-left)*box.left).roundToInt(),(top+(bottom-top)*box.top).roundToInt(),
            (left+(right-left)*box.right).roundToInt(),(top+(bottom-top)*box.bottom).roundToInt())
        if(rect.width<=0||rect.height<=0||rect.left>=visible.right||rect.right<=visible.left||
            rect.top>=visible.bottom||rect.bottom<=visible.top)return null
        val clipped=FramePixelRect(max(rect.left,visible.left),max(rect.top,visible.top),min(rect.right,visible.right),min(rect.bottom,visible.bottom))
        if(clipped.width<=0||clipped.height<=0)return null
        // Allow translated words to be wider than very narrow script boxes, but stay near their anchor.
        val preferred=max(minLabelWidth, (clipped.width*1.35f).roundToInt()).coerceAtMost(visible.width)
        val height=max(minLabelWidth,(clipped.height*2.4f).roundToInt()).coerceAtMost(visible.height)
        FrameLabelAnchor(label,clipped,visible,preferred,height)
    }
}

/** Text dimensions come from real Compose measurement, not guessed glyph counts. If expanded
 * rectangles overlap materially, return null so UI can render a readable complete card. */
fun placeMeasuredFrameLabels(anchors:List<FrameLabelAnchor>,sizes:List<FrameMeasuredLabel>):List<FramePlacedLabel>? {
    if(anchors.size!=sizes.size||anchors.isEmpty())return null
    val placed=ArrayList<FramePlacedLabel>(anchors.size)
    for (index in anchors.indices) {
        val a=anchors[index]; val size=sizes[index]
        if(size.width<=0||size.height<=0||size.width>a.visible.width||size.height>a.visible.height)return null
        val left=(a.box.centerX-size.width/2f).roundToInt().coerceIn(a.visible.left,a.visible.right-size.width)
        val top=(a.box.centerY-size.height/2f).roundToInt().coerceIn(a.visible.top,a.visible.bottom-size.height)
        placed.add(FramePlacedLabel(a,left,top,size.width,size.height))
    }
    for(i in placed.indices)for(j in i+1 until placed.size) {
        val a=placed[i];val b=placed[j]
        val w=min(a.left+a.width,b.left+b.width)-max(a.left,b.left)
        val h=min(a.top+a.height,b.top+b.height)-max(a.top,b.top)
        // Keep adjacent buttons separate; even a small intersection can obscure their text.
        if(w>2&&h>2)return null
    }
    return placed
}
