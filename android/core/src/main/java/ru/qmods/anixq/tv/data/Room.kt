package ru.qmods.anixq.tv.data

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

/** What a room needs from the player. */
interface RoomPlayer {
    fun roomState(): JSONObject
    fun roomApply(m: JSONObject)
}

/**
 * "Смотреть вместе": the same watch rooms as the iPhone app and the web page
 * (qmurzik.github.io/AnixQ/room/#id). The TV hosts; friends join from AnixQ on iPhone or a browser.
 */
object Room {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ws: WebSocket? = null
    private var beat: Job? = null
    private var lastSent = 0L
    @Volatile private var connected = false
    @Volatile var applying = false; private set
    private val me by lazy { Store.devicePrefix + "-" + (100000..999999).random() }
    /** How we're shown to the others in the room. */
    @Volatile var myName = "AnixQ TV"
    /** A room was joined before any player was open: the first state tells what to open. */
    @Volatile var onStateWithoutPlayer: ((JSONObject) -> Unit)? = null
    private var joining = false
    private var newTransport = false
    @Volatile private var roomHost = false
    private var roomProfile = ""
    val status = MutableStateFlow<String?>(null)

    data class ChatLine(val name: String, val text: String, val at: Long = System.currentTimeMillis())
    data class Poll(val id: String, val question: String, val options: List<String>, val votes: Map<String, Int> = emptyMap(), val closed: Boolean = false)

    val roomId = MutableStateFlow<String?>(null)
    /** What friends write / send — shown over the TV picture. */
    val chat = MutableStateFlow<List<ChatLine>>(emptyList())
    val reactions = MutableStateFlow<List<Pair<String, Long>>>(emptyList())
    val poll = MutableStateFlow<Poll?>(null)
    val people = MutableStateFlow<Map<String, Pair<String, Long>>>(emptyMap())
    @Volatile var player: RoomPlayer? = null

    fun link(id: String) = "https://qmurzik.github.io/AnixQ/room/#$id"
    private val topic get() = roomId.value?.let { "anixq/rooms/$it" }

