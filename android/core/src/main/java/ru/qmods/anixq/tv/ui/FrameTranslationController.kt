package ru.qmods.anixq.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import ru.qmods.anixq.tv.data.FrameTextTranslator
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.ocr.FrameOcrEngine
import ru.qmods.anixq.tv.data.ocr.OcrScript
import ru.qmods.anixq.tv.data.ocr.OcrText
import kotlin.math.max
import kotlin.math.roundToInt

val frameTranslationScripts = listOf(
    OcrScript.JAPANESE to "Японский",
    OcrScript.CHINESE to "Китайский",
    OcrScript.KOREAN to "Корейский",
)
fun OcrScript.frameLanguageLabel(): String = frameTranslationScripts.firstOrNull { it.first == this }?.second ?: languageTag

data class FrameTranslationState(
    val automatic: Boolean = false,
    val script: OcrScript = OcrScript.JAPANESE,
    val working: Boolean = false,
    val hasResult: Boolean = false,
)

internal data class FrameLabel(val block: OcrText, val translated: String)
internal data class FrameLabelRect(val left: Int, val top: Int, val width: Int, val height: Int)

/** Work with the actual video's local layout, not the display or the Compose container.
 * A zoomed video may extend beyond the container. Discard out-of-view labels; clamp visible ones. */
internal fun frameLabelRect(
    block: OcrText, videoX: Int, videoY: Int, videoW: Int, videoH: Int,
    parentW: Int, parentH: Int, minWidth: Int,
): FrameLabelRect? {
    if (videoW <= 0 || videoH <= 0 || parentW <= 0 || parentH <= 0) return null
    if (!listOf(block.left, block.top, block.right, block.bottom).all { it.isFinite() }) return null
    if (block.right <= block.left || block.bottom <= block.top || block.right <= 0f || block.bottom <= 0f || block.left >= 1f || block.top >= 1f) return null
    val l = videoX + (block.left.coerceIn(0f,1f) * videoW).roundToInt()
    val r = videoX + (block.right.coerceIn(0f,1f) * videoW).roundToInt()
    val t = videoY + (block.top.coerceIn(0f,1f) * videoH).roundToInt()
    val b = videoY + (block.bottom.coerceIn(0f,1f) * videoH).roundToInt()
    val visibleLeft = max(0, videoX)
    val visibleRight = minOf(parentW, videoX + videoW)
    val visibleTop = max(0, videoY)
    val visibleBottom = minOf(parentH, videoY + videoH)
    if (visibleRight <= visibleLeft || visibleBottom <= visibleTop) return null
    if (l >= visibleRight || r <= visibleLeft || t >= visibleBottom || b <= visibleTop) return null
    val width = max(r-l, minWidth).coerceIn(1, visibleRight-visibleLeft)
    val height = max(1, minOf(b-t, visibleBottom-visibleTop))
    return FrameLabelRect(((l+r-width)/2).coerceIn(visibleLeft, visibleRight-width),
        t.coerceIn(visibleTop, visibleBottom-height), width, height)
}

internal fun isTextForFrameScript(value: String, script: OcrScript): Boolean {
    if (value.length < 2) return false
    return when (script) {
        OcrScript.KOREAN -> value.any { it in '\uac00'..'\ud7af' || it in '\u1100'..'\u11ff' || it in '\u3130'..'\u318f' }
        OcrScript.CHINESE -> value.any { it in '\u3400'..'\u4dbf' || it in '\u4e00'..'\u9fff' }
        OcrScript.JAPANESE -> value.any { it in '\u3040'..'\u30ff' || it in '\u3400'..'\u9fff' || it in '\uff66'..'\uff9f' }
        else -> false
    }
}

internal fun sameFrameText(previous: OcrText, current: OcrText): Boolean {
    fun canonical(text: String) = text.filterNot { it.isWhitespace() }
    return canonical(previous.text) == canonical(current.text) &&
        kotlin.math.abs((previous.left+previous.right-current.left-current.right)/2) < .1f &&
        kotlin.math.abs((previous.top+previous.bottom-current.top-current.bottom)/2) < .1f
}

