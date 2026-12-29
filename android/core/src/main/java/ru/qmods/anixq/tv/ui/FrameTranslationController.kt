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
import ru.qmods.anixq.tv.data.FrameCloudOcrClient
import ru.qmods.anixq.tv.data.CloudOcrResult
import ru.qmods.anixq.tv.data.ocr.OcrModelStatus
import ru.qmods.anixq.tv.data.ocr.OcrModelPhase
import ru.qmods.anixq.tv.data.ocr.OcrModelUnavailableException
import ru.qmods.anixq.tv.data.CloudOcrLabel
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

enum class FrameTranslationMode { LOCAL, CLOUD }

data class FrameTranslationState(
    val mode: FrameTranslationMode = FrameTranslationMode.LOCAL,
    val automatic: Boolean = false,
    val script: OcrScript = OcrScript.JAPANESE,
    val working: Boolean = false,
    val hasResult: Boolean = false,
    val modelStatus: OcrModelStatus?=null,
    val status:String?=null,
) {
    val modelPreparing:Boolean get()=mode==FrameTranslationMode.LOCAL && modelStatus?.terminal==false
    val displayStatus:String? get()=if(modelPreparing) modelStatus?.let { value ->
        value.message + (value.progress?.let { " · ${(it*100).toInt()}%" } ?: "")
    } else if(automatic) null else status
}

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
    // Separate device-local, explicit consent; never enable cloud or auto mode as a fallback.
    private val consent = context.getSharedPreferences("frame_ocr_privacy", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(FrameTranslationState(mode =
        if (consent.getBoolean("cloud_allowed_v1",false)) FrameTranslationMode.CLOUD else FrameTranslationMode.LOCAL))
    val state = mutable.asStateFlow()
    private var ocr: FrameOcrEngine? = null
    private var translator: FrameTextTranslator? = null
    private var cloudClient: FrameCloudOcrClient? = null
    private var lastCloudSentAt = Long.MIN_VALUE / 2
    private data class CloudHistoryEntry(val signature:CloudFrameSignature,var labels:List<CloudOcrLabel>?=null)
    private val cloudHistory = ArrayDeque<CloudHistoryEntry>()
    private var visibleCloudSignature: CloudFrameSignature? = null
    private var nextCloudValidationAt = 0L
    private var modelJob:Job?=null
    private var modelGeneration=0L
    private var player: Player? = null
    private var engine: ExoEngine? = null
    private var engineLoad = 0L
    private var generation = 0L
    private var job: Job? = null
    private var manualPending = false
    private var manualRequestedAt=0L
    private var manualProcessing=false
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

    private fun report(message:String,notify:Boolean=true) {
        mutable.value=mutable.value.copy(status=message)
        if(notify) say(message)
    }
    private fun clearStatus() { mutable.value=mutable.value.copy(status=null) }

    fun prepareLocalModel() {
        if(closed || mutable.value.mode!=FrameTranslationMode.LOCAL || modelJob?.isCompleted==false) return
        if(mutable.value.modelStatus?.phase==OcrModelPhase.READY) return
        val script=mutable.value.script
        val ticket=++modelGeneration
        mutable.value=mutable.value.copy(modelStatus=OcrModelStatus(OcrModelPhase.CHECKING,"Проверяем модель распознавания…"),status=null)
        modelJob=scope.launch {
            val reader=ocr ?: FrameOcrEngine(context.applicationContext).also{ocr=it}
            val ready=try {
                reader.prepare(script){ status ->
                    if(ticket==modelGeneration && !closed) {
                        mutable.value=mutable.value.copy(modelStatus=status)
                    }
                }
            } catch(cancelled:CancellationException) { throw cancelled }
            catch(_:Exception){false}
            if(ticket!=modelGeneration || closed) return@launch
            if(ready) {
                val status=OcrModelStatus(OcrModelPhase.READY,"Модель распознавания готова")
                mutable.value=mutable.value.copy(modelStatus=status,status=if(manualPending || mutable.value.automatic)null else status.message)
                if(!manualPending && !mutable.value.automatic) say(status.message)
                // A manual click made while waiting for the model still refers to the same paused frame.
                // Reset its short readiness timer only after model preparation succeeded.
                if(manualPending) manualRequestedAt=SystemClock.elapsedRealtime()
            } else {
                manualPending=false
                val failure=mutable.value.modelStatus?.takeIf{it.phase==OcrModelPhase.FAILED}
                    ?: OcrModelStatus(OcrModelPhase.FAILED,"Не удалось подготовить модель. Проверьте Google Play и повторите.")
                mutable.value=mutable.value.copy(modelStatus=failure,automatic=false,status=failure.message)
                say(failure.message)
            }
        }
    }

    /** Cancels only our progress watch; Google Play may continue its already-started download. */
    fun cancelModelPreparation() {
        if(modelJob?.isCompleted!=false) return
        resetModelWatch()
        manualPending=false
        mutable.value=mutable.value.copy(automatic=false,status="Проверка модели отменена. Загрузка Google Play может продолжаться.")
    }
    private fun resetModelWatch() {
        modelGeneration++
        val old=modelJob
        old?.cancel()
        modelJob=null
        mutable.value=mutable.value.copy(modelStatus=null)
    }

    private fun networkReady(): Boolean {
        val configured = if (mutable.value.mode == FrameTranslationMode.CLOUD) {
            if (!consent.getBoolean("cloud_allowed_v1",false)) return false
            (cloudClient ?: FrameCloudOcrClient().also { cloudClient=it }).isConfigured
        } else (translator ?: FrameTextTranslator().also { translator = it }).isConfigured
        if (!configured) report("Перевод недоступен: сервер не настроен")
        return configured
    }

    /** Called only by the explicit confirmation page, not by merely opening translation settings. */
    fun allowCloudOcr() {
        if (closed) return
        invalidate()
        resetModelWatch()
        consent.edit().putBoolean("cloud_allowed_v1",true).apply()
        mutable.value = mutable.value.copy(mode=FrameTranslationMode.CLOUD,automatic=false,status=null)
        cloudHistory.clear()
    }

    fun useLocalOcr() {
        if (closed) return
        invalidate()
        resetModelWatch()
        consent.edit().remove("cloud_allowed_v1").apply()
        mutable.value = mutable.value.copy(mode=FrameTranslationMode.LOCAL,automatic=false,status=null)
        cloudHistory.clear()
    }

    fun setScript(script: OcrScript) {
        if (closed || script == mutable.value.script) return
        invalidate()
        mutable.value = mutable.value.copy(script = script, automatic = false)
        resetModelWatch()
        clearStatus()
        cloudHistory.clear()
    }

    /** Menu action starts the chosen mode. Cloud image processing additionally requires persisted explicit consent. */
    fun translateFrame() {
        if (closed || !networkReady()) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = false)
        manualPending = true
        manualRequestedAt=SystemClock.elapsedRealtime()
        report("Перевод кадра…",false)
        if(mutable.value.mode==FrameTranslationMode.LOCAL) prepareLocalModel()
    }

    fun toggleAutomatic() {
        if (closed) return
        val on = !mutable.value.automatic
        if (on && !networkReady()) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = on)
        clearStatus(); say(if (on) "Автоперевод надписей включён" else "Автоперевод выключен")
        if(on && mutable.value.mode==FrameTranslationMode.LOCAL) prepareLocalModel()
    }

    fun clear() {
        if (closed) return
        invalidate()
        mutable.value = mutable.value.copy(automatic = false,status=null)
    }

    /** Stop frame/network work immediately when the app leaves foreground. Keep the opt-in locally. */
    fun suspendCapture() { if (!closed) invalidate() }

    private fun clearLabels() {
        overlay?.clear()
        mutable.value = mutable.value.copy(hasResult = false)
        manualResult = false
        visibleCloudSignature = null
    }

    private fun invalidate() {
        if (manualPending || manualProcessing) report("Перевод кадра отменён. Если надпись ещё видна, повторите.",false)
        generation++
        manualPending = false
        manualProcessing=false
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
        if (manualPending && !mutable.value.modelPreparing &&
            SystemClock.elapsedRealtime()-manualRequestedAt>15000L) {
            manualPending=false
            report("Кадр пока недоступен. Дождитесь изображения и повторите перевод.")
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
        if(manual && (playing || e.exo.isPlaying)) {
            // Do not silently capture a later frame. Initial pause may be propagating asynchronously.
            if(SystemClock.elapsedRealtime()-manualRequestedAt>1500L) {
                manualPending=false
                report("Воспроизведение возобновилось. Поставьте видео на паузу и повторите.")
            }
            return
        }
        if(mutable.value.mode==FrameTranslationMode.LOCAL && mutable.value.modelStatus?.phase!=OcrModelPhase.READY) return
        val now = SystemClock.elapsedRealtime()
        val cloud = mutable.value.mode == FrameTranslationMode.CLOUD
        if (job?.isCompleted == false) return
        if(cloud && !e.view.hasWindowFocus()) return
        if (!manual && now < nextScanAt) {
            // Validate an existing cloud card locally between uploads so it never lingers on a new scene.
            if (cloud && visibleCloudSignature != null && now >= nextCloudValidationAt) {
                val expected = visibleCloudSignature ?: return
                val ticket = generation
                nextCloudValidationAt = now + 1400L
                job = scope.launch {
                    var small:Bitmap?=null
                    try {
                        val frame=e.captureTranslationFrame(640)
                        small=frame
                        val fresh=frame?.let { withContext(Dispatchers.Default) { cloudFrameSignature(it) } }
                        if (ticket==generation && (fresh==null || !sameCloudCandidate(expected,fresh))) clearLabels()
                    } catch (cancelled:CancellationException) { throw cancelled }
                    catch (_:Exception) { if(ticket==generation) clearLabels() }
                    finally { small?.recycle() }
                }
            }
            return
        }
        manualPending = false
        manualProcessing=manual
        if(manual) report(if(cloud) "Отправляем кадр на OCR…" else "Распознаём надписи…",false)
        val script = mutable.value.script
        val ticket = generation
        val edge = if (Store.weakDevice && !manual) 960 else 1280
        nextScanAt = now + if (cloud) 6500L else if (Store.weakDevice) 3200L else 1800L
        mutable.value = mutable.value.copy(working = true)
        job = scope.launch {
            var bitmap: Bitmap? = null
            try {
                if (cloud) { scanCloud(e,manual,ticket,script); return@launch }
                val reader = ocr ?: FrameOcrEngine(context.applicationContext).also { ocr = it }
                if (ticket != generation || engine !== e) return@launch
                val source = e.captureTranslationFrame(edge)
                if (source == null) {
                    if (ticket == generation) { clearLabels(); lastFrameHash = null }
                    if (ticket == generation && manual) report("Этот кадр нельзя распознать: плеер не отдаёт изображение")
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
                    if (manual) report("Надписи на выбранном языке не найдены")
                    return@launch
                }
                if (!manual && mutable.value.hasResult && lastBlocks?.let { previous ->
                    previous.size == blocks.size && previous.all { old -> blocks.any { sameFrameText(old,it) } }
                } == true) return@launch
                clearLabels()
                val client = translator ?: return@launch
                val labels = ArrayList<FrameLabel>()
                if(manual) report("Надписи найдены. Переводим текст…",false)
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
                if (manual && (e.exo.isPlaying || kotlin.math.abs(e.exo.currentPosition-actualFrameAt) > 400L)) {
                    report("Кадр изменился до завершения перевода. Поставьте видео на паузу и повторите."); return@launch
                }
                if (visibleLabels.isEmpty()) {
                    val detail=client.lastDiagnostic
                    if(detail!=null) {
                        android.util.Log.i("AnixQFrameOCR","text "+detail.safeString())
                        if(manual) report("Перевод текста: "+detail.userMessage())
                    } else if(manual) report("Не удалось получить перевод распознанного текста")
                    lastFrameHash = null
                    return@launch
                }
                val renderer = overlay ?: TranslationOverlay(e).also { overlay = it }
                if (renderer.show(visibleLabels)) {
                    lastBlocks = blocks
                    manualResult = manual
                    mutable.value = mutable.value.copy(hasResult = true,status=null)
                } else {
                    lastFrameHash = null
                    if (manual) report("Не удалось расположить перевод на экране")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OcrModelUnavailableException) {
                if(ticket==generation) {
                    val failed=OcrModelStatus(OcrModelPhase.FAILED,"Модель Google Play недоступна. Повторите проверку модели.")
                    mutable.value=mutable.value.copy(modelStatus=failed,automatic=false,status=failed.message)
                    if(manual) say(failed.message)
                }
            } catch (_: Exception) {
                if (ticket == generation) {
                    lastFrameHash = null
                    nextScanAt = SystemClock.elapsedRealtime() + 5000
                    if (manual) report(if (cloud) "Не удалось получить облачный перевод" else "Не удалось распознать надписи")
                }
            } finally {
                bitmap?.recycle()
                manualProcessing=false
                mutable.value = mutable.value.copy(working = false)
            }
        }
    }

    private fun cloudStillAllowed(e:ExoEngine,ticket:Long):Boolean =
        !closed && ticket==generation && engine===e && mutable.value.mode==FrameTranslationMode.CLOUD &&
            consent.getBoolean("cloud_allowed_v1",false) && e.view.isAttachedToWindow && e.view.isShown &&
            e.exo.playbackState==Player.STATE_READY && e.view.hasWindowFocus() &&
            e.exo.currentMediaItem?.localConfiguration?.drmConfiguration==null && !e.exo.isPlayingAd &&
            (((e.view.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE)==0 &&
            (((generateSequence(e.view.rootView.context) { c -> (c as? android.content.ContextWrapper)?.baseContext?.takeIf { it!==c } }
                .filterIsInstance<android.app.Activity>().firstOrNull()?.window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE)==0)

    private suspend fun scanCloud(e:ExoEngine,manual:Boolean,ticket:Long,script:OcrScript) {
        if (!cloudStillAllowed(e,ticket)) return
        val client=cloudClient ?: FrameCloudOcrClient().also { cloudClient=it }
        if (!client.isConfigured || client.isRateLimited) {
            if(manual) report(client.currentBackoff()?.userMessage() ?: "Сервер перевода недоступен")
            return
        }
        // Upload no more often than one request per 6.5s, even after a seek or menu changes.
        if (!manual && SystemClock.elapsedRealtime()-lastCloudSentAt<6500L) return
        var owned:Bitmap?=null
        try {
            var frame=e.captureTranslationFrame(if(manual)1280 else 960) ?: run {
                if(manual) report("Этот кадр нельзя распознать: плеер не отдаёт изображение")
                clearLabels(); return
            }
            owned=frame
            var sig=withContext(Dispatchers.Default){cloudFrameSignature(frame)}
            if(!cloudStillAllowed(e,ticket)) return
            if(!manual) {
                if(sig?.candidate!=true) { clearLabels(); return }
                // Compare two samples of likely text at least 0.9s apart. Fast cuts and moving overlays are ignored.
                delay(900)
                val second=e.captureTranslationFrame(960) ?: run { clearLabels(); return }
                frame.recycle(); owned=second; frame=second
                val latest=withContext(Dispatchers.Default){cloudFrameSignature(second)}
                if(latest==null || !sameCloudCandidate(sig,latest)) { clearLabels(); return }
                sig=latest
            }
            if(!cloudStillAllowed(e,ticket)) return
            val frameAt=e.exo.currentPosition
            val previous=sig?.takeIf{it.candidate}?.let { signature ->
                cloudHistory.firstOrNull { sameCloudCandidate(it.signature,signature) }
            }
            if(previous!=null) {
                val translated=previous.labels
                if(translated!=null) {
                    if(translated.isEmpty()) {
                        clearLabels(); if(manual) report("Надписи на выбранном языке не найдены")
                    } else renderCloud(e,translated,manual,sig)
                    return
                }
                // Failed/stale response is not repeatedly sent automatically. User may explicitly retry.
                if(!manual) { clearLabels(); return }
                cloudHistory.remove(previous)
            }
            val jpeg=withContext(Dispatchers.Default){cloudFrameJpeg(frame)}
            if(jpeg==null) { if(manual) report("Не удалось сжать кадр до допустимого размера"); return }
            if(!cloudStillAllowed(e,ticket)) return
            // Clear prior scene before asking the remote processor. No raw image goes to disk or text-only route.
            clearLabels()
            val entry=sig?.takeIf{it.candidate}?.let { signature ->
                CloudHistoryEntry(signature).also {
                    cloudHistory.addFirst(it)
                    if(cloudHistory.size>12) cloudHistory.removeLast()
                }
            }
            lastCloudSentAt=SystemClock.elapsedRealtime()
            val result=client.recognize(jpeg,script)
            android.util.Log.i("AnixQFrameOCR","cloud "+result.diagnostic.safeString())
            if(!cloudStillAllowed(e,ticket)) {
                if(manual && ticket==generation) report("Кадр больше не доступен для перевода. Повторите на паузе.")
                return
            }
            val values=when(result) {
                is CloudOcrResult.Success -> result.labels
                is CloudOcrResult.Failure -> {
                    report(result.diagnostic.userMessage(),manual)
                    return
                }
            }
            entry?.labels=values
            if(manual && (e.exo.isPlaying || kotlin.math.abs(e.exo.currentPosition-frameAt)>400L)) {
                report("Кадр изменился до завершения перевода. Поставьте видео на паузу и повторите."); return
            }
            if(!manual) {
                if(sig==null) return
                // Recheck visually, using local low-resolution signature only, after network response.
                owned?.recycle(); owned=null
                val check=e.captureTranslationFrame(640) ?: return
                owned=check
                val current=withContext(Dispatchers.Default){cloudFrameSignature(check)}
                if(!cloudStillAllowed(e,ticket) || current==null || !sameCloudCandidate(sig,current)) return
            }
            if(values.isEmpty()) {
                clearLabels()
                if(manual) report("Надписи на выбранном языке не найдены")
                return
            }
            renderCloud(e,values,manual,sig)
        } finally { owned?.recycle() }
    }

    private fun renderCloud(e:ExoEngine,values:List<CloudOcrLabel>,manual:Boolean,sig:CloudFrameSignature?) {
        if(values.isEmpty()) { clearLabels(); return }
        val renderer=overlay ?: TranslationOverlay(e).also { overlay=it }
        // Model-suggested coordinates are approximate. Use a single readable card if any are absent
        // or very broad, or if labels overlap (never invent positions).
        val localized=values.mapNotNull { item -> item.box?.let { FrameLabel(it,item.translated) } }
        val safeBoxes=localized.size==values.size && localized.all { it.block.right-it.block.left<.8f &&
            it.block.bottom-it.block.top<.7f } && localized.indices.none { i ->
            (i+1 until localized.size).any { j ->
                val a=localized[i].block; val b=localized[j].block
                minOf(a.right,b.right)>maxOf(a.left,b.left) && minOf(a.bottom,b.bottom)>maxOf(a.top,b.top)
            }
        }
        val shown=(safeBoxes && renderer.show(localized)) || renderer.showCard(values.map { it.translated })
        if(shown) {
            manualResult=manual
            visibleCloudSignature=if(manual)null else sig
            nextCloudValidationAt=SystemClock.elapsedRealtime()+1400L
            mutable.value=mutable.value.copy(hasResult=true,status=null)
        } else if(manual) report("Не удалось расположить перевод на экране")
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
        cloudHistory.clear()
        val preparing=modelJob
        resetModelWatch()
        val reader = ocr
        val running = if(job?.isCompleted==false) job else preparing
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
    private var card: List<String> = emptyList()
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> drawLabels() }
    init {
        parent?.addView(layer,FrameLayout.LayoutParams(-1,-1))
        parent?.addOnLayoutChangeListener(layoutListener)
    }
    fun clear() { labels = emptyList(); card = emptyList(); layer.removeAllViews() }
    fun dispose() {
        clear()
        parent?.removeOnLayoutChangeListener(layoutListener)
        parent?.removeView(layer)
    }
    fun show(values: List<FrameLabel>): Boolean {
        if (parent == null) return false
        labels = values
        card = emptyList()
        drawLabels()
        return layer.childCount > 0
    }

    fun showCard(lines: List<String>):Boolean {
        if(parent==null) return false
        card=lines.take(5)
        labels=emptyList()
        drawLabels()
        return layer.childCount>0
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
        if(card.isNotEmpty()) {
            val width=minOf(root.width,(root.width*.82f).roundToInt()).coerceAtLeast(1)
            val tv=TextView(root.context).apply {
                text=card.joinToString("\n")
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_PX,fontPx)
                gravity=Gravity.CENTER
                setPadding(padding*2,padding,padding*2,padding)
                background=GradientDrawable().apply { cornerRadius=12*density; setColor(Color.argb(230,12,16,24)) }
                isClickable=false; isFocusable=false
                includeFontPadding=false
                maxLines=6
                ellipsize=android.text.TextUtils.TruncateAt.END
            }
            layer.addView(tv,FrameLayout.LayoutParams(width,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin=maxOf(padding,(root.height*.1f).roundToInt())
            })
            return
        }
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