    fun create(): String {
        val abc = "abcdefghjkmnpqrstuvwxyz23456789"
        val server=AnixqId.configured
        if(server && !AnixqId.active) { status.value="Войдите в AnixQ ID в настройках, чтобы создать комнату"; return "" }
        val id=if(server) ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) } else (1..10).map { abc.random() }.joinToString("")
        leave(silently = true)
        newTransport=server; roomProfile=AnixqId.profile(); status.value="Подключаемся…"
        roomId.value = id
        joining = false
        connect()
        startBeat()
        return id
    }

    /** Join a friend's room (link qmurzik.github.io/AnixQ/room/#id or anixq://room/id). */
    fun join(id: String) {
        if (roomId.value == id) return
        if(AnixqId.configured && !id.matches(Regex("[0-9a-f]{32}"))) {
            status.value="Старая ссылка комнаты больше не поддерживается. Попросите новую."; return
        }
        leave(silently = true)
        newTransport=AnixqId.configured; roomProfile=AnixqId.profile(); status.value="Подключаемся…"
        roomId.value = id
        joining = true
        connect()
        startBeat()
    }

    fun ask(options: List<String>) {
        val names = options.map { it.trim().take(50) }.filter { it.isNotBlank() }.distinct().take(4)
        if (names.size<2) return
        val p=Poll(java.util.UUID.randomUUID().toString(),"Что смотрим дальше?",names)
        poll.value=p
        send(JSONObject().put("type","poll").put("pollId",p.id).put("question",p.question).put("options",org.json.JSONArray(names)))
    }
    fun vote(index:Int) {
        val p=poll.value ?: return
        if(p.closed || index !in p.options.indices) return
        poll.value=p.copy(votes=p.votes+(me to index))
        send(JSONObject().put("type","vote").put("pollId",p.id).put("option",index))
    }
    fun chat(text: String) {
        val t = text.trim().take(200).ifEmpty { return }
        chat.value = (chat.value + ChatLine("Вы", t)).takeLast(30)
        send(JSONObject().put("type", "chat").put("text", t))
    }

    fun react(emoji: String) {
        val now = System.currentTimeMillis()
        reactions.value = (reactions.value.filter { now - it.second < 4000 } + (emoji to now)).takeLast(12)
        send(JSONObject().put("type", "react").put("emoji", emoji))
    }

    private fun startBeat() {
        beat = scope.launch {
            while (isActive) {
                delay(10_000)
                val now = System.currentTimeMillis()
                people.value = people.value.filterValues { now - it.second < 45_000 }
                val playing = player?.roomState()?.optBoolean("playing") == true
                if(newTransport && !roomHost && now-lastSent>25_000) send(JSONObject().put("type","join"))
                else if (playing || now - lastSent > 25_000) sendState()
            }
        }
    }

    fun leave(silently: Boolean = false) {
        if (roomId.value == null) return
        if (!silently) send(JSONObject().put("type", "leave"))
        beat?.cancel(); ws?.close(1000, null); ws = null; connected = false
        roomHost=false; status.value=null; roomId.value = null; people.value = emptyMap(); chat.value = emptyList(); reactions.value = emptyList(); poll.value = null
    }

    private fun connect() {
        if(newTransport) { connectAccountRoom(); return }
        val req = Request.Builder().url("wss://public.cloud.shiftr.io").header("Sec-WebSocket-Protocol", "mqtt").build()
        ws = Api.http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(Mqtt.connect("anixq-$me", "public", "public").toByteString())
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                Mqtt.parse(bytes.toByteArray()) { type, body ->
                    when (type) {
                        2 -> {
                            connected = true
                            topic?.let { webSocket.send(Mqtt.subscribe(it).toByteString()) }
                            scope.launch { while (isActive && connected) { delay(15_000); webSocket.send(byteArrayOf(0xC0.toByte(), 0).toByteString()) } }
                            if (joining) send(JSONObject().put("type", "join")) else sendState()
                        }
                        3 -> {
                            val (t, payload) = Mqtt.publishBody(body)
                            if (t == topic) runCatching { received(JSONObject(String(payload))) }
                        }
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false; ws = null
                if (roomId.value != null) scope.launch { delay(3000); if (roomId.value != null && ws == null) connect() }
            }
        })
    }

    private fun connectAccountRoom() {
        val id=roomId.value ?: return
        val account=AnixqId.session
        val request=Request.Builder().url(AnixqId.url("/v1/rooms/live")).build()
        ws=AnixqId.http.newWebSocket(request,object:WebSocketListener() {
            private fun valid(w:WebSocket) = w===ws && roomId.value==id && roomProfile==AnixqId.profile()
            override fun onOpen(webSocket:WebSocket,response:Response) {
                if(!valid(webSocket))return
                val hello=JSONObject().put("type","hello").put("room",id).put("member",me)
                    .put("name",myName.take(80)).put("mode",if(joining)"join" else "create")
                account?.let { hello.put("session",it.token) }
                webSocket.send(hello.toString())
            }
            override fun onMessage(webSocket:WebSocket,text:String) {
                if(!valid(webSocket) || text.length>128*1024)return
                val m=runCatching { JSONObject(text) }.getOrNull() ?: return
                when(m.optString("type")) {
                    "ready" -> { connected=true;roomHost=m.optBoolean("host");status.value=null
                        if(roomHost)sendState() else send(JSONObject().put("type","join"))
                    }
                    "error" -> {
                        val error=m.optString("error")
                        if(error in setOf("room_expired","room_full","invalid_room","host_only","unauthorized")) {
                            leave(silently=true);status.value="Комната недоступна"
                        } else status.value="Сообщение не принято сервером"
                    }
                    else -> if(connected)received(m)
                }
            }
            private fun dropped(w:WebSocket) {
                if(!valid(w))return
                connected=false;ws=null;status.value="Восстанавливаем связь…"
                scope.launch{delay(3000);if(roomId.value==id && ws==null && roomProfile==AnixqId.profile())connect()}
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) { dropped(webSocket) }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String) { dropped(webSocket) }
        })
    }

    private fun received(m: JSONObject) {
        val from = m.optString("from")
        if (from == me || from.isEmpty()) return
        val name = m.optString("name").ifBlank { "Друг" }
        when (m.optString("type")) {
            "chat" -> m.optString("text").takeIf { it.isNotBlank() }?.let { chat.value = (chat.value + ChatLine(name, it.take(200))).takeLast(30) }
            "react" -> m.optString("emoji").takeIf { it.isNotBlank() }?.let {
                val now = System.currentTimeMillis()
                reactions.value = (reactions.value.filter { now - it.second < 4000 } + (it.take(4) to now)).takeLast(12)
            }
            "poll" -> {
                val opts = m.optJSONArray("options")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                val id = m.optString("pollId")
                val cur = poll.value
                if (cur != null && cur.id == id && m.has("option")) poll.value = cur.copy(closed = true)
                else if (id.isNotEmpty() && opts.isNotEmpty()) poll.value = Poll(id, m.optString("question"), opts)
            }
            "vote" -> poll.value?.let { p -> if (p.id == m.optString("pollId")) poll.value = p.copy(votes = p.votes + (from to m.optInt("option"))) }
        }
        when (m.optString("type")) {
            "leave" -> { people.value = people.value - from; return }
            "join" -> { people.value = people.value + (from to (m.optString("name") to System.currentTimeMillis())); sendState(); return }
            "state" -> {
                people.value = people.value + (from to (m.optString("name") to System.currentTimeMillis()))
                scope.launch(Dispatchers.Main) {
                    val p = player
                    if (p == null) { onStateWithoutPlayer?.invoke(m); return@launch }
                    applying = true
                    try { p.roomApply(m) } finally { applying = false }
                }
            }
            else -> people.value = people.value + (from to (m.optString("name") to System.currentTimeMillis()))
        }
    }

    /** Our position after a local action (play/pause/seek/episode change). */
    fun sendState() {
        if (applying || roomId.value == null || (newTransport && !roomHost)) return
        val s = player?.roomState() ?: return
        if(newTransport) { s.remove("stream"); s.remove("kodik") }
        send(s.put("type", "state"))
    }

    private fun send(m: JSONObject) {
        val w = ws ?: return
        val t = topic ?: return
        if (!connected) return
        m.put("from", me).put("name", myName).put("sentAt", System.currentTimeMillis() / 1000.0 + Sync.serverClockOffset)
        lastSent = System.currentTimeMillis()
        if(newTransport) w.send(m.toString()) else w.send(Mqtt.publish(t, m.toString().toByteArray()).toByteString())
    }
}
