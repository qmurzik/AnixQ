package ru.qmods.anixq.tv.data

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** What the player exposes to the phone remote. */
interface RemoteTarget {
    fun remoteCommand(cmd: JSONObject)
    fun remoteState(): JSONObject
}

/**
 * Phone ↔ TV over the internet (any network, any city): end-to-end encrypted JSON through the same
 * public MQTT relay as pairing. The channel and key live in the private GitHub Gist, so a phone
 * synced with the same GitHub account finds this TV by itself.
 *   anixq/rc/<channel>/cmd    phone → TV  (play, toggle, seek, next, prev, skip, volume, stop)
 *   anixq/rc/<channel>/state  TV → phone  (retained: what is on screen now)
 */
object Remote {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ws: WebSocket? = null
    private var pinger: Job? = null
    private var app: Context? = null
    @Volatile private var connected = false
    @Volatile private var wanted = false
    private val seen = LinkedHashSet<String>()

    val online = MutableStateFlow(false)
    val available get() = AnixqId.active || (!AnixqId.bound && Store.remoteChannel.isNotEmpty())
    data class Device(val id:String,val name:String,val role:String,val state:JSONObject?)
    val devices = MutableStateFlow<List<Device>>(emptyList())
    val selectedTarget = MutableStateFlow<String?>(null)
    private var ownSessionId: String? = null
    fun chooseDevice(id:String) { if (devices.value.any { it.id==id && it.role in setOf("tv","desktop") }) { selectedTarget.value=id; tvState.value=devices.value.firstOrNull { it.id==id }?.state; send("ping") } }
    private fun chosen(): String? {
        val candidates=devices.value.filter { it.role in setOf("tv","desktop") }
        return selectedTarget.value?.takeIf { id -> candidates.any { it.id==id } } ?: candidates.singleOrNull()?.id
    }
    private fun wsJson(doc:JSONObject) = ws?.send(doc.toString()) == true

    /** true on the TV (receives commands, publishes what's on screen); false on a phone (the opposite). */
    @Volatile var isTv = true
    /** Phone side: what the TV shows now (decrypted state document), null until it answers. */
    val tvState = MutableStateFlow<JSONObject?>(null)
    private val pendingCmds = java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
    /** The open player, if any. */
    @Volatile var target: RemoteTarget? = null
    /** Opens the search screen with a query from the phone; null when the activity isn't on screen. */
    @Volatile var searchHandler: ((String) -> Unit)? = null
    /** Opens a player in the running UI; null when the activity isn't on screen. */
    @Volatile var navigator: ((JSONObject) -> Unit)? = null

    private val cmdTopic get() = "anixq/rc/${Store.remoteChannel}/cmd"
    private val stateTopic get() = "anixq/rc/${Store.remoteChannel}/state"
    /** Live progress between devices (retained per device, so a device coming online gets the latest at once). */
    private val livePrefix get() = "anixq/rc/${Store.remoteChannel}/live/"
    private val mobileTopic get() = "anixq/rc/${Store.remoteChannel}/phones"
    val phoneMessages = kotlinx.coroutines.flow.MutableSharedFlow<JSONObject>(extraBufferCapacity = 16)
    fun sendPhone(doc: JSONObject): Boolean {
        if (isTv || !connected || !available) return false
        doc.put("sender", Store.deviceId).put("sent", System.currentTimeMillis())
        if (AnixqId.active) return wsJson(JSONObject().put("type","phone").put("message",doc))
        return ws?.send(Mqtt.publish(mobileTopic, seal(doc).toByteArray(), retain = false).toByteString()) == true
    }
    private val myLiveTopic get() = livePrefix + Store.deviceId

    fun start(context: Context) {
        app = context.applicationContext
        wanted = true
        // The channel is created only after the first sync (so a second TV adopts nothing by accident).
        if (ws == null && available) connect()
    }

    /** Called after each sync: connect once a channel exists. */
    fun ensureConnected() { if (wanted && ws == null && available) connect() }

    /** Channel changed (adopted from another device): reconnect on the new topics. */
    fun restart() { pendingLive = null; pendingCmds.clear(); if (wanted) { val c = app; stop(); c?.let { start(it) } } }

    fun stop() { wanted = false; devices.value=emptyList(); selectedTarget.value=null; ownSessionId=null; tvState.value = null; pinger?.cancel(); ws?.close(1000, null); ws = null; connected = false; online.value = false }

