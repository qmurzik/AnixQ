package ru.qmods.anixq.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.WindowManager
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
import ru.qmods.anixq.tv.data.FrameMenuTranslation
import ru.qmods.anixq.tv.data.FrameCloudOcrClient
import ru.qmods.anixq.tv.data.CloudOcrResult
import ru.qmods.anixq.tv.data.ocr.OcrModelStatus
import ru.qmods.anixq.tv.data.ocr.OcrModelPhase
import ru.qmods.anixq.tv.data.ocr.OcrModelUnavailableException
import ru.qmods.anixq.tv.data.CloudOcrLabel
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.ocr.FrameOcrRecognizer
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
    val translatedLines:List<String> = emptyList(),
    val translatedLabels:List<FrameTranslatedLabel> = emptyList(),
    val videoViewport:FrameVideoViewport?=null,
    val textServerAllowed:Boolean=false,
    val modelStatus: OcrModelStatus?=null,
    val status:String?=null,
) {
    val hasResult:Boolean get()=translatedLines.isNotEmpty()
    val resultText:String? get()=translatedLines.takeIf{it.isNotEmpty()}?.joinToString("\n")
    val modelPreparing:Boolean get()=mode==FrameTranslationMode.LOCAL && modelStatus?.terminal==false
    val displayStatus:String? get()=if(modelPreparing) modelStatus?.let { value ->
        value.message + (value.progress?.let { " · ${(it*100).toInt()}%" } ?: "")
    } else if(automatic) null else status
}

/** Single source of truth for visible/manual results. No native view can claim a result is rendered
 * merely because children were added to an invisible overlay frame. */
internal fun FrameTranslationState.withVisibleTranslation(lines:List<String>):FrameTranslationState =
    withVisibleLabels(lines.map{FrameTranslatedLabel("",it,null)})

