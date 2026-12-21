package ru.qmods.anixq.mobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import org.json.*
import ru.qmods.anixq.mobile.data.*
import ru.qmods.anixq.tv.data.*

internal fun mediaPrefs(c: Context) = c.getSharedPreferences("pulse-" + Profiles.current.value?.id,0)
internal fun saveOfflineDetail(context: Context, slug:String, detail:Detail) {
    if(!PlaybackHistory.canRecord(detail.title)) return
    mediaPrefs(context).edit().putString("summary:"+slug,detail.summary?.take(1600))
        .putStringSet("genres:"+slug,detail.genres.toSet()).apply()
}
internal fun saveMoment(c: Context, m: PlayerModel, label: String) {
    val ep = m.episode ?: return
    if (!PlaybackHistory.canRecord(m.title)) return
    val prefs = mediaPrefs(c)
    val old = JSONArray(prefs.getString("moments","[]"))
    val row = JSONObject().put("title",m.title.toSync()).put("ep",ep.id).put("number",ep.number)
        .put("team",m.player?.team?.id).put("time",m.pos).put("note",label.take(180))
    val frameName="moment-${java.util.UUID.randomUUID()}.jpg"
    val frame=c.cacheDir.resolve(frameName)
    row.put("frame",frameName)
    m.exo?.captureFrame({ image ->
        if(image!=null) {
            kotlin.concurrent.thread(isDaemon=true) {
                try { frame.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.JPEG,82,it) } }
                catch(_:java.io.IOException) { frame.delete() }
                finally { image.recycle() }
            }
        }
    },320,180)
    val rows = JSONArray().put(row)
    repeat(minOf(99,old.length())) { rows.put(old.get(it)) }
    prefs.edit().putString("moments",rows.toString()).apply()
}

internal fun activityCounts(times: List<Double>, now: Long): IntArray {
    val cal = java.util.Calendar.getInstance()
    fun day(ms: Long): Long {
        cal.timeInMillis = ms
        return (ms + cal.timeZone.getOffset(ms)) / 86400000L
    }
    val today = day(now)
    val result = IntArray(84)
    times.forEach { val n = today-day((it*1000).toLong()); if (n in 0L..83L) result[83-n.toInt()]++ }
    return result
}

private fun share(c: Context,t: Title) {
    val link = "anixq://title/" + Uri.encode(t.slug)
    val page = t.shikiId?.let { "\nhttps://shikimori.io/animes/$it" }.orEmpty()
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,
        "Советую посмотреть «${t.title}»\nОткрыть в AnixQ · $link$page")
    c.startActivity(Intent.createChooser(intent,"Поделиться"))
}

