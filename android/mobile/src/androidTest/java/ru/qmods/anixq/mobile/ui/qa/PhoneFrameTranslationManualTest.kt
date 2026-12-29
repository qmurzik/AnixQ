package ru.qmods.anixq.mobile.ui.qa

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Actual phone UI/controller with generated local media. The live test uses exactly one
 * opt-in cloud OCR request against configured gateway, not injected result or user frame. */
@RunWith(AndroidJUnit4::class)
class PhoneFrameTranslationManualTest {
    @get:Rule val compose=createAndroidComposeRule<PhoneFrameTranslationHarnessActivity>()
    @Test fun noResultDoesNotAdvertiseClearTranslation() {
        waitForVideo()
        enterTranslationMenu()
        compose.onNodeWithText("Перевести текущий кадр").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Убрать перевод").assertDoesNotExist()
        compose.onNodeWithText("Показать весь перевод").assertDoesNotExist()
    }
    @Test fun optedInManualCloudTranslationIsVisibleAndReopenable() {
        assumeTrue("Live synthetic OCR request disabled; pass anixqLivePhoneOcr=true explicitly.",
            InstrumentationRegistry.getArguments().getString("anixqLivePhoneOcr")=="true")
        waitForVideo()
        val before=screen()
        try {
            saveScreenshot("phone-before.png",before)
            val baseline=IntArray(before.width*before.height)
            before.getPixels(baseline,0,before.width,0,0,before.width,before.height)
            assertTrue("Underlying generated video is not visibly present",
                baseline.count{Color.blue(it)>35 && Color.blue(it)>Color.red(it)+15}>baseline.size/10)
            enterTranslationMenu()
            compose.onNodeWithText("Убрать перевод").assertDoesNotExist()
            clickSheet("Режим распознавания")
            clickSheet("Облачный")
            clickSheet("Разрешить отправку кадров")
            clickSheet("Перевести текущий кадр")
            try {
                compose.waitUntil(45_000) { compose.activity.controller.state.value.hasResult }
            } catch (failure:Throwable) {
                val status=compose.activity.controller.state.value
                screen().let { try { saveScreenshot("phone-result.png",it) } finally { it.recycle() } }
                throw AssertionError("Real phone OCR produced no result: status=${status.status}, working=${status.working}",failure)
            }
            compose.onNodeWithTag("frame-translation-result").assertIsDisplayed()
            val actual=checkNotNull(compose.activity.controller.state.value.resultText)
            assertTrue("Real synthetic result did not preserve both Russian options",
                Regex("(?<![а-яё])да(?![а-яё])").containsMatchIn(actual.lowercase()) &&
                    Regex("(?<![а-яё])нет(?![а-яё])").containsMatchIn(actual.lowercase()))
            compose.onNodeWithText("Перевести текущий кадр").assertDoesNotExist()
            compose.waitForIdle()
            val after=screen()
            try {
                saveScreenshot("phone-result.png",after)
                val diff=centralPixelChanges(before,after)
                assertTrue("Phone card has semantics but is not visibly composed over the video: diff=$diff",
                    diff>maxOf(100,before.width*before.height/2000))
            } finally { after.recycle() }
            enterTranslationMenu()
            clickSheet("Показать весь перевод")
            compose.onNodeWithText("Назад").performScrollTo().assertIsDisplayed()
            assertTrue("Full result was not exposed in reopened sheet",
                compose.onAllNodesWithText(actual).fetchSemanticsNodes().isNotEmpty())
            compose.waitForIdle()
            screen().let { try { saveScreenshot("phone-reopened.png",it) } finally { it.recycle() } }
            clickSheet("Назад")
            clickSheet("Убрать перевод")
            compose.waitUntil(5_000) { !compose.activity.controller.state.value.hasResult }
            compose.onNodeWithTag("frame-translation-result").assertDoesNotExist()
            compose.waitForIdle()
            screen().let { try { saveScreenshot("phone-cleared.png",it) } finally { it.recycle() } }
            enterTranslationMenu()
            compose.onNodeWithText("Убрать перевод").assertDoesNotExist()
            compose.onNodeWithText("Показать весь перевод").assertDoesNotExist()
        } finally { before.recycle() }
    }
    private fun waitForVideo() {
        compose.waitUntil(25_000) { compose.activity.ready || compose.activity.loadError!=null }
        assertNull("Local synthetic clip failed to load",compose.activity.loadError)
        assertTrue("No native frame ready for manual action",compose.activity.ready)
        compose.waitForIdle()
        // First decoder callback can precede the composed SurfaceFlinger frame.
        android.os.SystemClock.sleep(350)
        compose.waitForIdle()
    }
    private fun enterTranslationMenu() {
        compose.onNodeWithText("Ещё").performClick()
        clickSheet("Перевод надписей")
    }
    private fun clickSheet(label:String) { compose.onNodeWithText(label).performScrollTo().performClick() }
    private fun screen():Bitmap {
        val raw=checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        return try { checkNotNull(raw.copy(Bitmap.Config.ARGB_8888,false)) } finally { raw.recycle() }
    }
    private fun saveScreenshot(name:String,bitmap:Bitmap) {
        val dir=File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"phone-frame-qa")
        dir.mkdirs()
        File(dir,name).outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }
    private fun centralPixelChanges(first:Bitmap,second:Bitmap):Int {
        assertEquals(first.width,second.width);assertEquals(first.height,second.height)
        val x=first.width/5;val y=first.height/5
        val w=first.width-2*x;val h=first.height-2*y
        val a=IntArray(w*h);val b=IntArray(w*h)
        first.getPixels(a,0,w,x,y,w,h);second.getPixels(b,0,w,x,y,w,h)
        return a.indices.count { i -> maxOf(kotlin.math.abs(Color.red(a[i])-Color.red(b[i])),
            kotlin.math.abs(Color.green(a[i])-Color.green(b[i])),
            kotlin.math.abs(Color.blue(a[i])-Color.blue(b[i])))>30 }
    }
}
