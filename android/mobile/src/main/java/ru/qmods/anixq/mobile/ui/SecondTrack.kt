package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import kotlinx.coroutines.*

data class Caption(val from: Long, val until: Long, val text: String)

internal fun parseCaptions(input: String): List<Caption> {
    val time = Regex("""(\d{1,2}):(\d\d):(\d\d)[,.](\d{3})""")
    fun MatchResult.ms() = groupValues.drop(1).map { it.toLong() }.let {
        ((it[0]*60 + it[1])*60 + it[2])*1000 + it[3]
    }
    return input.replace("\r", "").split(Regex("\n[ \t]*\n+"), limit = 20001).mapNotNull { block ->
        val lines = block.lines()
        val i = lines.indexOfFirst { "-->" in it }
        if (i < 0) return@mapNotNull null
        val pair = time.findAll(lines[i]).take(2).map { it.ms() }.toList()
        val text = lines.drop(i+1).joinToString("\n").trim().take(500).replace(Regex("<[^>]+>"), "")
        if (pair.size == 2 && pair[1] > pair[0] && text.isNotEmpty()) Caption(pair[0],pair[1],text) else null
    }.sortedBy { it.from }
}

@Composable
internal fun SecondTrackPicker(m: PlayerModel, context: Context, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val episode = m.episode?.id
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val track = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    val data = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use {
                        val buf = CharArray(4096)
                        buildString {
                            while (true) {
                                val n = it.read(buf)
                                if (n < 0) break
                                require(length+n <= 2_000_000)
                                append(buf,0,n)
                            }
                        }
                    }
                    parseCaptions(data).also { require(it.isNotEmpty()) }
                }
                if (m.episode?.id == episode) { m.secondTrack = track; close() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                android.widget.Toast.makeText(context,"Нужен файл SRT в UTF-8 до 2 млн символов",1).show()
            } finally { busy = false }
        }
    }
    TextButton(enabled = !busy, onClick = {
        if (m.secondTrack.isEmpty()) pick.launch(arrayOf("*/*")) else m.secondTrack = emptyList()
    }) { Text(if (busy) "Читаем…" else if (m.secondTrack.isEmpty()) "Вторые субтитры · SRT" else "Убрать вторые субтитры", color = Pal.pink) }
}