internal fun FrameTranslationState.withVisibleLabels(labels:List<FrameTranslatedLabel>,viewport:FrameVideoViewport?=videoViewport):FrameTranslationState {
    val clean=labels.map{it.copy(translated=it.translated.trim())}.filter{it.translated.isNotEmpty()}.distinct().take(8)
    return copy(translatedLines=clean.map{it.translated}.distinct(),translatedLabels=clean,videoViewport=viewport,status=null)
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
    if(FrameMenuTranslation.translate(value,script.languageTag)!=null) return true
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
    ocrRecognizer:FrameOcrRecognizer?=null,
    private val say: (String) -> Unit,
) {
    constructor(context:Context,scope:CoroutineScope,say:(String)->Unit):this(context,scope,null,say)
    // Separate device-local, explicit consent; never enable cloud or auto mode as a fallback.
    private val consent = context.getSharedPreferences("frame_ocr_privacy", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(FrameTranslationState(
        mode = if(consent.getBoolean("cloud_allowed_v1",false)&&consent.getBoolean("cloud_selected_text_v3",false)) FrameTranslationMode.CLOUD else FrameTranslationMode.LOCAL,
        textServerAllowed=consent.getBoolean("text_server_allowed_v3",false)))
    private val translator by lazy { FrameTextTranslator() }
    val state = mutable.asStateFlow()
    private var ocr:FrameOcrRecognizer?=ocrRecognizer
    private var cloudClient: FrameCloudOcrClient? = null
    private var lastCloudSentAt = Long.MIN_VALUE / 2
    private data class CloudHistoryEntry(val signature:CloudFrameSignature,var labels:List<CloudOcrLabel>?=null)
    private val cloudHistory = ArrayDeque<CloudHistoryEntry>()
    private val exactFrames = FrameTranslationMemory(SystemClock::elapsedRealtime)
    private var playbackEpoch=0L
    private fun forgetFrames() { playbackEpoch++; exactFrames.clear(); cloudHistory.clear() }
    private fun frameKey(bitmap:Bitmap,position:Long,script:OcrScript,mode:FrameTranslationMode):FrameTranslationMemory.Key =
        FrameTranslationMemory.Key(playbackEpoch,position,script.languageTag,mode.name,framePixelFingerprint(bitmap))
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
    private val discontinuityListener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            forgetFrames(); invalidate()
        }
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) { forgetFrames(); invalidate() }
    }

    private fun report(message:String,notify:Boolean=true) {
        mutable.value=mutable.value.copy(status=message)
        if(notify) say(message)
    }
    fun dismissStatus() { mutable.value=mutable.value.copy(status=null) }
    private fun clearStatus() = dismissStatus()

    fun prepareLocalModel() {
        if(closed || mutable.value.mode!=FrameTranslationMode.LOCAL || modelJob?.isCompleted==false) return
        if(mutable.value.modelStatus?.phase==OcrModelPhase.READY) return
        val script=mutable.value.script
        val reader=ocr?.takeIf{it.supports(script)} ?: run {
            val failure=OcrModelStatus(OcrModelPhase.FAILED,"Локальное распознавание для выбранного языка недоступно на этом устройстве.")
            mutable.value=mutable.value.copy(modelStatus=failure,automatic=false,status=failure.message)
            manualPending=false
            say(failure.message)
            return
        }
        val ticket=++modelGeneration
        mutable.value=mutable.value.copy(modelStatus=OcrModelStatus(OcrModelPhase.CHECKING,"Проверяем модель распознавания…"),status=null)
        modelJob=scope.launch {
            val ready=try {
                reader.prepare(script){ status ->
                    if(ticket==modelGeneration && !closed) mutable.value=mutable.value.copy(modelStatus=status)
                }
            } catch(cancelled:CancellationException) { throw cancelled }
            catch(_:Exception){false}
            if(ticket!=modelGeneration || closed) return@launch
            if(ready) {
                val status=OcrModelStatus(OcrModelPhase.READY,"Модель распознавания готова.")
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

    private fun modeReady(): Boolean {
        if(mutable.value.mode==FrameTranslationMode.LOCAL) {
            if(!mutable.value.textServerAllowed) { report("Разрешите передачу распознанного текста на сервер."); return false }
            if(ocr?.supports(mutable.value.script)!=true) { report("Выбранный язык пока не поддерживается локально. Выберите другой язык или облачный режим вручную."); return false }
            if(!translator.isConfigured) { report("Сервер перевода текста не настроен.");return false }
            return true
        }
        if(!consent.getBoolean("cloud_allowed_v1",false)) return false
        val configured=(cloudClient ?: FrameCloudOcrClient().also{cloudClient=it}).isConfigured
        if(!configured) report("Облачный перевод недоступен: сервер не настроен")
        return configured
    }

    /** Only explicit menu confirmation enables text transfer. */
    fun allowTextServer() {
        if(closed)return
        useLocalOcr()
        consent.edit().putBoolean("text_server_allowed_v3",true).apply()
        mutable.value=mutable.value.copy(textServerAllowed=true)
    }
    fun revokeTextServer() {
        if(closed)return
        invalidate()
        forgetFrames()
        consent.edit().remove("text_server_allowed_v3").apply()
        mutable.value=mutable.value.copy(textServerAllowed=false,automatic=false,status=null)
    }

    /** Called only by the explicit confirmation page, not by merely opening translation settings. */
    fun allowCloudOcr() {
        if (closed) return
        invalidate()
        resetModelWatch()
        consent.edit().putBoolean("cloud_allowed_v1",true).putBoolean("cloud_selected_text_v3",true).apply()
        mutable.value = mutable.value.copy(mode=FrameTranslationMode.CLOUD,automatic=false,status=null)
        forgetFrames()
    }

    fun useLocalOcr() {
        if (closed) return
        invalidate()
        resetModelWatch()
        consent.edit().remove("cloud_allowed_v1").remove("cloud_selected_text_v3").apply()
        mutable.value = mutable.value.copy(mode=FrameTranslationMode.LOCAL,automatic=false,status=null)
        forgetFrames()
    }

    fun setScript(script: OcrScript) {
        if (closed || script == mutable.value.script) return
        invalidate()
        mutable.value = mutable.value.copy(script = script, automatic = false)
        resetModelWatch()
        clearStatus()
        forgetFrames()
    }

    /** Menu action starts the chosen mode. Cloud image processing additionally requires persisted explicit consent. */
    fun translateFrame() {
        if (closed || !modeReady()) return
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
        if (on && !modeReady()) return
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
    fun suspendCapture() { if (!closed) { forgetFrames(); invalidate() } }

    private fun clearLabels() {
        mutable.value = mutable.value.copy(translatedLines=emptyList(),translatedLabels=emptyList(),videoViewport=null)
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
        forgetFrames(); invalidate()
        if (keepPending) manualPending = true
        runCatching { player?.removeListener(discontinuityListener) }
        engine = e
        player = current
        engineLoad = e?.loadedAt ?: 0L
        current?.addListener(discontinuityListener)
    }

    /** May be called every 250ms. No frame work unless opt-in and actually visible/ready. */
    fun tick(e: ExoEngine?, visible: Boolean, ready: Boolean, playing: Boolean, menuOpen: Boolean) {
        if (closed) return
        attach(e)
        if(mutable.value.hasResult && e!=null) {
            val geometry=e.frameVideoViewport()
            if(geometry!=mutable.value.videoViewport) mutable.value=mutable.value.copy(videoViewport=geometry)
        }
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
            // A paused frame already captured is still valid during brief buffering. The media/seek
            // listener and generation ticket reject actual scene changes; do not erase the manual result.
            if(!playing && (manualProcessing || manualResult)) return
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
                val reader = ocr ?: return@launch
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
                val exactKey=if(manual) withContext(Dispatchers.Default){frameKey(source,actualFrameAt,script,FrameTranslationMode.LOCAL)} else null
                if(ticket!=generation || engine!==e || !mutable.value.textServerAllowed) return@launch
                if(exactKey!=null && !e.exo.isPlaying && kotlin.math.abs(e.exo.currentPosition-actualFrameAt)<=400L) {
                    exactFrames.get(exactKey)?.let{cached->
                        manualResult=true
                        mutable.value=mutable.value.withVisibleLabels(cached,e.frameVideoViewport())
                        return@launch
                    }
                }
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
                if(!mutable.value.textServerAllowed) return@launch
                if(manual) report("Надписи найдены. Переводим текст…",false)
                val results=translator.translateBatch(blocks.map{it.text},script.languageTag)
                val labels=blocks.mapIndexedNotNull { index,block -> results.getOrNull(index)?.takeIf{it.isNotBlank()}?.let{FrameLabel(block,it)} }
                translator.lastDiagnostic?.let{android.util.Log.i("AnixQFrameOCR","text "+it.safeString())}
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
                    if(manual) report(translator.lastDiagnostic?.let{"Перевод текста: "+it.userMessage()} ?: "Не удалось перевести распознанный текст.")
                    lastFrameHash = null
                    return@launch
                }
                lastBlocks=blocks
                manualResult=manual
                val rendered=visibleLabels.map{FrameTranslatedLabel(it.block.text,it.translated,it.block)}
                mutable.value=mutable.value.withVisibleLabels(rendered,e.frameVideoViewport())
                if(exactKey!=null && labels.size==blocks.size && translator.lastDiagnostic==null && mutable.value.hasResult) exactFrames.put(exactKey,rendered)
                if(manual && !mutable.value.hasResult) report("Перевод получен, но в нём нет читаемого текста")
                else if(manual && labels.size<blocks.size) report("Часть надписей не удалось перевести",false)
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

    private fun cloudStillAllowed(e:ExoEngine,ticket:Long,requireReady:Boolean=true,requireFocus:Boolean=true):Boolean =
        !closed && ticket==generation && engine===e && mutable.value.mode==FrameTranslationMode.CLOUD &&
            consent.getBoolean("cloud_allowed_v1",false) && e.view.isAttachedToWindow && e.view.isShown &&
            (!requireReady || e.exo.playbackState==Player.STATE_READY) && (!requireFocus || e.view.hasWindowFocus()) &&
            e.exo.currentMediaItem?.localConfiguration?.drmConfiguration==null && !e.exo.isPlayingAd &&
            (((e.view.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE)==0 &&
            (((generateSequence(e.view.rootView.context) { c -> (c as? android.content.ContextWrapper)?.baseContext?.takeIf { it!==c } }
                .filterIsInstance<android.app.Activity>().firstOrNull()?.window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE)==0)

    private suspend fun scanCloud(e:ExoEngine,manual:Boolean,ticket:Long,script:OcrScript) {
        if (!cloudStillAllowed(e,ticket)) return
        val client=cloudClient ?: FrameCloudOcrClient().also { cloudClient=it }
        if (!client.isConfigured || (!manual && client.isRateLimited)) {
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
            val exactKey=if(manual) withContext(Dispatchers.Default){frameKey(frame,frameAt,script,FrameTranslationMode.CLOUD)} else null
            if(!cloudStillAllowed(e,ticket)) return
            if(exactKey!=null && !e.exo.isPlaying && kotlin.math.abs(e.exo.currentPosition-frameAt)<=400L) {
                exactFrames.get(exactKey)?.let { cached ->
                    manualResult=true
                    mutable.value=mutable.value.withVisibleLabels(cached,e.frameVideoViewport())
                    return
                }
            }
            if(client.isRateLimited) { if(manual) report(client.currentBackoff()?.userMessage() ?: "Сервер перевода недоступен");return }
            val previous=sig?.takeIf{!manual&&it.candidate}?.let { signature ->
                cloudHistory.firstOrNull { sameCloudCandidate(it.signature,signature) }
            }
            if(previous!=null) {
                val translated=previous.labels
                if(translated!=null) {
                    if(translated.isEmpty()) {
                        clearLabels(); if(manual) report("Надписи на выбранном языке не найдены. Проверьте язык или попробуйте другой кадр.")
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
            lastCloudSentAt=SystemClock.elapsedRealtime()
            val result=client.recognize(jpeg,script)
            android.util.Log.i("AnixQFrameOCR","cloud "+result.diagnostic.safeString()+
                if(result is CloudOcrResult.Success) " labels="+result.labels.size else "")
            if(!cloudStillAllowed(e,ticket,requireReady=!manual,requireFocus=!manual)) {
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
                if(manual) report("Надписи на выбранном языке не найдены. Проверьте язык или попробуйте другой кадр.")
                return
            }
            renderCloud(e,values,manual,sig)
            if(mutable.value.hasResult) {
                if(exactKey!=null) exactFrames.put(exactKey,mutable.value.translatedLabels)
                else sig?.takeIf{it.candidate}?.let { signature ->
                    cloudHistory.addFirst(CloudHistoryEntry(signature,values)); if(cloudHistory.size>8) cloudHistory.removeLast()
                }
            }
        } finally { owned?.recycle() }
    }

    private fun renderCloud(e:ExoEngine,values:List<CloudOcrLabel>,manual:Boolean,sig:CloudFrameSignature?) {
        if(values.isEmpty() || engine!==e) { clearLabels(); return }
        // Render through the same Compose video UI as player controls. Approximate vision-model boxes
        // are deliberately not used to cover possibly unrelated image regions.
        mutable.value=mutable.value.withVisibleLabels(values.map{FrameTranslatedLabel(it.original,it.translated,it.box)},e.frameVideoViewport())
        if(mutable.value.hasResult) {
            manualResult=manual
            visibleCloudSignature=if(manual)null else sig
            nextCloudValidationAt=SystemClock.elapsedRealtime()+1400L
        } else if(manual) report("Перевод получен, но в нём нет читаемого текста")
    }

    fun dispose() {
        if (closed) return
        closed = true
        invalidate()
        runCatching { player?.removeListener(discontinuityListener) }
        player = null
        engine = null
        forgetFrames()
        val preparing=modelJob
        resetModelWatch()
        val reader = ocr
        val running = if(job?.isCompleted==false) job else preparing
        if (running?.isCompleted == false) running.invokeOnCompletion { reader?.close() } else { reader?.close() }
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
