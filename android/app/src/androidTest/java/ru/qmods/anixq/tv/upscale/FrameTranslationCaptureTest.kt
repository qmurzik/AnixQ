package ru.qmods.anixq.tv.upscale

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.SurfaceView
import android.view.WindowManager
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.qmods.anixq.tv.ui.ExoEngine
import ru.qmods.anixq.tv.ui.captureTranslationFrame
import java.io.File

/**
 * Real decoder/surface smoke test, using a local deterministic silent H264 fixture.
 * No cloud provider, account, model download, or external media required.
 */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FrameTranslationCaptureTest {
    @Test fun onlyReadyUnprotectedVideoProducesABoundedFrame() {
        assumeTrue(Build.VERSION.SDK_INT >= 24)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clip = File(instrumentation.targetContext.cacheDir, "frame-translation.mp4")
        instrumentation.context.assets.open("frame-translation.mp4").use { input ->
            clip.outputStream().use { output -> input.copyTo(output) }
        }
        try {
            ActivityScenario.launch(UpscaleHarnessActivity::class.java).use { scenario ->
                lateinit var engine: ExoEngine
                scenario.onActivity { engine = it.engine }
                assertNoFrame(capture(engine, 960), "Idle player leaked a frame")

                scenario.onActivity { a ->
                    a.engine.load(clip.toURI().toString(), 1.0, upscale = 0, headers = emptyMap())
                }
                val deadline = SystemClock.elapsedRealtime() + 20_000
                var ready = false
                var error: String? = null
                while (!ready && error == null && SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity { a ->
                        ready = a.engine.firstFrame && a.engine.exo.playbackState == Player.STATE_READY
                        error = a.error
                        if (ready) a.engine.pause()
                    }
                    if (!ready) SystemClock.sleep(100)
                }
                assertNull("Failed local video playback", error)
                assertTrue("No ready video frame", ready)
                // onRenderedFirstFrame can precede SurfaceFlinger's readable buffer. Wait one
                // short vsync window before asking for the same paused ready frame.
                SystemClock.sleep(250)
                val picture = checkNotNull(capture(engine, 960)) { "Ready video yielded no copy" }
                try {
                    assertEquals(960, picture.width)
                    assertEquals(540, picture.height)
                    val pixels = IntArray(picture.width * picture.height)
                    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                    assertTrue("Captured image black or blank", pixels.count {
                        android.graphics.Color.blue(it) > 60 && android.graphics.Color.blue(it) > android.graphics.Color.red(it) + 10
                    } > pixels.size / 4)
                    assertTrue("Bright dialogue pixels not visible", pixels.count {
                        android.graphics.Color.green(it) > 140 && android.graphics.Color.blue(it) > 180
                    } > 100)
                } finally { picture.recycle() }

                // A seek from the first text scene into the blank scene must change capture output.
                // Resume briefly so the decoder actually submits the new frame, not just a new position.
                scenario.onActivity { a -> a.engine.seek(5.0); a.engine.play() }
                val blankDeadline = SystemClock.elapsedRealtime() + 10_000
                var blankReady = false
                while (!blankReady && SystemClock.elapsedRealtime() < blankDeadline) {
                    scenario.onActivity { a ->
                        blankReady = a.engine.exo.playbackState == Player.STATE_READY && a.engine.position > 5.2
                        if (blankReady) a.engine.pause()
                    }
                    if (!blankReady) SystemClock.sleep(50)
                }
                assertTrue("Decoder did not reach blank scene", blankReady)
                SystemClock.sleep(250)
                val blank = checkNotNull(capture(engine, 960)) { "Blank scene capture unavailable" }
                try {
                    val pixels = IntArray(blank.width * blank.height)
                    blank.getPixels(pixels, 0, blank.width, 0, 0, blank.width, blank.height)
                    assertTrue("Old bright text remained after seek", pixels.count {
                        android.graphics.Color.green(it) > 140 && android.graphics.Color.blue(it) > 180
                    } < 100)
                } finally { blank.recycle() }

                // Flag a local non-DRM test window secure. Must deny; no alternate source allowed.
                scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                instrumentation.waitForIdleSync()
                assertNoFrame(capture(engine, 960), "Secure window yielded a frame")
                scenario.onActivity { it.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(250)
                checkNotNull(capture(engine, 960)) { "Clearing secure flag did not restore permitted capture" }.recycle()

                // For the asynchronous SurfaceView branch, stop in the same main-loop task
                // after scheduling capture and before PixelCopy can deliver its callback.
                var asyncSurface = false
                scenario.onActivity { asyncSurface = it.engine.view.videoSurfaceView is SurfaceView }
                if (asyncSurface) {
                    runBlocking {
                        withContext(Dispatchers.Main) {
                            withTimeout(5000) {
                                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                                    engine.captureTranslationFrame(960)
                                }
                                engine.exo.stop()
                                assertNoFrame(pending.await(), "An obsolete capture completed after stop")
                            }
                        }
                    }
                } else {
                    scenario.onActivity { it.engine.exo.stop() }
                }
                assertNoFrame(capture(engine, 960), "Stopped player yielded its stale frame")
            }
        } finally { clip.delete() }
    }

    private fun capture(engine: ExoEngine, maxEdge: Int): Bitmap? =
        runBlocking {
            withTimeout(5000) {
                withContext(Dispatchers.Main) { engine.captureTranslationFrame(maxEdge) }
            }
        }

    private fun assertNoFrame(bitmap: Bitmap?, message: String) {
        try { assertNull(message, bitmap) } finally { bitmap?.recycle() }
    }
}
