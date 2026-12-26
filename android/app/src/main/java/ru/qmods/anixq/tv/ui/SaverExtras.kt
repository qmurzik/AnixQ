package ru.qmods.anixq.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.qmods.anixq.tv.data.Bookmark
import ru.qmods.anixq.tv.data.Schedule
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Title
import java.io.File
import ru.qmods.anixq.tv.ui.glass.TvGlassBackdrop
import ru.qmods.anixq.tv.ui.glass.TvGlassMaterial

/** Frames saved from the player for the screensaver ("Кадр в заставку"), newest 60 kept. */
object SaverFrames {
    private var dir: File? = null
    fun init(c: Context) { dir = File(c.filesDir, "saver-frames").apply { mkdirs() } }
    fun save(b: Bitmap, title: String): Boolean = runCatching {
        val d = dir ?: return false
        val name = "${System.currentTimeMillis()}_${title.replace(Regex("[^\\p{L}\\p{N} ]"), "").take(60)}.jpg"
        File(d, name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
        true
    }.getOrDefault(false)
    fun list(): List<File> = dir?.listFiles()?.filter { it.extension == "jpg" }?.sortedByDescending { it.lastModified() }.orEmpty()
    fun caption(f: File) = f.nameWithoutExtension.substringAfter('_').ifBlank { null }
}

/** One slide: your own frame, or the wide art of a title you love. */
private sealed interface Slide {
    data class Frame(val file: File) : Slide
    data class Art(val title: Title, val image: String?) : Slide
}

/**
 * Slideshow with a slow "Ken Burns" camera: your frames from the player and the art of favourite / watched /
 * best-rated titles, a big clock — and the countdown to the next episode of what you watch.
 */
@Composable
internal fun FavouritesSaver() {
    val slides = remember {
        val frames = SaverFrames.list().shuffled().take(20).map { Slide.Frame(it) }
        val loved = (Store.titles(Bookmark.FAVORITE) + Store.continueList.map { it.title } + Store.titles(Bookmark.WATCHING) +
            Store.titles(Bookmark.COMPLETED).filter { (it.rating ?: 0.0) >= 8 }).distinctBy { it.id }.shuffled().take(20)
        val fallback = if (frames.size + loved.size < 6) HomeData.rows.value.flatMap { it.second }.distinctBy { it.id }.shuffled().take(20) else emptyList()
        (frames.map { it as Slide } + (loved + fallback).map { Slide.Art(it, null) }).shuffled()
    }
    var i by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val mode by TvAppearance.mode.collectAsState()
    val glass = mode == TvAppearance.Mode.GLASS
    val gentleMotion = !glass || glassAmbientMotion()
    LaunchedEffect(glass, slides.size) {
        if (slides.size > 1) while (true) { delay(12_000L); i += 1 }
    }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(60_000L - now % 60_000L) } }
    val slide = slides.getOrNull(if (slides.isEmpty()) 0 else i % slides.size)
    val artwork: @Composable () -> Unit = {
        Crossfade(slide, animationSpec = tween(if (gentleMotion) (if (glass) 2100 else 1800) else 0), label = "saver") { cur ->
            when (cur) {
                is Slide.Frame -> {
                    val bmp by produceState<Bitmap?>(null, cur.file) { value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(cur.file.path) }.getOrNull() } }
                    bmp?.let { KenBurns(allowed = gentleMotion, ambient = glass) { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                }
                is Slide.Art -> {
                    val art by produceState<String?>(cur.title.poster, cur.title.slug) { value = (TitleCache.detail[cur.title.slug] ?: Spotlight.cached(cur.title.slug) ?: runCatching { Spotlight.get(cur.title.slug) }.getOrNull())?.background ?: cur.title.poster }
                    KenBurns(allowed = gentleMotion, ambient = glass) { Cover(art, Modifier.fillMaxSize()) }
                }
                null -> Box(Modifier.fillMaxSize())
            }
        }
    }
    if (glass) {
        // Static artwork only: the optical plane never contains a TextureView or decoded video.
        TvGlassBackdrop(Modifier.fillMaxSize().testTag("tv-ambient-gallery").background(Color(0xFF080B14)), active = true,
            content = {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                    Color(0xFF101A31), Color(0xFF233653), Color(0xFF080B14)))))
                artwork()
            },
            overlay = {
                val caption = when (slide) {
                    is Slide.Frame -> AmbientCaption("Ваш кадр", SaverFrames.caption(slide.file).orEmpty(), "")
                    is Slide.Art -> AmbientCaption("Галерея AnixQ", slide.title.title, slide.title.meta)
                    null -> AmbientCaption("AnixQ", "Время отдыха", "Добавьте любимые тайтлы или сохраните кадр в заставку")
                }
                GlassAmbientOverlay(now, caption, optical = true)
            })
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            artwork()
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = .7f), .55f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.5f to Color.Transparent, 1f to Color.Black.copy(alpha = .75f))))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 72.dp, bottom = 70.dp).width(640.dp)) {
                Text(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now)), fontSize = 84.sp, fontWeight = FontWeight.Light, color = Color.White)
                Text(java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale("ru")).format(java.util.Date(now)), fontSize = 20.sp, color = Color.White.copy(alpha = .75f))
                Spacer(Modifier.height(24.dp))
                when (slide) {
                    is Slide.Frame -> { Text("Ваш кадр", fontSize = 14.sp, color = Color.White.copy(alpha = .6f)); SaverFrames.caption(slide.file)?.let { Text(it, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2) } }
                    is Slide.Art -> { Text(slide.title.title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2); Text(slide.title.meta, fontSize = 16.sp, color = Color.White.copy(alpha = .7f)) }
                    null -> {}
                }
            }
            NextEpisodeCountdown(Modifier.align(Alignment.TopEnd).padding(48.dp))
        }
    }
}

