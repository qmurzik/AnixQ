package ru.qmods.anixq.tv.data

import java.io.ByteArrayOutputStream

/** Sanitizes the Android encoder's baseline JPEG without decoding or modifying its image samples.
 * Android/Skia may add ICC (APP2) or other ancillary metadata even to a new Bitmap. Those segments
 * are not needed by OCR and the Worker explicitly rejects them. Preserve only canonical JFIF/Adobe. */
data class CloudJpeg(val bytes:ByteArray,val width:Int,val height:Int,val strippedSegments:Int)

fun sanitizeCloudJpeg(input: ByteArray): CloudJpeg? {
    fun u(i:Int)=input[i].toInt() and 255
    val size=input.size
    if(size<32 || size>FrameCloudOcrClient.MAX_FRAME_BYTES || u(0)!=255 || u(1)!=216 ||
        u(size-2)!=255 || u(size-1)!=217) return null
    var pos=2; var width=0; var height=0; var stripped=0
    val out=ByteArrayOutputStream(size)
    out.write(255); out.write(216)
    while(pos<size-2) {
        if(u(pos++)!=255) return null
        while(pos<size-1 && u(pos)==255) pos++
        if(pos>=size-1) return null
        val marker=u(pos++)
        if(marker==0 || marker==216 || marker==217 || marker==1 || marker in 208..215 || pos+2>size-2) return null
        val length=(u(pos) shl 8) or u(pos+1)
        if(length<2 || pos+length>size-2) return null
        val start=pos+2; val end=pos+length
        var keep=true
        when(marker) {
            0xe0 -> keep=length==16 && u(start)==74 && u(start+1)==70 && u(start+2)==73 &&
                u(start+3)==70 && u(start+4)==0 && u(end-2)==0 && u(end-1)==0
            0xee -> keep=length==14 && (0 until 5).all { u(start+it)=="Adobe"[it].code }
            in 0xe1..0xef,0xfe -> keep=false
            0xc0 -> {
                if(width!=0 || length<8 || u(start)!=8) return null
                height=(u(start+1) shl 8) or u(start+2)
                width=(u(start+3) shl 8) or u(start+4)
                val components=u(start+5)
                if(components !in setOf(1,3) || length!=8+3*components || width !in 8..1280 ||
                    height !in 8..1280 || width.toLong()*height>921600L) return null
            }
            0xda -> {
                if(width==0 || length<6 || size-2-end<4) return null
                var scan=end
                while(scan<size-2) {
                    if(u(scan++)!=255) continue
                    if(scan>=size-2) return null
                    val code=u(scan++)
                    if(code!=0 && code !in 208..215) return null
                }
                if(scan!=size-2) return null
                out.write(255); out.write(marker); out.write(input,pos,size-pos)
                return CloudJpeg(out.toByteArray(),width,height,stripped)
            }
            0xdb,0xc4,0xdd -> Unit
            else -> return null // Reject progressive or non-baseline scans and trailing data.
        }
        if(keep) { out.write(255); out.write(marker); out.write(input,pos,length) } else stripped++
        pos=end
    }
    return null
}
