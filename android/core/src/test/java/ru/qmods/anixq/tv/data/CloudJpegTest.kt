package ru.qmods.anixq.tv.data

import org.junit.Assert.*
import org.junit.Test

class CloudJpegTest {
    private fun jpeg():ByteArray= requireNotNull(javaClass.getResourceAsStream("/frame-ocr-synthetic.jpg")).use { it.readBytes() }
    private fun withSegment(base:ByteArray,marker:Int,data:ByteArray):ByteArray =
        base.copyOfRange(0,2)+byteArrayOf(255.toByte(),marker.toByte(),((data.size+2) shr 8).toByte(),(data.size+2).toByte())+data+base.copyOfRange(2,base.size)

    @Test fun androidLikeIccAndCommentsRemovedWithoutChangingImage() {
        val input=jpeg()
        val baseline=requireNotNull(sanitizeCloudJpeg(input))
        val icc=withSegment(input,0xe2,"ICC_PROFILE\u0000".toByteArray()+byteArrayOf(1,1,7,9,11))
        val comment=withSegment(icc,0xfe,"SYNTHETIC".toByteArray())
        val result=requireNotNull(sanitizeCloudJpeg(comment))
        assertEquals(2,result.strippedSegments)
        assertEquals(960,result.width)
        assertEquals(440,result.height)
        assertArrayEquals(baseline.bytes,result.bytes)
    }
    @Test fun malformedMetadataAndOversizedDimensionsRejected() {
        val input=jpeg()
        val broken=input.copyOfRange(0,2)+byteArrayOf(255.toByte(),0xe2.toByte(),0x7f,0x7f)+input.copyOfRange(2,input.size)
        assertNull(sanitizeCloudJpeg(broken))
        val big=input.copyOf()
        val sof=(2 until big.lastIndex).first { big[it]==0xff.toByte() && big[it+1]==0xc0.toByte() }
        // SOF marker + two length bytes + precision + two height bytes + two width bytes.
        big[sof+7]=0x06; big[sof+8]=0x41 // 1601px, rejected before scan.
        assertNull(sanitizeCloudJpeg(big))
        assertNull(sanitizeCloudJpeg(input+byteArrayOf(0)))
    }
}