    private fun connect() {
        val account=AnixqId.session
        if (account != null) { connectAccount(account); return }
        if (AnixqId.bound || !available) return
        val req = Request.Builder().url("wss://public.cloud.shiftr.io").header("Sec-WebSocket-Protocol", "mqtt").build()
        ws = Api.http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(Mqtt.connect((if (isTv) "anixq-tvrc-" else "anixq-andrc-") + Store.remoteChannel.take(8) + "-" + (1000..9999).random(), "public", "public").toByteString())
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (webSocket !== ws) return
                Mqtt.parse(bytes.toByteArray()) { type, body ->
                    when (type) {
                        2 -> {
                            connected = true; online.value = true
                            webSocket.send(Mqtt.subscribe(if (isTv) cmdTopic else stateTopic).toByteString())
                            webSocket.send(Mqtt.subscribe(livePrefix + "#").toByteString())
                            if (!isTv) webSocket.send(Mqtt.subscribe(mobileTopic).toByteString())
                            pendingLive?.let { publishLiveNow(it) }
                            pinger?.cancel()
                            pinger = scope.launch { while (isActive && connected) { delay(15_000); webSocket.send(byteArrayOf(0xC0.toByte(), 0).toByteString()) } }
                            if (isTv) publishState() else flushCmds()
                        }
                        3 -> {
                            val (t, payload) = Mqtt.publishBody(body)
                            if (isTv && t == cmdTopic && payload.isNotEmpty()) open(String(payload))?.let { handle(it) }
                            else if (!isTv && t == mobileTopic && payload.size in 1..8192) {
                                open(String(payload))?.takeIf {
                                    it.optString("sender") != Store.deviceId &&
                                        it.optLong("sent") in (System.currentTimeMillis()-45000)..(System.currentTimeMillis()+45000)
                                }?.let { phoneMessages.tryEmit(it) }
                            }
                            else if (!isTv && t == stateTopic) tvState.value = if (payload.isEmpty()) null else open(String(payload))
                            else if (t.startsWith(livePrefix) && t != myLiveTopic && payload.isNotEmpty())
                                open(String(payload))?.let { doc -> scope.launch(Dispatchers.Main) { if (webSocket === ws) Store.importSync(doc) } }
                        }
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { if (webSocket === ws) dropped() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (webSocket === ws) dropped() }
        })
    }

