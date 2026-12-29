package ru.qmods.anixq.tv.ui

import org.junit.Assert.*
import org.junit.Test
import ru.qmods.anixq.tv.data.ocr.OcrText

class FrameTranslationGeometryRegressionTest {
    private fun label(l:Float,t:Float,r:Float,b:Float)=FrameTranslatedLabel(
        "はい","Да",OcrText("はい",l,t,r,b)
    )
    @Test fun fitUsesLetterboxAndNativeVideoCoordinates() {
        val viewport=checkNotNull(aspectFrameViewport(1920,1200,1920f,1080f,false))
        assertEquals(60f,viewport.top,.01f)
        val anchors=checkNotNull(layoutFrameTranslation(listOf(label(.25f,.25f,.5f,.5f)),viewport,1920,1200))
        assertEquals(FramePixelRect(480,330,960,600),anchors.single().box)
        assertEquals(FramePixelRect(0,60,1920,1140),anchors.single().visible)
    }
    @Test fun zoomClipsPartialLabelsAndRejectsOffscreenText() {
        val viewport=checkNotNull(aspectFrameViewport(800,800,1280f,720f,true))
        assertTrue(viewport.left<0)
        assertNull(layoutFrameTranslation(listOf(label(.05f,.3f,.1f,.4f)),viewport,800,800))
        val partial=checkNotNull(layoutFrameTranslation(listOf(label(.1f,.3f,.3f,.4f)),viewport,800,800)).single()
        assertEquals(0,partial.box.left)
        val placed=checkNotNull(placeMeasuredFrameLabels(listOf(partial),listOf(FrameMeasuredLabel(150,90)))).single()
        assertTrue(placed.left>=0 && placed.top>=0 && placed.left+placed.width<=800 && placed.top+placed.height<=800)
    }
    @Test fun outerSmartZoomAppliesExactlyOnceAroundContainerCenter() {
        val viewport=FrameVideoViewport(1000,500,0f,0f,1000f,500f)
        val bounds=checkNotNull(layoutFrameTranslation(listOf(label(.25f,.25f,.75f,.75f)),viewport,1000,500,1.2f)).single().box
        assertEquals(FramePixelRect(200,100,800,400),bounds)
    }
    @Test fun uncertainOrMalformedBoxesUseCompleteFallbackNotInventedPositions() {
        val viewport=FrameVideoViewport(1000,500,0f,0f,1000f,500f)
        assertNull(layoutFrameTranslation(listOf(label(.1f,.2f,.2f,.3f).copy(box=null)),viewport,1000,500))
        assertNull(layoutFrameTranslation(listOf(label(Float.NaN,.2f,.2f,.3f)),viewport,1000,500))
        assertNull(layoutFrameTranslation(listOf(label(.1f,.2f,.104f,.3f)),viewport,1000,500))
        assertNull(layoutFrameTranslation(listOf(label(.1f,.2f,.2f,.3f)),null,1000,500))
        assertNull(layoutFrameTranslation(listOf(label(.1f,.2f,.2f,.3f)),viewport,1000,500,Float.NaN))
    }
    @Test fun actualMeasuredCollisionUsesFallbackWhileSeparatedLabelsRemainLocalized() {
        val viewport=FrameVideoViewport(1000,500,0f,0f,1000f,500f)
        val overlapping=checkNotNull(layoutFrameTranslation(listOf(
            label(.2f,.3f,.4f,.5f),label(.3f,.35f,.5f,.55f)),viewport,1000,500))
        assertNull(placeMeasuredFrameLabels(overlapping,listOf(FrameMeasuredLabel(240,110),FrameMeasuredLabel(240,110))))
        val separated=checkNotNull(layoutFrameTranslation(listOf(
            label(.1f,.3f,.2f,.5f),label(.75f,.3f,.85f,.5f)),viewport,1000,500))
        val placements=checkNotNull(placeMeasuredFrameLabels(separated,listOf(FrameMeasuredLabel(130,100),FrameMeasuredLabel(130,100))))
        assertTrue(placements[0].left+placements[0].width<placements[1].left)
        assertNull(placeMeasuredFrameLabels(separated,listOf(FrameMeasuredLabel(1001,100),FrameMeasuredLabel(130,100))))
    }
}
