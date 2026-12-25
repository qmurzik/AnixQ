package ru.qmods.anixq.mobile.ui.liquid

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val LocalMediaTone = staticCompositionLocalOf<Color?> { null }

/** A small offline colour sample per title, not a screenshot or video sample. */
@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun MediaGlassEnvironment(posterUrl: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val enabled = GlassBudget.effective.let { it == GlassQuality.AUTO || it == GlassQuality.HIGH }
    var tone by remember(posterUrl, enabled) { mutableStateOf<Color?>(null) }
    LaunchedEffect(context, posterUrl, enabled) {
        if (!enabled || posterUrl == null || !posterUrl.startsWith("https://")) return@LaunchedEffect
        // Inspect the existing on-disk cover, never run an image/network request.
        // The app's Coil HTTP fetcher keys this cache by its input URL.
        tone = withContext(Dispatchers.IO) {
            try {
                Coil.imageLoader(context).diskCache?.openSnapshot(posterUrl)?.use { snapshot ->
                    val file = snapshot.data.toFile().absolutePath
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 48) sample *= 2
                    val image = BitmapFactory.decodeFile(file, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: return@use null
                    try {
                        val swatches = ArrayList<Int>(64)
                        for (y in 0 until 8) for (x in 0 until 8) {
                            swatches.add(image.getPixel((2*x+1)*image.width/16, (2*y+1)*image.height/16))
                        }
                        mediaArtSwatch(swatches)?.let { Color(it) }
                    } finally { image.recycle() }
                }
            } catch (_: IOException) { null } // cache may have been cleared
              catch (_: IllegalStateException) { null } // closed during teardown
        }
    }
    CompositionLocalProvider(LocalMediaTone provides tone, content = content)
}

/** Weighted average keeps an isolated vivid logo from dominating a whole title. */
internal fun mediaArtSwatch(pixels: List<Int>): Int? {
    var sr = 0; var sg = 0; var sb = 0; var weight = 0
    for (pixel in pixels) {
        if (pixel ushr 24 < 192) continue
        val r = pixel ushr 16 and 255; val g = pixel ushr 8 and 255; val b = pixel and 255
        val w = 1 + (maxOf(r,g,b) - minOf(r,g,b)) / 48
        sr += r*w; sg += g*w; sb += b*w; weight += w
    }
    return if (weight == 0) null else
        0xFF000000.toInt() or ((sr/weight) shl 16) or ((sg/weight) shl 8) or (sb/weight)
}