@Composable
internal fun PulseBar(nav: Nav) {
    val context = LocalContext.current
    val profile by Profiles.current.collectAsState()
    val version by Store.version.collectAsState()
    val prefs = remember(profile) { mediaPrefs(context) }
    var preview by remember(profile) { mutableStateOf<Title?>(null) }
    var tab by remember(profile) { mutableStateOf("") }
    val labels = listOf("Reels","Радио","Моменты","Паспорт","Моя стена","Вспомнить","На вечер","Без сети","Connect")
    LazyRow(contentPadding = PaddingValues(16.dp,8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(labels) { label ->
            val accent = label == labels.first()
            Text(label, color = if (accent) Color.White else Pal.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(if (accent) Color(0xFFBB3266) else Pal.cardHi)
                    .clickable { if (label=="Connect") nav.push(RemoteRoute) else tab=label }.padding(16.dp,10.dp))
        }
    }
    if (tab.isBlank()) return
    val history = remember(version) { PlaybackHistory.entries() }
    val files by Downloads.items.collectAsState()
    val saved = files.values.filter { it.state == Downloads.State.DONE }
    val library = (history.map { it.title } + Bookmark.entries.flatMap { Store.titles(it) }).distinctBy { it.slug }
    val rows = HomeData.rows
    fun genres(t:Title)=prefs.getStringSet("genres:"+t.slug,null).orEmpty()
    val favouriteGenres=remember(version,profile) {
        history.take(60).flatMap { e ->
            val weight=when(Store.rating(e.title.id) ?: 5) { in 1..4 -> 0; in 8..10 -> 3; else -> 1 }
            List(weight) { genres(e.title) }.flatten()
        }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key }
    }
    val picks = remember(rows,version,profile) {
        val types = history.groupingBy { it.title.typeLabel }.eachCount()
        val known = library.map { it.slug }.toSet()
        val similar=history.take(10).flatMap { TitleCache.similar[it.title.slug].orEmpty() }
        (similar+rows.values.flatten()).distinctBy { it.slug }.filter { it.slug !in known && it.statusId != 3 }
            .sortedByDescending { (it.rating ?: 0.0) + genres(it).count { g -> g in favouriteGenres }*.65 + (if(it in similar) 1.0 else 0.0) + (types[it.typeLabel] ?: 0).coerceAtMost(6)*.25 }
    }
    fun open(t: Title) { tab=""; nav.open(t) }
    fun play(r: PlayerRoute) { tab=""; nav.play(r) }
    Dialog({ tab="" },DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(Pal.bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment=Alignment.CenterVertically) {
                Text(tab, color=Pal.text, fontSize=26.sp,fontWeight=FontWeight.Black, modifier=Modifier.weight(1f))
                Text("Закрыть",color=Pal.pink,modifier=Modifier.clickable { tab="" }.padding(10.dp))
            }
            when(tab) {
                "Фрагмент" -> preview?.let { ClipFeed(listOf(it),false,::open,::play,true) }
                "Reels","Радио" -> ClipFeed(if (tab=="Радио") history.map { it.title } else
                    (picks + saved.map { it.title } + library).distinctBy { it.slug },tab=="Радио",::open,::play)
                "Моменты" -> {
                    var moments by remember { mutableStateOf(JSONArray(prefs.getString("moments","[]"))) }
                    if (moments.length()==0) Hint("В плеере нажмите «Ещё» → «Сохранить момент».")
                    LazyColumn {
                        items(moments.length()) { i ->
                            val x = moments.getJSONObject(i)
                            val t = Title.fromSync(x.getJSONObject("title")) ?: return@items
                            val file=context.cacheDir.resolve(x.optString("frame"))
                            if(!Store.noSpoilers && file.isFile) Img(Uri.fromFile(file).toString(),Modifier.fillMaxWidth().height(135.dp))
                            MediaRow(t,"${x.optString("note")} · серия ${x.optString("number")} · ${fmt(x.optDouble("time"))}",
                                { play(PlayerRoute(t,x.getInt("ep"),x.optInt("team").takeIf { it!=0 },x.getDouble("time"))) }) {
                                val copy = JSONArray(moments.toString())
                                copy.remove(i)
                                if(file.isFile) file.delete()
                                prefs.edit().putString("moments",copy.toString()).apply()
                                moments=copy
                            }
                        }
                    }
                }
                "Без сети" -> {
                    if (saved.isEmpty()) Hint("Скачанные серии появятся здесь.")
                    LazyColumn {
                        items(saved) { item ->
                            MediaRow(item.title,"Серия ${item.episode.number} · ${item.team.name} · ${item.quality}",
                                { play(PlayerRoute(item.title,item.episode.id,item.team.id,Store.positions[item.episode.id]?.pos)) })
                            prefs.getString("summary:"+item.title.slug,null)?.let { Hint(it.take(340)) }
                        }
                    }
                }
                "Вспомнить" -> LazyColumn {
                    if(history.isEmpty()) item { Hint("После просмотра здесь появятся ваши заметки и сохранённые сцены.") }
                    items(history) { entry ->
                        MediaRow(entry.title,"Серия ${entry.ep} · ${fmt(entry.pos)}", { play(PlayerRoute(entry.title,resume=true)) })
                        val notes=Notes.get(entry.title.id).episodes
                        val recent=notes.filterKeys { (it.toDoubleOrNull() ?: Double.MAX_VALUE)<(entry.ep.toDoubleOrNull() ?: 0.0) &&
                            Store.isWatched(entry.title,it) }.entries.sortedByDescending { it.key.toDoubleOrNull() }.take(3)
                        recent.forEach { Hint("Серия ${it.key} · ${it.value}") }
                        if(entry.pos>10) Text("▶ Последние 10 секунд",color=Pal.pink,modifier=Modifier.clickable {
                            play(PlayerRoute(entry.title,entry.episodeId,entry.teamId,entry.pos-10))
                        }.padding(16.dp))
                    }
                }
                "Паспорт" -> LazyColumn {
                    item {
                        val stats = StatsCalc.compute(null)
                        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF69284A),Color(0xFF312856)))).padding(20.dp)) {
                            Text("ANIXQ     /     ${profile?.name.orEmpty()}",color=Color.White,fontWeight=FontWeight.Bold)
                            Text("${hours(stats.seconds)} ч",fontSize=40.sp,color=Color.White,fontWeight=FontWeight.Black)
                            Text("${stats.episodes} серий   ·   ${stats.titles} тайтлов",color=Color.White)
                            Spacer(Modifier.height(20.dp))
                            Text("Активность за 12 недель",color=Color.White)
                            val days=activityCounts(Store.positions.values.map { it.at },System.currentTimeMillis())
                            Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                repeat(12) { week ->
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                        repeat(7) { day ->
                                            val count=days[week*7+day]
                                            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp))
                                                .background(if(count==0) Color.White.copy(alpha=.12f) else Color(0xFFFF7AAB).copy(alpha=minOf(1f,.35f+count*.18f))))
                                        }
                                    }
                                }
                            }
                            if(favouriteGenres.isNotEmpty()) Text(favouriteGenres.take(3).joinToString(" · "),color=Color.White)
                            stats.teams.firstOrNull()?.let { Text("Чаще всего · ${it.first}",color=Color.White,modifier=Modifier.padding(top=16.dp)) }
                        }
                        history.firstOrNull()?.let { e ->
                            val accent=posterTone(e.title.thumb, .86f)
                            Text("Цвет интерфейса по постеру · ${e.title.title}",color=Pal.pink,modifier=Modifier.clickable {
                                Looks.posterAccent(lerp(accent,if(Looks.light) Color.Black else Color.White,.34f))
                            }.padding(16.dp))
                            if(Looks.custom!=null) Text("Вернуть обычную тему",color=Pal.muted,modifier=Modifier.clickable { Looks.posterAccent(null) }.padding(16.dp))
                        }
                        Hint("Календарь учитывает последнее сохранение каждой серии.")
                    }
                    items(history.take(8)) { e -> MediaRow(e.title,"Серия ${e.ep} · ${fmt(e.pos)}",{open(e.title)}) }
                }
                "Моя стена" -> {
                    if(library.isNotEmpty()) Hint("Удерживайте постер для видео со звуком. Возможен расход трафика.")
                    if(library.isEmpty()) Hint("Добавьте тайтлы в закладки или начните просмотр.")
                    LazyColumn {
                        items(library.chunked(3)) { titles ->
                            Row(Modifier.padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                titles.forEach { t ->
                                    Column(Modifier.weight(1f).pressable(onLongClick={preview=t; tab="Фрагмент"}) { open(t) }) {
                                        Img(t.poster, Modifier.fillMaxWidth().aspectRatio(.70f).clip(RoundedCornerShape(12.dp)))
                                        Text(t.title,color=Pal.text,maxLines=2,fontSize=12.sp,modifier=Modifier.height(48.dp))
                                    }
                                }
                                repeat(3-titles.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                else -> {
                    var short by remember { mutableStateOf(false) }
                    var mood by remember { mutableStateOf("") }
                    LazyRow {
                        items(listOf("","Комедия","Романтика","Драма","Экшен","Фэнтези")) { genre ->
                            Text(genre.ifBlank { "Все жанры" },color=if(mood==genre) Pal.pink else Pal.muted,
                                modifier=Modifier.clickable { mood=genre }.padding(12.dp))
                        }
                    }
                    val pool = (Store.titles(Bookmark.PLANNED)+picks).distinctBy { it.slug }.filter { mood.isEmpty() || mood in genres(it) }.filter {
                        !short || (it.episodeCount ?: Int.MAX_VALUE) in 1..13
                    }
                    Row {
                        Text(if(short) "До 13 серий ✓" else "До 13 серий",color=Pal.pink,modifier=Modifier.clickable { short=!short }.padding(16.dp))
                        if(pool.isNotEmpty()) Text("Удиви меня",color=Pal.pink,modifier=Modifier.clickable { open(pool.random()) }.padding(16.dp))
                    }
                    if(pool.isEmpty()) Hint("Жанры берутся из открытых ранее карточек. Выберите другой фильтр.")
                    LazyColumn {
                        items(pool) { t -> MediaRow(t,listOfNotNull(t.typeLabel,t.year?.toString(),t.rating?.let { "★ $it" }).joinToString("  ·  "),{open(t)}) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Hint(s:String) = Text(s,color=Pal.muted,modifier=Modifier.padding(16.dp))

@Composable
private fun MediaRow(t:Title,line:String,open:()->Unit,remove:(()->Unit)?=null) {
    val context=LocalContext.current
    Row(Modifier.fillMaxWidth().pressable(onLongClick={ share(context,t) },onClick=open).padding(14.dp,7.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Img(t.thumb,Modifier.size(62.dp,86.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
            Text(t.title,color=Pal.text,fontWeight=FontWeight.Bold,maxLines=2)
            Text(line,color=Pal.muted,fontSize=13.sp,maxLines=3)
        }
        if(remove!=null) Text("Удалить",color=Pal.pink,modifier=Modifier.clickable(onClick=remove).padding(6.dp))
    }
}