    private fun connectAccount(account:AnixqId.Session) {
        val profile=AnixqId.profile()
        val req=Request.Builder().url(AnixqId.url("/v1/live")).build()
        ws=AnixqId.http.newWebSocket(req,object:WebSocketListener() {
            private fun valid(w:WebSocket)=w===ws && AnixqId.same(account,profile)
            override fun onOpen(webSocket:WebSocket,response:Response) {
                if (!valid(webSocket)) return
                webSocket.send(JSONObject().put("type","auth").put("session",account.token)
                    .put("device",(Store.deviceName+" · "+android.os.Build.MODEL).take(80)).put("role",if(isTv)"tv" else "phone").toString())
            }
            override fun onMessage(webSocket:WebSocket,text:String) {
                if (!valid(webSocket) || text.length>128*1024) return
                val event=runCatching { JSONObject(text) }.getOrNull() ?: return
                when (event.optString("type")) {
                    "ready" -> {
                        if(event.optString("account_id")!=account.accountId) { webSocket.close(1008,null); return }
                        ownSessionId=event.optString("session_id")
                        connected=true; online.value=true; Sync.syncNow()
                        wsJson(JSONObject().put("type","devices"))
                        if(isTv) publishState()
                    }
                    "library" -> if(connected) Sync.syncNow()
                    "devices" -> if(connected) {
                        val array=event.optJSONArray("devices") ?: return
                        devices.value=(0 until array.length()).mapNotNull { i ->
                            val d=array.optJSONObject(i) ?: return@mapNotNull null
                            val id=d.optString("session_id")
                            if(id.isBlank() || id==ownSessionId) null else Device(id,d.optString("device"),d.optString("role"),d.optJSONObject("state"))
                        }
                        if(!isTv) { tvState.value=devices.value.firstOrNull { it.id==chosen() }?.state; flushAccountCmds() }
                    }
                    "remote-command" -> if(connected && isTv) event.optJSONObject("command")?.let { handle(it) }
                    "remote-state" -> if(connected && !isTv && event.optString("from")==chosen()) tvState.value=event.optJSONObject("state")
                    "phone" -> if(connected && !isTv) event.optJSONObject("message")?.takeIf {
                        it.optString("sender")!=Store.deviceId && it.optLong("sent") in
                            (System.currentTimeMillis()-45000)..(System.currentTimeMillis()+45000)
                    }?.let { phoneMessages.tryEmit(it) }
                }
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) { if(valid(webSocket)) dropped() }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String) { if(valid(webSocket)) dropped() }
        })
    }
    private fun dropped() {
        connected = false; online.value = false; pinger?.cancel(); ws = null; devices.value=emptyList(); tvState.value=null; ownSessionId=null
        if (wanted) scope.launch { delay(4_000); if (wanted && ws == null) connect() }
    }

    // MARK: crypto (AES-256-GCM, nonce ‖ ciphertext ‖ tag, base64 — same as pairing)

    private fun key() = SecretKeySpec(Base64.decode(Store.remoteKey, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), "AES")

    private fun open(b64: String): JSONObject? = try {
        val sealed = Base64.decode(b64.trim(), Base64.DEFAULT)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
        JSONObject(String(c.doFinal(sealed, 12, sealed.size - 12)))
    } catch (e: Exception) { Log.d("AnixQ", "rc: bad message"); null }

    private fun seal(json: JSONObject): String {
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, nonce))
        return Base64.encodeToString(nonce + c.doFinal(json.toString().toByteArray()), Base64.NO_WRAP)
    }

    // MARK: commands

    private fun handle(m: JSONObject) {
        // Ignore replays and stale commands (clock-tolerant: 2 minutes).
        val id = m.optString("id")
        val at = m.optDouble("at", 0.0)
        val now = System.currentTimeMillis() / 1000.0 + Sync.serverClockOffset
        if (id.isNotEmpty() && !seen.add(id)) return
        while (seen.size > 200) seen.remove(seen.first())
        if (at > 0 && kotlin.math.abs(now - at) > 120) return
        scope.launch(Dispatchers.Main) {
            when (m.optString("cmd")) {
                "play" -> {
                    val nav = navigator
                    if (nav != null) nav(m) else launchActivity(m)
                }
                "volume" -> (app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, if (m.optInt("dir") > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "ping" -> publishState()
                // Search typed or dictated on the phone, shown on the TV.
                "search" -> m.optString("q").trim().takeIf { it.isNotEmpty() }?.let { q ->
                    val h = searchHandler
                    if (h != null) h(q) else app?.let { ctx ->
                        runCatching {
                            ctx.startActivity(Intent(ctx, Class.forName("ru.qmods.anixq.tv.MainActivity")).setAction(Intent.ACTION_SEARCH)
                                .putExtra(android.app.SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        }
                    }
                }
                else -> target?.remoteCommand(m)
            }
        }
    }

    private fun launchActivity(m: JSONObject) {
        val ctx = app ?: return
        runCatching {
            ctx.startActivity(Intent(ctx, Class.forName("ru.qmods.anixq.tv.MainActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("rc_play", m.toString()))
        }.onFailure { Log.w("AnixQ", "rc: can't open activity: ${it.message}") }
    }

    @Volatile private var pendingLive: JSONObject? = null

    /** Our latest change (a small sync document for one title) to the other devices — instant, no GitHub. */
    fun publishLive(doc: JSONObject) {
        if (AnixqId.active) { Sync.changed(); return }
        if (!available) return
        if (connected) publishLiveNow(doc) else pendingLive = doc
    }

    private fun publishLiveNow(doc: JSONObject) {
        val w = ws ?: return
        pendingLive = null
        w.send(Mqtt.publish(myLiveTopic, seal(doc).toByteArray(), retain = true).toByteString())
    }

    /** Phone → TV command (play, toggle, seek {by}, seekTo {to}, next, prev, skip, volume {dir}, stop, ping). */
    fun send(cmd: String, extra: JSONObject = JSONObject()) {
        if (!available) return
        val m = JSONObject(extra.toString()).put("cmd", cmd).put("id", java.util.UUID.randomUUID().toString())
            .put("at", System.currentTimeMillis() / 1000.0 + Sync.serverClockOffset)
        if(AnixqId.active) {
            val target=chosen()
            if(connected && target!=null) wsJson(JSONObject().put("type","remote-command").put("target",target).put("command",m))
            else if (!connected || devices.value.none { it.role in setOf("tv","desktop") }) {
                selectedTarget.value?.let { m.put("_target",it) }
                if(pendingCmds.size<20) pendingCmds.add(m)
                ensureConnected()
            }
            return
        }
        pendingCmds.add(m)
        if (connected) flushCmds() else ensureConnected()
    }

    private fun flushAccountCmds() {
        val dest=chosen() ?: return
        while(true) {
            val m=pendingCmds.poll() ?: break
            val intended=m.optString("_target")
            m.remove("_target")
            if(intended.isNotBlank() && intended!=dest) continue
            if(System.currentTimeMillis()/1000.0+Sync.serverClockOffset-m.optDouble("at")>60)continue
            wsJson(JSONObject().put("type","remote-command").put("target",dest).put("command",m))
        }
    }
    private fun flushCmds() {
        val w = ws ?: return
        while (true) {
            val m = pendingCmds.poll() ?: break
            if (System.currentTimeMillis() / 1000.0 + Sync.serverClockOffset - m.optDouble("at") > 60) continue
            w.send(Mqtt.publish(cmdTopic, seal(m).toByteArray()).toByteString())
        }
    }

    /** Start an episode on the TV (from a moment, optionally). */
    fun playOnTv(title: Title, episodeId: Int, teamId: Int?, pos: Double?) {
        val m = JSONObject().put("title", title.toSync()).put("episodeId", episodeId)
        teamId?.let { m.put("teamId", it) }; pos?.let { m.put("pos", it) }
        send("play", m)
    }

    /** Tell the phone what is on screen (retained, so a remote opened later sees it at once). */
    fun publishState() {
        if (!isTv) return
        val w = ws ?: return
        if (!connected) return
        val s = (target?.remoteState() ?: JSONObject().put("state", "idle"))
            .put("at", System.currentTimeMillis() / 1000.0 + Sync.serverClockOffset).put("device", android.os.Build.MODEL)
        if(AnixqId.active) { wsJson(JSONObject().put("type","remote-state").put("state",s)); return }
        w.send(Mqtt.publish(stateTopic, seal(s).toByteArray(), retain = true).toByteString())
    }
}
