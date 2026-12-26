package ru.qmods.anixq.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.tv.material3.LocalTextStyle
import ru.qmods.anixq.tv.R

/** Reuse the bundled Cyrillic Manrope family throughout the new television interface. */
internal val ApertureFont = FontFamily(
    Font(R.font.manrope_400, FontWeight.Normal),
    Font(R.font.manrope_500, FontWeight.Medium),
    Font(R.font.manrope_600, FontWeight.SemiBold),
    Font(R.font.manrope_700, FontWeight.Bold),
)

/**
 * The application-local scale changes sp, not dp, or the user's Android settings.
 * Limit the range to keep remote-sized controls, episode grids and playback overlays usable.
 * Read the parent density once at the TV root; never apply this again in nested themes.
 */
@Composable
internal fun apertureDensity(enabled: Boolean): Density {
    val parent = LocalDensity.current
    val size by TvAppearance.textSize.collectAsState()
    return if (!enabled || size.multiplier == 1f) parent
    else remember(parent, size) { Density(parent.density, parent.fontScale * size.multiplier) }
}

@Composable
internal fun apertureTextStyle(enabled: Boolean): TextStyle {
    val parent = LocalTextStyle.current
    return if (!enabled) parent else parent.copy(fontFamily = ApertureFont)
}
