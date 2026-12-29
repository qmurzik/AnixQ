package ru.qmods.anixq.tv.ui

import org.junit.Assert.*
import org.junit.Test

class CloudFrameCandidateTest {
    private fun blank(value:Int=18)=IntArray(160*90){value}
    private fun sign(offset:Int=0):IntArray {
        val image=blank()
        // Synthetic small clusters of vertical and horizontal glyph-like strokes.
        for (c in 0 until 8) {
            val x0=24+c*12+offset
            for (y in 25 until 43) for(x in x0 until x0+9) {
                if(x==x0 || x==x0+8 || y==25 || y==33 || y==42 || (x-x0==4 && y in 27..40)) image[y*160+x]=242
            }
        }
        return image
    }
    private fun signature(image:IntArray)=requireNotNull(cloudSignatureFromLuma(image,160,90))

    @Test fun flatImageAndGradientAreNotCandidates() {
        assertFalse(signature(blank()).candidate)
        assertFalse(signature(IntArray(160*90){it%160}).candidate)
    }
    @Test fun textLikeStillSignRequiresStableForeground() {
        val a=signature(sign())
        assertTrue(a.candidate)
        assertTrue(sameCloudCandidate(a,signature(sign())))
        assertFalse(sameCloudCandidate(a,signature(blank())))
        assertFalse(sameCloudCandidate(a,signature(sign(32))))
    }
    @Test fun minorIlluminationChangeDoesNotResendStillSign() {
        val a=sign()
        assertTrue(sameCloudCandidate(signature(a),signature(a.map{(it+5).coerceAtMost(255)}.toIntArray())))
    }
    @Test fun capsEncoderEdgeAndPixelArea() {
        assertEquals(1280 to 720,cloudFrameEncodingSize(1920,1080))
        val (w,h)=requireNotNull(cloudFrameEncodingSize(1280,960))
        assertTrue(w<=1280 && h<=1280 && w*h<=921600)
        assertEquals(640 to 360,cloudFrameEncodingSize(640,360))
        assertNull(cloudFrameEncodingSize(0,720))
    }
}
