package ru.qmods.anixq.mobile.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject
import ru.qmods.anixq.mobile.data.Downloads
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.*
import ru.qmods.anixq.tv.data.sources.AnimeSources

private val peers = mutableStateMapOf<String,JSONObject>()

@Composable
internal fun PhoneSession() {
    val profile by Profiles.current.collectAsState()
    val connected by Remote.online.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var request by remember(profile,connected) { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(profile,connected) {
        peers.clear()
        if (!connected) return@LaunchedEffect
        val seen = mutableSetOf<String>()
        launch {
            Remote.phoneMessages.collect { data ->
                val from = data.optString("sender")
                if (from.isBlank()) return@collect
                when (data.optString("kind")) {
                    "presence" -> peers[from] = data
                    "download" -> if (data.optString("target") == Store.deviceId && request == null &&
                        seen.add(data.optString("id"))) request = data
                }
            }
        }
        while (isActive) {
            peers.keys.toList().forEach { if ((peers[it]?.optLong("sent") ?: 0L) < System.currentTimeMillis()-35000) peers.remove(it) }
            val info = JSONObject().put("kind","presence").put("model", Build.MODEL)
            Pip.model?.takeIf { PlaybackHistory.canRecord(it.title) }?.let { m ->
                info.put("slug",m.title.slug).put("episode",m.episode?.id).put("pos",m.pos)
                    .put("name",m.title.title).put("number",m.episode?.number).put("playing",m.playing)

            }
            Remote.sendPhone(info)
            delay(15000)
        }
    }
    val data = request ?: return
    LaunchedEffect(data) { delay(45000); request = null }
    if (Pip.videoOnly) return
    val entry = PlaybackHistory.entries().firstOrNull { it.title.slug == data.optString("slug") && it.episodeId == data.optInt("episode") }
    AlertDialog(onDismissRequest = { request = null },
        title = { Text("Загрузка с другого устройства") },
        text = { Text(entry?.let { "Скачать «${it.title.title}», серия ${it.ep} · ${it.teamName}?" }
            ?: "Тайтла ещё нет в истории этого профиля. Сначала синхронизируйте устройства.") },
        confirmButton = {
            if (entry != null) TextButton({
                request = null
                scope.launch {
                    try {
                        val eps = AnimeSources.episodes(entry.title)
                        val ep = eps.single { it.id == entry.episodeId && it.number == entry.ep }
                        if (Profiles.current.value == profile) Downloads.enqueue(entry.title,eps,listOf(ep),entry.teamId) {
                            Toast.makeText(context,it,Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { Toast.makeText(context,"Серия недоступна",Toast.LENGTH_SHORT).show() }
                }
            }) { Text("Скачать") }
        }, dismissButton = { TextButton({ request = null }) { Text("Закрыть") } })
}

@Composable
internal fun PhonePeers(nav: Nav) {
    val context = LocalContext.current
    val last = PlaybackHistory.continueEntries().firstOrNull()
    peers.forEach { (id, info) ->
        val entry = PlaybackHistory.entries().firstOrNull { it.title.slug == info.optString("slug") && it.episodeId == info.optInt("episode") }
        val status = if (info.optBoolean("playing")) "смотрит" else "пауза"
        Text(info.optString("model") + if (entry == null) " · в сети" else " · $status · ${entry.title.title} · серия ${entry.ep}", color = Pal.text)
        if (entry != null) TextButton({
            nav.play(PlayerRoute(entry.title,entry.episodeId,entry.teamId,info.optDouble("pos",entry.pos).coerceAtLeast(0.0)))
        }) { Text("Продолжить здесь") }
        if (last != null) TextButton({
            Remote.publishLive(Store.exportFor(last.title.id))
            val sent = Remote.sendPhone(JSONObject().put("kind","download").put("target",id)
                .put("id",java.util.UUID.randomUUID().toString()).put("slug",last.title.slug).put("episode",last.episodeId))
            Toast.makeText(context,if (sent) "Подтвердите серию на другом устройстве" else "Нет подключения",0).show()
        }) { Text("Запросить загрузку · ${last.title.title} · ${last.ep}") }
    }
}
