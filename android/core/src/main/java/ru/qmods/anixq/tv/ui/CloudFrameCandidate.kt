package ru.qmods.anixq.tv.ui

import android.graphics.Bitmap
import android.graphics.Color
import ru.qmods.anixq.tv.data.FrameCloudOcrClient
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.roundToInt

/** Small on-device *heuristic*, not an OCR model. Require stable clustered contrast before any automatic upload. */
internal data class CloudFrameSignature(
    val foreground: BooleanArray,
    val brightness: IntArray,
    val edgeDensity: IntArray,
    val outline: BooleanArray,
    val candidate: Boolean,
)

internal fun cloudSignatureFromLuma(luma:IntArray,w:Int,h:Int): CloudFrameSignature? {
    if (w!=160 || h!=90 || luma.size!=w*h) return null
    val columns=20; val rows=10; val cells=columns*rows
    val mask=BooleanArray(cells); val brightness=IntArray(cells); val density=IntArray(cells); val outline=BooleanArray(w*h)
    for (row in 0 until rows) for (col in 0 until columns) {
        val x0=col*8; val y0=row*9; val k=row*columns+col
        var sum=0; var low=255; var high=0; var horizontal=0; var vertical=0
        for (y in y0 until y0+9) for (x in x0 until x0+8) {
            val value=luma[y*w+x]; sum+=value; low=minOf(low,value); high=maxOf(high,value)
            val eh=x+1<x0+8 && abs(value-luma[y*w+x+1])>32
            val ev=y+1<y0+9 && abs(value-luma[(y+1)*w+x])>32
            if (eh) horizontal++
            if (ev) vertical++
            outline[y*w+x]=eh||ev
        }
        brightness[k]=sum/72
        density[k]=horizontal+vertical
        // Text usually has localized edge transitions in both directions, unlike an isolated line or gradient.
        mask[k] = high-low>=64 && horizontal in 3..41 && vertical in 3..41
    }
    var horizontalPairs=0; var verticalPairs=0
    for (row in 0 until rows) for (col in 0 until columns) {
        val i=row*columns+col
        if (!mask[i]) continue
        if (col+1<columns && mask[i+1]) horizontalPairs++
        if (row+1<rows && mask[i+columns]) verticalPairs++
    }
    val count=mask.count { it }
    // Reject blank/flat images and overwhelmingly textured shots. A short cluster can still be a sign.
    return CloudFrameSignature(mask,brightness,density,outline,count in 3..100 && (horizontalPairs>=2 || verticalPairs>=2))
}

/** Compare foreground masks/edge density and allow only modest frame brightness change.
 * This intentionally favors still signs over translations of transient or fast-moving content. */
internal fun sameCloudCandidate(a:CloudFrameSignature,b:CloudFrameSignature):Boolean {
    if (!a.candidate || !b.candidate || a.foreground.size!=b.foreground.size ||
        a.brightness.size!=b.brightness.size || a.edgeDensity.size!=b.edgeDensity.size ||
        a.outline.size!=160*90 || b.outline.size!=160*90 || a.foreground.size!=200) return false
    var union=0; var intersection=0; var edgeChange=0; var globalLumaChange=0
    for (i in a.foreground.indices) {
        if (a.foreground[i] || b.foreground[i]) {
            union++
            edgeChange+=abs(a.edgeDensity[i]-b.edgeDensity[i])
        }
        if(a.foreground[i] && b.foreground[i]) intersection++
        globalLumaChange+=abs(a.brightness[i]-b.brightness[i])
    }
    if (union==0 || intersection*100<union*72 || edgeChange>union*9 ||
        globalLumaChange>a.brightness.size*12) return false
    // Actual edge positions (not only tile counts) distinguish different characters on the same backdrop.
    var outlineUnion=0; var outlineIntersection=0
    for(y in 0 until 90) for(x in 0 until 160) {
        val cell=y/9*20+x/8
        if(!a.foreground[cell]&&!b.foreground[cell]) continue
        val i=y*160+x
        if(a.outline[i]||b.outline[i]) outlineUnion++
        if(a.outline[i]&&b.outline[i]) outlineIntersection++
    }
    return outlineUnion>0 && outlineIntersection*100>=outlineUnion*70
}

internal fun cloudFrameSignature(bitmap:Bitmap):CloudFrameSignature? {
    val sample=Bitmap.createScaledBitmap(bitmap,160,90,true)
    return try {
        val pixels=IntArray(160*90)
        sample.getPixels(pixels,0,160,0,0,160,90)
        val luma=IntArray(pixels.size){i ->
            val p=pixels[i]
            (Color.red(p)*77 + Color.green(p)*150 + Color.blue(p)*29) shr 8
        }
        cloudSignatureFromLuma(luma,160,90)
    } finally { if(sample!==bitmap) sample.recycle() }
}

internal fun cloudFrameEncodingSize(w:Int,h:Int):Pair<Int,Int>? {
    if(w<=0 || h<=0) return null
    val factor=minOf(1.0,1280.0/maxOf(w,h),sqrt(921600.0/(w.toDouble()*h)))
    return (w*factor).toInt().coerceAtLeast(1) to (h*factor).toInt().coerceAtLeast(1)
}

/** Re-encode without metadata, under the client and server caps. Never writes the frame to disk. */
internal fun cloudFrameJpeg(bitmap:Bitmap):ByteArray? {
    val (width,height)=cloudFrameEncodingSize(bitmap.width,bitmap.height) ?: return null
    var source=if (width==bitmap.width && height==bitmap.height) bitmap else Bitmap.createScaledBitmap(bitmap,width,height,true)
    try {
        repeat(3) {
            for (quality in listOf(86,76,66,54)) {
                val out=ByteArrayOutputStream()
                if (!source.compress(Bitmap.CompressFormat.JPEG,quality,out)) return null
                if (out.size() in 4..FrameCloudOcrClient.MAX_FRAME_BYTES) return out.toByteArray()
            }
            val smaller=Bitmap.createScaledBitmap(source,(source.width*.8f).roundToInt().coerceAtLeast(1),
                (source.height*.8f).roundToInt().coerceAtLeast(1),true)
            if (source!==bitmap && source!==smaller) source.recycle()
            source=smaller
        }
        return null
    } finally { if(source!==bitmap) source.recycle() }
}
