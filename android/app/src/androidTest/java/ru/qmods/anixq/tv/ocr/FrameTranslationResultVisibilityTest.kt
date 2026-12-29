package ru.qmods.anixq.tv.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.media3.common.Player
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.ui.FrameTranslationOverlay
import ru.qmods.anixq.tv.ui.FrameTranslatedLabel
import ru.qmods.anixq.tv.ui.frameVideoViewport
import ru.qmods.anixq.tv.data.ocr.OcrText
import ru.qmods.anixq.tv.ui.FrameTranslationState
import ru.qmods.anixq.tv.upscale.UpscaleHarnessActivity
import java.io.File

/**
 * Regression for successful OCR state but no on-screen result. A real paused local video's
 * SurfaceView is hosted inside Compose AndroidView, then the production result card is layered
 * over it. Verify the actual composed SCREEN rather than the presence of a child view only.
 * All media and translation strings are synthetic; no network.
 */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FrameTranslationResultVisibilityTest {
    @Test fun resultIsReadableAbovePausedVideoAndClears() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clip = File(instrumentation.targetContext.cacheDir, "frame-translation-result-test.mp4")
        instrumentation.context.assets.open("frame-translation.mp4").use { input ->
            clip.outputStream().use { output -> input.copyTo(output) }
        }
        val state = mutableStateOf(FrameTranslationState())
        val result = listOf("Подтверждённый перевод", "Да", "Нет")
        val expected = result.joinToString("\n")
        var owners: ComposeOwners? = null
        try {
            ActivityScenario.launch(UpscaleHarnessActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val player = activity.engine.view
                    (player.parent as? ViewGroup)?.removeView(player)
                    val owner = ComposeOwners()
                    owners = owner
                    val compose = ComposeView(activity)
                    compose.setViewTreeLifecycleOwner(owner)
                    compose.setViewTreeSavedStateRegistryOwner(owner)
                    compose.setContent {
                        Box(Modifier.fillMaxSize()) {
                            AndroidView(factory = { player }, modifier = Modifier.fillMaxSize())
                            // Test the production coordinate-aware overlay, including its readable fallback.
                            if(state.value.hasResult) FrameTranslationOverlay(state.value,Modifier.fillMaxSize().zIndex(20f))
                        }
                    }
                    activity.setContentView(compose)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    // 4–7s in the fixture is deliberately blank, for unambiguous pixel evidence.
                    activity.engine.load(clip.toURI().toString(), 5.0, upscale = 0, headers = emptyMap())
                }
                val startDeadline = SystemClock.elapsedRealtime() + 20_000
                var ready = false
                var error: String? = null
                while (!ready && error == null && SystemClock.elapsedRealtime() < startDeadline) {
                    scenario.onActivity { activity ->
                        error = activity.error
                        ready = activity.engine.firstFrame && activity.engine.exo.playbackState == Player.STATE_READY
                        if (ready) activity.engine.pause()
                    }
                    if (!ready) SystemClock.sleep(100)
                }
                assertNull("Local fixture failed to decode", error)
                assertTrue("No video frame for overlay regression", ready)
                settle()
                val before = screen()
                try {
                    saveSyntheticEvidence("overlay-before.png",before)
                    // Avoid vacuous passing on an already black/hidden video surface.
                    assertTrue("Underlying video is not visibly present", countBlue(before) > before.width * before.height / 8)
                    scenario.onActivity {
                        state.value = FrameTranslationState(translatedLines = result)
                        assertTrue(state.value.hasResult)
                        assertEquals(expected,state.value.resultText)
                    }
                    settle()
                    val bounds = awaitResultBounds(result.first())
                    assertTrue("Result text has no visible screen bounds", bounds.width() > 0 && bounds.height() > 0)
                    val after = screen()
                    try {
                        saveSyntheticEvidence("overlay-result.png",after)
                        val area=Rect(bounds)
                        assertTrue("Result is outside the visible screen", area.intersect(0,0,after.width,after.height))
                        val changes = pixelChanges(before,after,area)
                        val minimum = maxOf(40,area.width()*area.height()/100)
                        assertTrue("Result accessible but not visible over video: changed pixels=$changes, required=$minimum",
                            changes >= minimum)
                        assertTrue("White translated glyphs are not visibly drawn within result bounds",
                            whitePixels(after,area) > whitePixels(before,area)+20)
                        scenario.onActivity {
                            state.value = FrameTranslationState()
                            assertFalse(state.value.hasResult)
                        }
                        settle()
                        assertNull("Cleared translation remains in accessibility tree", findResultBounds(result.first()))
                        val cleared = screen()
                        try {
                            saveSyntheticEvidence("overlay-cleared.png",cleared)
                            assertTrue("Cleared translation still changes video pixels",
                                pixelChanges(before,cleared,area) < maxOf(20,changes/3))
                        } finally { cleared.recycle() }
                    } finally { after.recycle() }

                    // Two reliable boxes at distant positions must remain separate, not become a
                    // centered fallback card. Use the actual video surface's layout coordinates.
                    val localized=listOf(
                        FrameTranslatedLabel("左","Левый перевод",OcrText("左",.12f,.20f,.35f,.34f)),
                        FrameTranslatedLabel("右","Правый перевод",OcrText("右",.65f,.58f,.88f,.72f)),
                    )
                    scenario.onActivity { activity ->
                        val viewport=checkNotNull(activity.engine.frameVideoViewport()) { "Native video viewport unavailable" }
                        state.value=FrameTranslationState(translatedLines=localized.map{it.translated},
                            translatedLabels=localized,videoViewport=viewport)
                    }
                    settle()
                    val left=awaitResultBounds("Левый перевод")
                    val right=awaitResultBounds("Правый перевод")
                    assertTrue("Safe OCR boxes must remain separately positioned, not collapse into one card",
                        left.centerX()<right.centerX()-before.width/8 && left.centerY()<right.centerY()-before.height/10)
                    assertFalse("Localized labels overlap",Rect.intersects(left,right))
                    val localizedScreen=screen()
                    try {
                        saveSyntheticEvidence("overlay-localized.png",localizedScreen)
                        for (bounds in listOf(left,right)) {
                            val area=Rect(bounds)
                            assertTrue("Localized label outside screen",area.intersect(0,0,localizedScreen.width,localizedScreen.height))
                            assertTrue("Localized Russian glyphs not composed on video",
                                whitePixels(localizedScreen,area)>whitePixels(before,area)+20)
                            assertTrue("Localized label pixels unchanged",
                                pixelChanges(before,localizedScreen,area)>maxOf(40,area.width()*area.height()/100))
                        }
                    } finally { localizedScreen.recycle() }
                    scenario.onActivity { state.value=FrameTranslationState() }
                    settle()
                    assertNull("Cleared left translation remains",findResultBounds("Левый перевод"))
                    assertNull("Cleared right translation remains",findResultBounds("Правый перевод"))
                } finally { before.recycle() }
                scenario.onActivity { owners?.destroy(); owners=null }
            }
        } finally { clip.delete() }
    }

    private fun settle() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(400)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun screen(): Bitmap {
        val screenshot=checkNotNull(
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        ) { "Synthetic test window screenshot unavailable" }
        return try {
            // Some Android implementations return hardware-backed bitmaps; readPixels needs software.
            checkNotNull(screenshot.copy(Bitmap.Config.ARGB_8888,false))
        } finally { screenshot.recycle() }
    }

    private fun saveSyntheticEvidence(name:String,bitmap:Bitmap) {
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"frame-qa")
        dir.mkdirs()
        File(dir,name).outputStream().use { out ->
            assertTrue("Saving synthetic screenshot evidence failed",bitmap.compress(Bitmap.CompressFormat.PNG,100,out))
        }
    }

    private fun findResultBounds(phrase:String): Rect? {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return null
        fun visit(node:AccessibilityNodeInfo):Rect? {
            val matching = node.text?.contains(phrase)==true || node.contentDescription?.contains(phrase)==true
            for(i in 0 until node.childCount) {
                val child=node.getChild(i) ?: continue
                try { visit(child)?.let { return it } } finally { child.recycle() }
            }
            if(!matching || !node.isVisibleToUser) return null
            return Rect().also { node.getBoundsInScreen(it) }
        }
        return try { visit(root) } finally { root.recycle() }
    }

    private fun awaitResultBounds(phrase:String):Rect {
        val deadline=SystemClock.elapsedRealtime()+5_000
        while(SystemClock.elapsedRealtime()<deadline) {
            findResultBounds(phrase)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Production result card did not publish visible translated text")
    }

    private fun countBlue(bitmap:Bitmap):Int {
        val values=IntArray(bitmap.width*bitmap.height)
        bitmap.getPixels(values,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        return values.count { Color.blue(it)>35 && Color.blue(it)>Color.red(it)+15 }
    }

    private fun pixelChanges(first:Bitmap,second:Bitmap,rect:Rect):Int {
        assertEquals(first.width,second.width);assertEquals(first.height,second.height)
        val width=rect.width(); val height=rect.height()
        val a=IntArray(width*height); val b=IntArray(width*height)
        first.getPixels(a,0,width,rect.left,rect.top,width,height)
        second.getPixels(b,0,width,rect.left,rect.top,width,height)
        return a.indices.count { i -> maxOf(kotlin.math.abs(Color.red(a[i])-Color.red(b[i])),
            kotlin.math.abs(Color.green(a[i])-Color.green(b[i])),kotlin.math.abs(Color.blue(a[i])-Color.blue(b[i])))>30 }
    }

    private fun whitePixels(bitmap:Bitmap,rect:Rect):Int {
        val width=rect.width(); val height=rect.height()
        val colors=IntArray(width*height)
        bitmap.getPixels(colors,0,width,rect.left,rect.top,width,height)
        return colors.count { minOf(Color.red(it),Color.green(it),Color.blue(it))>=200 }
    }

    /** UpscaleHarnessActivity is a plain Activity. Provide real view-tree lifecycle+saved-state
     * owners for its test-only ComposeView without changing any production/debug Activity. */
    private class ComposeOwners : SavedStateRegistryOwner {
        private val lifecycleRegistry=LifecycleRegistry(this)
        private val controller=SavedStateRegistryController.create(this)
        override val lifecycle:Lifecycle get()=lifecycleRegistry
        override val savedStateRegistry get()=controller.savedStateRegistry
        init {
            controller.performAttach()
            controller.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        fun destroy() { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
    }
}
