package ru.qmods.anixq.mobile.ui.icons

import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import ru.qmods.anixq.mobile.ui.Looks

/** An independent player preset can override the surrounding app's icon treatment. */
val LocalAnixIconDesign = staticCompositionLocalOf<Looks.Design?> { null }

@Composable
fun AnixIcon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier,
             tint: Color = LocalContentColor.current) {
    val shown = if (Looks.interfaceMode == Looks.Interface.CLASSIC) imageVector else {
        val orbit = (LocalAnixIconDesign.current ?: Looks.design) == Looks.Design.ORBIT
        IconAtlas.get(imageVector, orbit)
    }
    MaterialIcon(shown, contentDescription, modifier, tint)
}

// Preserve illustrations, brand assets, remote thumbnails and caller-selected tint as supplied.
@Composable
fun AnixIcon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier,
             tint: Color = LocalContentColor.current) = MaterialIcon(painter, contentDescription, modifier, tint)

@Composable
fun AnixIcon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier,
             tint: Color = LocalContentColor.current) = MaterialIcon(bitmap, contentDescription, modifier, tint)

private object IconAtlas {
    private data class Key(val name: String, val orbit: Boolean, val rtlAware: Boolean)
    private val cache = HashMap<Key, ImageVector>()
    private val ink = SolidColor(Color.Black)
    @Synchronized
    fun get(source: ImageVector, orbit: Boolean): ImageVector {
        // Only stand in for the UI toolkit's named icons. Never swallow a custom logo named "Play".
        val stock = source.name
        if (stock.substringBefore('.') !in families) return source
        val name = stock.substringAfterLast('.')
        val key = Key(name, orbit, source.autoMirror)
        cache[key]?.let { return it }
        val g = glyph(name, orbit) ?: return source
        val width = if (orbit) 1.82f else 1.55f
        return ImageVector.Builder(
            name = "AnixQ.${if (orbit) "Orbit" else "Lumen"}.$name",
            defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
            autoMirror = key.rtlAware
        ).apply {
            if (g.solid.isNotBlank()) addPath(
                pathData = PathParser().parsePathString(g.solid).toNodes(), fill = ink
            )
            if (g.lines.isNotBlank()) addPath(
                pathData = PathParser().parsePathString(g.lines).toNodes(), stroke = ink,
                strokeLineWidth = width, strokeLineCap = if (orbit) StrokeCap.Round else StrokeCap.Square,
                strokeLineJoin = if (orbit) StrokeJoin.Round else StrokeJoin.Bevel
            )
        }.build().also { cache[key] = it }
    }
    private val families = setOf("Filled", "Outlined", "Rounded", "Sharp", "TwoTone", "AutoMirrored")
}