internal data class AmbientCaption(val label: String, val title: String, val meta: String)

/** No cinematic movement on economy mode, weak devices or when motion is disabled. */
@Composable
internal fun glassAmbientMotion(): Boolean {
    val motion by TvAppearance.motion.collectAsState()
    val quality by TvAppearance.glassQuality.collectAsState()
    return quality != TvAppearance.GlassQuality.ECONOMY && !Store.weakDevice && motion != TvAppearance.Motion.OFF
}

/** Quiet, readable glanceable information, leaving the center of the artwork untouched.
 * The surrounding App consumes wake keys as before: no focusable children are introduced. */
@Composable
internal fun GlassAmbientOverlay(now: Long, caption: AmbientCaption?, optical: Boolean = false) {
    val animate = glassAmbientMotion()
    val pearl = Color(0xFFF9F5F0)
    val silver = Color(0xFFB8CFFF)
    val shadow = Shadow(Color.Black.copy(alpha = .8f), Offset(0f, 3f), 12f)
    val clock = remember(now / 60_000L) { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now)) }
    val date = remember(now / 60_000L) { java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale("ru")).format(java.util.Date(now)) }
    Box(Modifier.fillMaxSize().testTag("tv-ambient-overlay")) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .14f), .22f to Color.Transparent,
            .52f to Color.Transparent, .82f to Color.Black.copy(alpha = .36f), 1f to Color.Black.copy(alpha = .64f))))
        // Only the lower corners are shaded, not the entire picture.
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 54.dp, vertical = 42.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(clock, fontSize = 100.sp, lineHeight = 106.sp, fontWeight = FontWeight.Light,
                    color = pearl, style = TextStyle(shadow = shadow), modifier = Modifier.testTag("tv-ambient-clock"))
                Text(date.replaceFirstChar { it.uppercase() }, fontSize = 23.sp, color = pearl.copy(alpha = .96f),
                    style = TextStyle(shadow = shadow))
                Spacer(Modifier.height(17.dp))
                Text("Любая кнопка — вернуться", fontSize = 13.sp, color = pearl.copy(alpha = .78f),
                    style = TextStyle(shadow = shadow))
            }
            if (caption != null) {
                TvGlassMaterial(modifier = Modifier.widthIn(max = 440.dp).testTag("tv-ambient-caption"), radius = 23.dp,
                    optical = optical, clear = true) {
                    Crossfade(caption, animationSpec = tween(if (animate) 430 else 0), label = "ambientCaption") { current ->
                        Column(Modifier.padding(horizontal = 22.dp, vertical = 17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(current.label.uppercase(), fontSize = 12.sp, letterSpacing = 1.3.sp,
                                color = silver, fontWeight = FontWeight.SemiBold)
                            if (current.title.isNotBlank()) Text(current.title, fontSize = 23.sp, fontWeight = FontWeight.SemiBold,
                                color = pearl, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (current.meta.isNotBlank()) Text(current.meta, fontSize = 15.sp, color = pearl.copy(alpha = .9f),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        NextEpisodeCountdown(Modifier.align(Alignment.TopEnd).padding(horizontal = 48.dp, vertical = 32.dp), optical = optical)
    }
}

/** Slow zoom and drift across the picture, a new direction each time. */
@Composable
private fun KenBurns(allowed: Boolean = true, ambient: Boolean = false, content: @Composable () -> Unit) {
    val p = remember { Animatable(0f) }
    val dir = remember { listOf(-1f, 1f).random() to listOf(-1f, 1f).random() }
    LaunchedEffect(allowed, ambient) { if (allowed && !Store.weakDevice) p.animateTo(1f, tween(14_000, easing = LinearEasing)) else p.snapTo(0f) }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val s = if (ambient) (if (allowed) 1.035f + .045f * p.value else 1f) else 1.06f + .08f * p.value
        scaleX = s; scaleY = s
        translationX = dir.first * (if (ambient) 14.dp else 30.dp).toPx() * p.value; translationY = dir.second * (if (ambient) 8.dp else 16.dp).toPx() * p.value
    }) { content() }
}

/**
 * "Скоро новая серия": the nearest episode (next 2 days) of what you watch, counting down —
 * shown over the screensaver.
 */
@Composable
internal fun NextEpisodeCountdown(modifier: Modifier = Modifier, optical: Boolean = true) {
    val next by produceState<Schedule.Item?>(null) {
        value = runCatching { Schedule.load() }.getOrDefault(emptyList())
            .filter { Schedule.isMine(it.shikiId) && it.at > System.currentTimeMillis() && it.at - System.currentTimeMillis() < 48 * 3600_000L }
            .minByOrNull { it.at }
    }
    val item = next ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(item) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val left = ((item.at - now) / 1000).coerceAtLeast(0)
    val mode by TvAppearance.mode.collectAsState()
    if (mode == TvAppearance.Mode.GLASS) {
        TvGlassMaterial(modifier = modifier, radius = 27.dp, optical = optical, clear = true) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(item.asTitle().poster, Modifier.width(62.dp).height(86.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.padding(start = 16.dp).widthIn(max = 350.dp)) {
                    Text("СКОРО НОВАЯ СЕРИЯ", fontSize = 12.sp, letterSpacing = 1.3.sp,
                        color = Color(0xFFB8CFFF), fontWeight = FontWeight.SemiBold)
                    Text(item.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF9F5F0), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Серия ${item.episode}", fontSize = 14.sp, color = Color(0xFFF9F5F0).copy(alpha = .85f))
                    Text(if (left == 0L) "Серия уже вышла" else if (left >= 3600) "Через %d ч %02d мин".format(left / 3600, left / 60 % 60) else "Через %d мин".format((left + 59) / 60),
                        fontSize = 22.sp, fontWeight = FontWeight.Light, color = Color(0xFFF9F5F0))
                }
            }
        }
        return
    }
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = .55f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(item.asTitle().poster, Modifier.width(58.dp).height(82.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.padding(start = 14.dp)) {
            Text("СКОРО НОВАЯ СЕРИЯ", fontSize = 11.sp, letterSpacing = 2.sp, color = C.pink, fontWeight = FontWeight.Bold)
            Text(item.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, modifier = Modifier.widthIn(max = 320.dp))
            Text("Серия ${item.episode}", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
            Text(if (left == 0L) "уже вышла" else "%d:%02d:%02d".format(left / 3600, left / 60 % 60, left % 60), fontSize = 30.sp, fontWeight = FontWeight.Light, color = Color.White)
        }
    }
}
