package ru.qmods.anixq.tv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import ru.qmods.anixq.tv.data.Api

/** What the player overlay needs from whatever is actually playing the video. */
interface Engine {
    val position: Double
    val duration: Double
    val isPlaying: Boolean
    val isBuffering: Boolean
    val ended: Boolean
    fun play()
    fun pause()
    fun seek(seconds: Double)
    fun release()
}

/** AnimeLib's own player: plain MP4 from their mirrors, no ads. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ExoEngine(private val context: Context, private val onError: (String) -> Unit) : Engine {
    /** Smart sound (see SoundProcessor): in the audio chain before speed change, switchable live. */
    private val sound = SoundProcessor()
    val audioPattern get()=sound.pattern
    private val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setAudioProcessorChain(androidx.media3.exoplayer.audio.DefaultAudioSink.DefaultAudioProcessorChain(sound))
                .build()
    }.setEnableDecoderFallback(true)

    var metadata = androidx.media3.common.MediaMetadata.EMPTY
    private fun loadControl(): androidx.media3.exoplayer.DefaultLoadControl {
        val metered = runCatching { context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull()==true
        val max = when { ru.qmods.anixq.tv.data.Store.weakDevice -> 30000; metered -> 40000; else -> 75000 }
        return androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(if(metered) 20000 else 15000,max,1000,if(metered) 4000 else 2500).build()
    }
    private fun newPlayer(): ExoPlayer = ExoPlayer.Builder(context, renderers)
        .setHandleAudioBecomingNoisy(true)
        .setLoadControl(loadControl())
        .build()
    var exo: ExoPlayer = newPlayer(); private set
    var effectFailure = false; private set
    private var bypassEffects = false
    val effectsActive get() = appliedMode != 0 || appliedColor
    /** Explicit user retry; ordinary episode/quality loads must not re-enable a failed graph. */
    fun allowVideoEffects() { bypassEffects = false }

    val view: PlayerView = PlayerView(context).apply {
        useController = false
        // PlayerView is hosted in Compose AndroidView on both clients. Media3 1.5.1
        // requires this opt-in for Android 14 surface synchronization (#1237).
        if (android.os.Build.VERSION.SDK_INT == 34) setEnableComposeSurfaceSyncWorkaround(true)
        player = exo
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        isFocusable = false
        isFocusableInTouchMode = false
        setShutterBackgroundColor(Color.BLACK)
        setKeepContentOnPlayerReset(true)
        keepScreenOn = true
        // Readable from the sofa: white text with a black outline, no box.
        subtitleView?.setStyle(androidx.media3.ui.CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT,
            androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null))
        subtitleView?.setFractionalTextSize(0.058f)
        subtitleView?.setApplyEmbeddedStyles(false)
    }

    /** Subtitle size (1 = normal) and an optional dark box behind the text. */
    fun styleSubtitles(scale: Float, box: Boolean) {
        view.subtitleView?.setStyle(androidx.media3.ui.CaptionStyleCompat(Color.WHITE, if (box) Color.argb(170, 0, 0, 0) else Color.TRANSPARENT,
            Color.TRANSPARENT, if (box) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            Color.BLACK, null))
        view.subtitleView?.setFractionalTextSize(0.058f * scale)
    }

    /** The picture on screen right now (null if the device can't copy it). */
    fun captureFrame(done: (android.graphics.Bitmap?) -> Unit) = captureFrame(done,0,0)
    fun captureFrame(done: (android.graphics.Bitmap?) -> Unit, width:Int, height:Int) {
        val sv = view.videoSurfaceView
        val size = exo.videoSize
        val w = width.takeIf { it>0 } ?: size.width.takeIf { it > 0 } ?: sv?.width ?: 0
        val h = height.takeIf { it>0 } ?: size.height.takeIf { it > 0 } ?: sv?.height ?: 0
        if (w <= 0 || h <= 0) { done(null); return }
        when (sv) {
            is android.view.TextureView -> done(sv.getBitmap(w,h))
            is android.view.SurfaceView -> {
                if (android.os.Build.VERSION.SDK_INT < 24) { done(null); return }
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val handler = Handler(Looper.getMainLooper())
                fun copy(remaining: Int) {
                    runCatching {
                        android.view.PixelCopy.request(sv, bmp, { result ->
                            when {
                                result == android.view.PixelCopy.SUCCESS -> done(bmp)
                                remaining > 0 && (result == android.view.PixelCopy.ERROR_SOURCE_NO_DATA || result == android.view.PixelCopy.ERROR_TIMEOUT) ->
                                    handler.postDelayed({ copy(remaining - 1) }, 100)
                                else -> { android.util.Log.w("AnixQ", "PixelCopy failed: $result"); bmp.recycle(); done(null) }
                            }
                        }, handler)
                    }.onFailure { bmp.recycle(); done(null) }
                }
                // Media3's first-frame event may precede SurfaceFlinger's first readable buffer.
                copy(5)
            }
            else -> done(null)
        }
    }

    /** Screen height in pixels the upscaler targets (capped at 1080 on weak boxes, else up to 2160). */
    private val screenHeight: Int by lazy {
        val h = runCatching {
            @Suppress("DEPRECATION")
            val d = (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
            maxOf(d.mode.physicalHeight, d.mode.physicalWidth.let { it * 9 / 16 }).coerceAtMost(d.mode.physicalHeight)
        }.getOrDefault(1080)
        h.coerceIn(720, if (ru.qmods.anixq.tv.data.Store.weakDevice) 1080 else 2160)
    }

    /**
     * 0 off · 1 sharpen (RCAS) · 2 Lanczos + RCAS ·
     * 3 Anime4K neural ×2 · 4 Anime4K restore + ×2 · 5 Anime4K M (bigger network).
     */
    private var appliedMode = 0
    /** Whether the colour stage is in the pipeline (it can only be added before prepare). */
    private var appliedColor = false
    @Volatile var firstFrame = false; private set
    var loadedAt = 0L; private set

    /** Effects must be in place before the media is prepared (setting them on a running player stalls it). */
    private fun applyUpscale(mode: Int) {
        val effectiveMode = if (bypassEffects) 0 else mode
        val color = !bypassEffects && !ColorTuning.value.isNeutral
        if (effectiveMode == appliedMode && color == appliedColor) return
        // Empty effects still enable Media3's VideoGraph. A fresh player is needed
        // to return to direct codec -> Surface playback after a GL failure.
        if (exo.mediaItemCount > 0 || appliedMode != 0 || appliedColor) rebuildPlayer()
        appliedColor = color
        Upscaler.lastInfo = ""
        Upscaler.lastFailure = null
        val effects: List<androidx.media3.common.Effect> = upscaleEffects(effectiveMode, screenHeight) +
            if (color) listOf(ColorTuning) else emptyList()
        // Do not call setVideoEffects(emptyList()): that would re-enable the GL path.
        if (effects.isNotEmpty()) exo.setVideoEffects(effects)
        appliedMode = effectiveMode
    }

    private fun rebuildPlayer() {
        val parameters = exo.playbackParameters
        val tracks = exo.trackSelectionParameters
        val volume = exo.volume
        view.player = null
        exo.release()
        exo = newPlayer()
        exo.playbackParameters = parameters
        exo.trackSelectionParameters = tracks
        exo.volume = volume
        attachListeners()
        view.player = exo
        queuedUrl = null; queuedHeaders = null
        effectFailure = false
        recentDrops = 0; dropWindowStart = 0L
        automaticQuality = null
    }

    /** True when a colour change needs the pipeline rebuilt (neutral ↔ tuned); otherwise it applies live. */
    fun colorNeedsReload(): Boolean = (!ColorTuning.value.isNeutral) != appliedColor

    /** Dropped frames in the last ~10 s — the upscaler turns itself off if the box can't keep up. */
    @Volatile var recentDrops = 0; private set
    private var dropWindowStart = 0L
    private var firstFrameAt = 0L

    fun setSubtitles(on: Boolean) {
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !on).setPreferredTextLanguage("ru").build()
    }

    init {
        runCatching { ColorTuning.load(); SoundMode.load() }
        attachListeners()
    }

    private fun attachListeners() {
        val observed = exo
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (observed !== exo) return
                effectFailure = isVideoEffectFailure(error, effectsActive)
                if (effectFailure) bypassEffects = true
                android.util.Log.w("AnixQ", "native video failure; mode=$appliedMode; effects=$effectFailure", error)
                onError(error.errorCodeName)
            }
            override fun onRenderedFirstFrame() {
                if (observed !== exo) return
                firstFrame = true
                firstFrameAt = android.os.SystemClock.elapsedRealtime()
                recentDrops = 0; dropWindowStart = System.currentTimeMillis()
            }
        })
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                // Decoder seeks and first-time shader compilation can drop startup frames.
                // Judge steady playback after warm-up, not that initial burst.
                if (observed !== exo || !firstFrame || android.os.SystemClock.elapsedRealtime() - firstFrameAt < 3_000) return
                val now = System.currentTimeMillis()
                if (now - dropWindowStart > 10_000) { dropWindowStart = now; recentDrops = 0 }
                recentDrops += droppedFrames
            }
        })
    }

    private var automaticQuality: Boolean? = null
    fun setAutomaticQuality(enabled: Boolean) {
        if (automaticQuality == enabled) return
        automaticQuality = enabled
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setForceHighestSupportedBitrate(!enabled).build()
    }

    /** The next episode waiting in the player's queue (its start gets buffered near the end of this one). */
    private var queuedUrl: String? = null
    private var queuedHeaders: Map<String, String>? = null
    private var queuedMimeType: String? = null
    private var currentHeaders: Map<String, String> = mapOf("Referer" to "${Api.SITE}/", "Origin" to Api.SITE)
    private val legacyHeaders get() = mapOf("Referer" to "${Api.SITE}/", "Origin" to Api.SITE)
    /** Optional read-only media source for local downloads. */
    var offlineDataSource: ((String) -> androidx.media3.datasource.DataSource.Factory?)? = null

    private fun mediaSource(url: String, subtitles: List<ru.qmods.anixq.tv.data.Subtitle>, headers: Map<String, String>, mimeType: String?): androidx.media3.exoplayer.source.MediaSource {
        offlineDataSource?.invoke(url)?.let { factory ->
            return DefaultMediaSourceFactory(factory).createMediaSource(item(url, subtitles, mimeType))
        }
        val upstream = OkHttpDataSource.Factory(Api.http).setDefaultRequestProperties(headers.toMap())
        val raw = androidx.media3.datasource.DefaultDataSource.Factory(context, upstream)
        val cache = if (url.startsWith("https://") && android.net.Uri.parse(url).path.orEmpty().endsWith(".mp4",true)
            && headers.keys.all { it.lowercase() in listOf("referer","origin","user-agent") }) MediaBuffer.current else null
        val factory: androidx.media3.datasource.DataSource.Factory = if(cache==null) raw else androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(cache).setUpstreamDataSourceFactory(raw)
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(factory).createMediaSource(item(url, subtitles, mimeType))
    }

    /** Put the next episode in the queue: the player loads its beginning in advance; "next" then starts at once. */
    fun queueNext(url: String, subtitles: List<ru.qmods.anixq.tv.data.Subtitle> = emptyList(), headers: Map<String, String> = legacyHeaders, mimeType: String? = null) {
        if (queuedUrl == url || exo.mediaItemCount != 1) return
        // Don't roll into it by itself: the app decides (countdown, marathon, sleep timer).
        exo.pauseAtEndOfMediaItems = true
        exo.addMediaSource(mediaSource(url, subtitles, headers, mimeType))
        queuedHeaders = headers.toMap()
        queuedMimeType = mimeType
        queuedUrl = url
    }

    private data class VideoRequest(
        val url: String, val startAt: Double, val subtitles: List<ru.qmods.anixq.tv.data.Subtitle>,
        val headers: Map<String, String>, val mimeType: String?
    )
    private var videoRequest: VideoRequest? = null
    private val videoRetry = VideoStartupRetry()

    /** Start position is retained when only audio advanced before the first video frame. */
    val videoSafePosition: Double get() = if (firstFrame) position else videoRequest?.startAt ?: position

    fun load(url: String, startAt: Double, subtitles: List<ru.qmods.anixq.tv.data.Subtitle> = emptyList(), upscale: Int = appliedMode, headers: Map<String, String> = currentHeaders, mimeType: String? = null) {
        videoRequest = VideoRequest(url, startAt, subtitles.toList(), headers.toMap(), mimeType)
        videoRetry.reset()
        loadMedia(url, startAt, subtitles, upscale, headers, mimeType)
    }

    /** Recover once per load on an audio-playing, frame-less native player. Keep exact source and auth context. */
    fun recoverPicture(manual: Boolean = false): Boolean {
        val request = videoRequest ?: return false
        if (!videoRetry.take(manual, exo.playbackState == Player.STATE_READY, exo.playWhenReady, firstFrame)) return false
        val at = videoSafePosition
        val requestedPlay = exo.playWhenReady || !firstFrame
        val tracks = exo.trackSelectionParameters
        bypassEffects = true
        rebuildPlayer()
        appliedMode = 0
        appliedColor = false
        videoRequest = request.copy(startAt = at)
        loadMedia(request.url, at, request.subtitles, 0, request.headers, request.mimeType)
        exo.trackSelectionParameters = tracks
        exo.playWhenReady = requestedPlay
        return true
    }

    private fun loadMedia(url: String, startAt: Double, subtitles: List<ru.qmods.anixq.tv.data.Subtitle>, upscale: Int, headers: Map<String, String>, mimeType: String?) {
        setAutomaticQuality(ru.qmods.anixq.tv.data.Store.automaticQuality)
        applyUpscale(upscale)
        firstFrame = false
        firstFrameAt = 0L
        effectFailure = false
        loadedAt = System.currentTimeMillis()
        currentHeaders = headers.toMap()
        if (offlineDataSource == null && url == queuedUrl && headers == queuedHeaders && mimeType == queuedMimeType && exo.mediaItemCount > 1) {
            // Already buffering in the queue: jump straight to it.
            exo.seekTo(1, (startAt * 1000).toLong())
            exo.removeMediaItem(0)
            queuedUrl = null
            exo.pauseAtEndOfMediaItems = false
            exo.playWhenReady = true
            return
        }
        queuedUrl = null
        exo.pauseAtEndOfMediaItems = false
        exo.setMediaSource(mediaSource(url, subtitles, headers, mimeType), (startAt * 1000).toLong())
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun item(url: String, subtitles: List<ru.qmods.anixq.tv.data.Subtitle>, mimeType: String?): MediaItem {
        val subs = subtitles.mapIndexed { i, s ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(s.url))
                .setMimeType(when (s.format) {
                    "vtt", "webvtt" -> androidx.media3.common.MimeTypes.TEXT_VTT
                    "srt" -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
                    else -> androidx.media3.common.MimeTypes.TEXT_SSA
                })
                .setLabel(s.label).setLanguage("ru")
                .setSelectionFlags(if (i == 0) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        return MediaItem.Builder().setUri(url).setMediaMetadata(metadata).setSubtitleConfigurations(subs)
            .setMimeType(mimeType ?: androidx.media3.common.MimeTypes.APPLICATION_M3U8.takeIf { url.substringBefore('?').endsWith(".m3u8") })
            .build()
    }

    override val position get() = exo.currentPosition / 1000.0
    override val duration get() = exo.duration.takeIf { it > 0 }?.div(1000.0) ?: 0.0
    override val isPlaying get() = exo.isPlaying || (exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
    override val isBuffering get() = exo.playbackState == Player.STATE_BUFFERING
    // With the next episode queued the player stops at the end of this one instead of "ENDED".
    override val ended get() = exo.playbackState == Player.STATE_ENDED ||
        (queuedUrl != null && exo.currentMediaItemIndex == 0 && exo.duration > 0 && exo.currentPosition >= exo.duration - 400 && !exo.playWhenReady)
    override fun play() { if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0); exo.play() }
    override fun pause() = exo.pause()
    override fun seek(seconds: Double) {
        val at = seconds.coerceAtLeast(0.0)
        if (!firstFrame) videoRequest = videoRequest?.copy(startAt = at)
        exo.seekTo((at * 1000).toLong())
    }
    override fun release() = exo.release()
}

/** Kodik iframe in a WebView, steered with its postMessage API. Used when AnimeLib gives no native stream. */
@SuppressLint("SetJavaScriptEnabled")
class KodikEngine(context: Context) : Engine {
    @Volatile override var position = 0.0; private set
    @Volatile override var duration = 0.0; private set
    @Volatile override var isPlaying = false; private set
    @Volatile override var ended = false; private set
    override val isBuffering get() = !started
    @Volatile private var started = false
    private var startAt = 0.0
    private val main = Handler(Looper.getMainLooper())

    val view: WebView = WebView(context).apply {
        setBackgroundColor(Color.BLACK)
        isFocusable = false
        isFocusableInTouchMode = false
        keepScreenOn = true
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.userAgentString = settings.userAgentString.replace("; wv", "")
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                android.util.Log.d("AnixQ", "kodik console: ${m.message().take(200)}"); return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun onReceivedSslError(v: WebView, h: android.webkit.SslErrorHandler, e: android.net.http.SslError) {
                android.util.Log.w("AnixQ", "kodik ssl error ${e.primaryError} ${e.url}"); h.cancel()
            }
            override fun onReceivedError(v: WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) {
                if (r.isForMainFrame || r.url.host?.contains("kodik") == true) android.util.Log.w("AnixQ", "kodik load error ${e.errorCode} ${r.url}")
            }
        }
        addJavascriptInterface(Bridge(), "AQ")
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    inner class Bridge {
        @JavascriptInterface
        fun event(key: String, value: String) {
            val v = runCatching { JSONObject("{\"v\":$value}").opt("v") }.getOrNull()
            fun num(): Double? = (v as? Number)?.toDouble() ?: (v as? JSONObject)?.let { it.optDouble("time", it.optDouble("duration", Double.NaN)) }?.takeIf { !it.isNaN() }
            when (key) {
                "kodik_player_time_update" -> num()?.let {
                    position = it
                    if (!started) { started = true; if (startAt > 5) main.post { seek(startAt) } }
                }
                "kodik_player_duration_update" -> num()?.let { duration = it }
                "kodik_player_play" -> { isPlaying = true; ended = false; started = true }
                "kodik_player_pause" -> isPlaying = false
                "kodik_player_video_ended" -> { isPlaying = false; ended = true }
            }
        }
    }

    private var loadedAt = 0L
    /** Kodik didn't start by itself (autoplay blocked / old WebView). */
    val stuck get() = !started && loadedAt > 0 && System.currentTimeMillis() - loadedAt > 12_000

    /** Hand the remote to Kodik's own buttons inside the page. */
    fun interactive() {
        view.isFocusable = true; view.isFocusableInTouchMode = true
        view.requestFocus()
        loadedAt = 0
    }

    fun load(url: String, startAt: Double) {
        this.startAt = startAt
        loadedAt = System.currentTimeMillis()
        started = false; ended = false; position = 0.0; duration = 0.0
        val html = """
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
            <body style="margin:0;background:#000;overflow:hidden">
            <iframe id="k" src="$url" style="border:0;width:100vw;height:100vh" allow="autoplay *; fullscreen *" allowfullscreen></iframe>
            <script>
              window.addEventListener('message', function (e) {
                var d = e.data; if (!d || !d.key) return;
                try { AQ.event(String(d.key), JSON.stringify(d.value === undefined ? null : d.value)); } catch (x) {}
              });
              function aq(m, s) {
                var v = { method: m }; if (s !== undefined) v.seconds = s;
                document.getElementById('k').contentWindow.postMessage({ key: 'kodik_player_api', value: v }, '*');
              }
              setTimeout(function () { aq('play'); }, 2500);
            </script></body></html>
        """.trimIndent()
        view.loadDataWithBaseURL("${Api.SITE}/", html, "text/html", "utf-8", null)
    }

    private fun js(s: String) = view.evaluateJavascript(s, null)
    override fun play() { js("aq('play')"); isPlaying = true }
    override fun pause() { js("aq('pause')"); isPlaying = false }
    override fun seek(seconds: Double) { js("aq('seek', ${seconds.coerceAtLeast(0.0).toInt()})"); position = seconds }
    override fun release() { view.loadUrl("about:blank"); view.destroy() }
}