internal fun frameCaptureSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0 || maxEdge < 32) return null
    val scale = (maxEdge.toFloat()/max(width,height)).coerceAtMost(1f)
    return (width*scale).roundToInt().coerceAtLeast(1) to (height*scale).roundToInt().coerceAtLeast(1)
}

/** The only capture entry for OCR. No screen recording, URL reads, surface swaps or secure-content fallback.
 * Ownership transfers to the caller only when the callback completes successfully. */
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@OptIn(UnstableApi::class)
suspend fun ExoEngine.captureTranslationFrame(maxEdge: Int): Bitmap? {
    if (maxEdge !in 64..1280) return null
    val surface = view.videoSurfaceView ?: return null
    val hostActivity = generateSequence(view.rootView.context) { c ->
        (c as? android.content.ContextWrapper)?.baseContext?.takeIf { it !== c }
    }.filterIsInstance<android.app.Activity>().firstOrNull()
    val current = exo
    val currentLoad = loadedAt
    fun safeToCopy(): Boolean =
        firstFrame && exo === current && loadedAt == currentLoad && current.playbackState == Player.STATE_READY &&
            view.isAttachedToWindow && view.isShown && surface.isAttachedToWindow && view.videoSurfaceView === surface &&
            current.currentMediaItem?.localConfiguration?.drmConfiguration == null && !current.isPlayingAd &&
            (((view.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) == 0 &&
            (((hostActivity?.window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) == 0)
    if (!safeToCopy()) return null
    val size = exo.videoSize
    val (w,h) = frameCaptureSize(
        size.width.takeIf { it > 0 } ?: surface.width,
        size.height.takeIf { it > 0 } ?: surface.height, maxEdge,
    ) ?: return null
    if (surface is TextureView) return runCatching {
        if (surface.isAvailable && safeToCopy()) surface.getBitmap(w,h) else null
    }.getOrNull()
    if (surface !is SurfaceView || Build.VERSION.SDK_INT < 24 || !surface.holder.surface.isValid) return null
    return suspendCancellableCoroutine { continuation ->
        val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surface, bitmap, { code ->
                if (code == PixelCopy.SUCCESS && continuation.isActive && safeToCopy()) {
                    continuation.resume(bitmap) { _, undelivered, _ -> undelivered?.recycle() }
                } else {
                    bitmap.recycle()
                    if (continuation.isActive) continuation.resume(null) { _, _, _ -> }
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            if (continuation.isActive) continuation.resume(null) { _, _, _ -> }
        }
    }
}

/** A playback-scoped controller, all public functions called on the player UI/main thread.
 * Model/network work is opt-in. A single job owns the bitmap until OCR completes. */
@OptIn(UnstableApi::class)
class FrameTranslationController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    private val mutable = MutableStateFlow(FrameTranslationState())
    val state = mutable.asStateFlow()
    private var ocr: FrameOcrEngine? = null
    private var translator: FrameTextTranslator? = null
    private var prepared: OcrScript? = null
    private var player: Player? = null
    private var engine: ExoEngine? = null
    private var engineLoad = 0L
    private var generation = 0L
    private var job: Job? = null
    private var manualPending = false
    private var manualResult = false
    private var closed = false
    private var nextScanAt = 0L
    private var lastBlocks: List<OcrText>? = null
    private var lastFrameHash: Long? = null
    private var overlay: TranslationOverlay? = null
    private val discontinuityListener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            invalidate()
        }
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) { invalidate() }
    }

    private fun networkReady(): Boolean {
        val client = translator ?: FrameTextTranslator().also { translator = it }
        if (!client.isConfigured) say("Перевод недоступен: сервер не настроен")
        return client.isConfigured
    }

    fun setScript(script: OcrScript) {
        if (closed || script == mutable.value.script) return
        invalidate()
        mutable.value = mutable.value.copy(script = script, automatic = false)
        prepared = null
    }

    /** Menu action is explicit consent to send only recognized text, never an image. */
    fun translateFrame() {
        if (closed || !networkReady()) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = false)
        manualPending = true
        say("Перевод кадра…")
    }

    fun toggleAutomatic() {
        if (closed) return
        val on = !mutable.value.automatic
        if (on && !networkReady()) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = on)
        say(if (on) "Автоперевод надписей включён" else "Автоперевод выключен")
    }

    fun clear() {
        if (closed) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = false)
    }

    /** Stop frame/network work immediately when the app leaves foreground. Keep the opt-in locally. */
    fun suspendCapture() { if (!closed) invalidate() }

    private fun clearLabels() {
        overlay?.clear()
        mutable.value = mutable.value.copy(hasResult = false)
        manualResult = false
    }

    private fun invalidate() {
        generation++
        manualPending = false
        lastBlocks = null
        lastFrameHash = null
        nextScanAt = 0L
        clearLabels()
        // Don't overlap recognition jobs. SDKs may retain the Bitmap until their own task ends.
        job?.cancel()
    }

    private fun attach(e: ExoEngine?) {
        val current = e?.exo
        if (e === engine && current === player && (e == null || engineLoad == e.loadedAt)) return
        val keepPending = manualPending && job?.isActive != true && engine == null && e != null
        invalidate()
        if (keepPending) manualPending = true
        runCatching { player?.removeListener(discontinuityListener) }
        overlay?.dispose()
        overlay = null
        engine = e
        player = current
        engineLoad = e?.loadedAt ?: 0L
        current?.addListener(discontinuityListener)
    }

    /** May be called every 250ms. No frame work unless opt-in and actually visible/ready. */
    fun tick(e: ExoEngine?, visible: Boolean, ready: Boolean, playing: Boolean, menuOpen: Boolean) {
        if (closed) return
        attach(e)
        if (!visible || e == null || !e.view.isAttachedToWindow) {
            if (mutable.value.working || mutable.value.hasResult || manualPending) invalidate()
            return
        }
        if (!ready || e.isBuffering || !e.firstFrame) {
            if (mutable.value.hasResult || job?.isActive == true) invalidate()
            return
        }
        if (manualResult && playing) { clearLabels(); lastBlocks = null; lastFrameHash = null }
        // Menus and gestures retain their original semantics. A manual request awaits menu dismissal.
        if (menuOpen) {
            if (mutable.value.automatic && (mutable.value.hasResult || job?.isActive == true)) invalidate()
            return
        }
        val manual = manualPending
        if (!manual && (!mutable.value.automatic || !playing)) return
        if (job?.isCompleted == false || SystemClock.elapsedRealtime() < nextScanAt) return
        manualPending = false
        val script = mutable.value.script
        val ticket = generation
        val edge = if (Store.weakDevice && !manual) 960 else 1280
        nextScanAt = SystemClock.elapsedRealtime() + if (Store.weakDevice) 3200 else 1800
        mutable.value = mutable.value.copy(working = true)
        job = scope.launch {
            var bitmap: Bitmap? = null
            try {
                val reader = ocr ?: FrameOcrEngine(context.applicationContext).also { ocr = it }
                // Prepare first. Never acquire a frame while waiting for the model download.
                if (prepared != script) {
                    val support = reader.support()
                    val ready = support == FrameOcrEngine.Support.SUPPORTED && withTimeoutOrNull(60_000L) {
                        if (!reader.prepare(script)) {
                            say("Загрузка модели распознавания…")
                            while (!reader.prepare(script)) delay(2500L)
                        }
                        true
                    } == true
                    if (!ready) {
                        if (ticket == generation) {
                            mutable.value = mutable.value.copy(automatic = false)
                            say(when (support) {
                                FrameOcrEngine.Support.TV_UNSUPPORTED -> "Локальное распознавание пока недоступно на Android TV"
                                FrameOcrEngine.Support.NO_GOOGLE_PLAY_SERVICES -> "Для распознавания нужны сервисы Google Play"
                                else -> "Модель ещё не готова. Повторите после загрузки"
                            })
                        }
                        return@launch
                    }
                    prepared = script
                }
                if (ticket != generation || engine !== e) return@launch
                val source = e.captureTranslationFrame(edge)
                if (source == null) {
                    if (ticket == generation) { clearLabels(); lastFrameHash = null }
                    if (ticket == generation && manual) say("Этот кадр нельзя распознать")
                    if (ticket == generation && !manual) nextScanAt = SystemClock.elapsedRealtime() + 5000
                    return@launch
                }
                bitmap = source
                val actualFrameAt = e.exo.currentPosition
                val hash = withContext(Dispatchers.Default) { smallFrameHash(source) }
                if (!manual && hash == lastFrameHash) return@launch
                val blocks = reader.recognize(source,script)
                    .filter { isTextForFrameScript(it.text, script) && it.text.length <= 280 }
                    .take(6)
                if (ticket != generation || engine !== e) return@launch
                lastFrameHash = hash
                if (blocks.isEmpty()) {
                    clearLabels()
                    lastBlocks = null
                    if (manual) say("Надписи на выбранном языке не найдены")
                    return@launch
                }
                if (!manual && mutable.value.hasResult && lastBlocks?.let { previous ->
                    previous.size == blocks.size && previous.all { old -> blocks.any { sameFrameText(old,it) } }
                } == true) return@launch
                clearLabels()
                val client = translator ?: return@launch
                val labels = ArrayList<FrameLabel>()
                for (block in blocks) {
                    if (ticket != generation) return@launch
                    val text = client.translate(block.text, script.languageTag)
                    if (!text.isNullOrBlank()) labels.add(FrameLabel(block, text))
                }
                if (ticket != generation || engine !== e || !e.view.isAttachedToWindow) return@launch
                // Recheck long-running automatic results against the CURRENT frame. A static
                // sign can remain visible during a slow request, unlike a brief subtitle.
                // Revalidation uses the same local OCR and sends no extra image or request.
                var visibleLabels: List<FrameLabel> = labels
                if (!manual && kotlin.math.abs(e.exo.currentPosition-actualFrameAt) > 1200L) {
                    source.recycle()
                    bitmap = null
                    val checkFrame = e.captureTranslationFrame(edge) ?: run { lastFrameHash = null; return@launch }
                    bitmap = checkFrame
                    val verificationAt = e.exo.currentPosition
                    val nowBlocks = reader.recognize(checkFrame,script)
                    if (ticket != generation || engine !== e ||
                        kotlin.math.abs(e.exo.currentPosition-verificationAt) > 1500L
                    ) { lastFrameHash = null; return@launch }
                    visibleLabels = labels.mapNotNull { item ->
                        val match = nowBlocks.firstOrNull { sameFrameText(item.block,it) } ?: return@mapNotNull null
                        FrameLabel(match,item.translated)
                    }
                    if (visibleLabels.isEmpty()) { lastFrameHash = null; return@launch }
                }
                if (manual && (e.exo.isPlaying || kotlin.math.abs(e.exo.currentPosition-actualFrameAt) > 400L)) return@launch
                if (visibleLabels.isEmpty()) {
                    if (manual) say("Не удалось получить перевод")
                    lastFrameHash = null
                    return@launch
                }
                val renderer = overlay ?: TranslationOverlay(e).also { overlay = it }
                if (renderer.show(visibleLabels)) {
                    lastBlocks = blocks
                    manualResult = manual
                    mutable.value = mutable.value.copy(hasResult = true)
                } else {
                    lastFrameHash = null
                    if (manual) say("Не удалось расположить перевод на экране")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (ticket == generation) {
                    lastFrameHash = null
                    nextScanAt = SystemClock.elapsedRealtime() + 5000
                    if (manual) say("Не удалось распознать надписи")
                }
            } finally {
                bitmap?.recycle()
                mutable.value = mutable.value.copy(working = false)
            }
        }
    }

    fun dispose() {
        if (closed) return
        closed = true
        invalidate()
        runCatching { player?.removeListener(discontinuityListener) }
        player = null
        engine = null
        overlay?.dispose()
        overlay = null
        val reader = ocr
        val running = job
        if (running?.isCompleted == false) running.invokeOnCompletion { reader?.close() } else reader?.close()
        ocr = null
    }

    private fun smallFrameHash(bitmap: Bitmap): Long {
        val sample = Bitmap.createScaledBitmap(bitmap,32,18,true)
        return try {
            val pixels = IntArray(32*18)
            sample.getPixels(pixels,0,32,0,0,32,18)
            pixels.fold(1125899906842597L) { hash, pixel ->
                hash * 31 + ((Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 24)
            }
        } finally { if (sample !== bitmap) sample.recycle() }
    }
}

/** Native noninteractive label layer; both the video and the labels receive the same outer zoom transform. */
@OptIn(UnstableApi::class)
private class TranslationOverlay(private val engine: ExoEngine) {
    private val parent = engine.view.overlayFrameLayout
    private val layer = FrameLayout(engine.view.context).apply {
        isClickable = false
        isFocusable = false
        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        clipChildren = true
    }
    private var labels: List<FrameLabel> = emptyList()
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> drawLabels() }
    init {
        parent?.addView(layer,FrameLayout.LayoutParams(-1,-1))
        parent?.addOnLayoutChangeListener(layoutListener)
    }
    fun clear() { labels = emptyList(); layer.removeAllViews() }
    fun dispose() {
        clear()
        parent?.removeOnLayoutChangeListener(layoutListener)
        parent?.removeView(layer)
    }
    fun show(values: List<FrameLabel>): Boolean {
        if (parent == null) return false
        labels = values
        drawLabels()
        return layer.childCount > 0
    }

    private fun drawLabels() {
        val root = parent ?: return
        val surface = engine.view.videoSurfaceView ?: return
        if (root.width <= 0 || root.height <= 0 || surface.width <= 0 || surface.height <= 0) return
        // Both views have the PlayerView ancestor. Sum local layout offsets, avoiding screen-scale conversion.
        fun location(view: View): Pair<Int, Int>? {
            var x = 0; var y = 0
            var child: View? = view
            while (child != engine.view && child != null) {
                x += child.left - child.scrollX
                y += child.top - child.scrollY
                child = child.parent as? View
            }
            return if (child == engine.view) x to y else null
        }
        val s = location(surface) ?: return
        val p = location(root) ?: return
        layer.removeAllViews()
        val density = root.resources.displayMetrics.density
        val padding = (6*density).roundToInt().coerceAtLeast(2)
        val maxFontPx = 26 * root.resources.displayMetrics.scaledDensity
        val minFontPx = 12 * root.resources.displayMetrics.scaledDensity
        val fontPx = (surface.height * .043f).coerceIn(minFontPx,maxFontPx)
        for (item in labels) {
            val bounds = frameLabelRect(item.block, s.first-p.first, s.second-p.second,
                surface.width,surface.height,root.width,root.height,(fontPx*5).roundToInt()) ?: continue
            val tv = TextView(root.context).apply {
                text = item.translated
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_PX,fontPx)
                gravity = Gravity.CENTER
                setPadding(padding,padding,padding,padding)
                background = GradientDrawable().apply {
                    cornerRadius = 9*density
                    setColor(Color.argb(215,12,16,24))
                }
                isClickable = false
                isFocusable = false
                includeFontPadding = false
                maxLines = 4
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            tv.measure(View.MeasureSpec.makeMeasureSpec(bounds.width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.height,View.MeasureSpec.AT_MOST))
            val top = (bounds.top + (bounds.height-tv.measuredHeight)/2).coerceIn(0,max(0,root.height-tv.measuredHeight))
            layer.addView(tv, FrameLayout.LayoutParams(bounds.width, -2).apply {
                leftMargin = bounds.left
                topMargin = top
                gravity = Gravity.TOP or Gravity.LEFT
            })
        }
    }
}
