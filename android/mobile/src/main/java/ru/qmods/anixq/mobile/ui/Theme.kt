package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import ru.qmods.anixq.mobile.ui.liquid.GlassPreferences
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

/** Look of the app, like the iPhone's styles: dark (classic), OLED, light or as the system; accent colour. */
object Looks {
    enum class Interface(val title: String) { CLASSIC("Классический"), CINEMA("Liquid Glass") }

    var interfaceMode by mutableStateOf(Interface.CINEMA)
        private set

    fun setInterface(value: Interface) {
        interfaceMode = value
        app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putString("interface", value.name).apply()
    }

    // Independent choices: switching appearance never recreates or changes playback.
    enum class Design(val title: String, val subtitle: String) {
        LUMEN("Lumen Cinema", "Кинематографичный · тёплая медь"),
        ORBIT("Orbit", "Современный · мятное стекло"),
    }
    enum class PlayerStyle(val title: String, val subtitle: String) {
        LUMEN("Lumen", "Тонкая строка управления внизу"),
        ORBIT("Orbit", "Компактная панель у большого пальца"),
    }
    var design by mutableStateOf(Design.ORBIT); private set
    var playerStyle by mutableStateOf(PlayerStyle.ORBIT); private set
    var playerLeftHanded by mutableStateOf(false); private set

    fun chooseDesign(value: Design) {
        design = value
        app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putString("design_ab", value.name).apply()
    }
    fun choosePlayerStyle(value: PlayerStyle) {
        playerStyle = value
        app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putString("player_ab", value.name).apply()
    }
    fun choosePlayerLeftHanded(value: Boolean) {
        playerLeftHanded = value
        app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putBoolean("player_left_handed", value).apply()
    }
    enum class Mode(val title: String) { DARK("Тёмная"), OLED("OLED"), LIGHT("Светлая"), SYSTEM("Как в системе") }
    enum class Accent(val title: String, val color: Color, val second: Color) {
        ROSE("Роза", Color(0xFFFF4D7A), Color(0xFF8C52FF)), OCEAN("Океан", Color(0xFF0A84FF), Color(0xFF40C8E0)),
        MINT("Мята", Color(0xFF30D158), Color(0xFF40C8E0)), SUNSET("Закат", Color(0xFFFF9F0A), Color(0xFFFF453A)),
        VIOLET("Фиалка", Color(0xFFBF5AF2), Color(0xFF5E5CE6)), YOU("Material You", Color(0xFFFF4D7A), Color(0xFF8C52FF)),
        DESIGN("Из оформления", Color(0xFF8DE9C5), Color(0xFF4CC5A6)),
    }

    var mode by mutableStateOf(Mode.DARK); private set
    var accent by mutableStateOf(Accent.DESIGN); private set
    /** Resolved for the current system setting (SYSTEM → light or dark). */
    var light by mutableStateOf(false)
    /** Wallpaper colour for "Material You" (Android 12+). */
    var custom by mutableStateOf<Color?>(null)
        private set
    fun posterAccent(color:Color?) {
        custom=color
        app.getSharedPreferences("looks",0).edit().apply {
            if(color==null) remove("posterAccent") else putInt("posterAccent",color.toArgb())
        }.apply()
    }
    var dynamic by mutableStateOf<Color?>(null)

    private lateinit var app: Context
    fun init(c: Context) {
        app = c.applicationContext
        val p = app.getSharedPreferences("looks", Context.MODE_PRIVATE)
        custom = if (p.contains("posterAccent")) Color(p.getInt("posterAccent",0)) else null
        // A one-time adoption of the new interface; users can always return to Classic.
        if (!p.getBoolean("liquid_v2_seen", false)) {
            interfaceMode = Interface.CINEMA
            p.edit().putString("interface", Interface.CINEMA.name).putBoolean("liquid_v2_seen", true).apply()
        } else {
            interfaceMode = Interface.entries.firstOrNull { it.name == p.getString("interface", null) } ?: Interface.CINEMA
        }
        GlassPreferences.load(app)
        mode = Mode.entries.getOrElse(p.getInt("mode", 0)) { Mode.DARK }
        accent = Accent.entries.getOrElse(p.getInt("accent", Accent.DESIGN.ordinal)) { Accent.DESIGN }
        design = Design.entries.firstOrNull { it.name == p.getString("design_ab", null) } ?: Design.ORBIT
        playerStyle = PlayerStyle.entries.firstOrNull { it.name == p.getString("player_ab", null) } ?: PlayerStyle.ORBIT
        playerLeftHanded = p.getBoolean("player_left_handed", false)
        if (Build.VERSION.SDK_INT >= 31) dynamic = Color(app.getColor(android.R.color.system_accent1_400))
    }
    fun set(m: Mode) { mode = m; app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putInt("mode", m.ordinal).apply() }
    fun set(a: Accent) { posterAccent(null); accent = a; app.getSharedPreferences("looks", Context.MODE_PRIVATE).edit().putInt("accent", a.ordinal).apply() }
}

/** Colours of the current look. Read in composition, so a change repaints everything at once. */
object Pal {
    private val dark get() = !Looks.light
    private val oled get() = Looks.mode == Looks.Mode.OLED

    private val liquid get() = Looks.interfaceMode == Looks.Interface.CINEMA
    private val lumen get() = Looks.design == Looks.Design.LUMEN
    val bg get() = if (liquid) {
        if (dark) if (oled) Color.Black else if (lumen) Color(0xFF15121A) else Color(0xFF19151F)
        else if (lumen) Color(0xFFF5F0E7) else Color(0xFFF7F4EE)
    } else if (dark) Color.Black else Color(0xFFF2F2F7)
    val card get() = if (liquid) { if (dark) if (oled) Color(0xFF121116) else if (lumen) Color(0xFF211A1D) else Color(0xFF251E2E) else Color.White }
        else if (dark) if (oled) Color(0xFF0E0E10) else Color(0xFF1C1C1E) else Color.White
    val cardHi get() = if (liquid) { if (dark) if (oled) Color(0xFF1D1B25) else if (lumen) Color(0xFF302429) else Color(0xFF342A3C) else if (lumen) Color(0xFFEAE2D5) else Color(0xFFEAE7EE) }
        else if (dark) if (oled) Color(0xFF1C1C1E) else Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val stroke get() = if (dark) Color.White.copy(alpha = .10f) else Color.Black.copy(alpha = .10f)
    val text get() = if (liquid) { if (dark) if (lumen) Color(0xFFF5F0E7) else Color(0xFFF7F4EE) else if (lumen) Color(0xFF251C1A) else Color(0xFF211927) }
        else if (dark) Color.White else Color.Black
    val muted get() = if (liquid) { if (dark) if (lumen) Color(0xFFBEABA6) else Color(0xFFB8AEBF) else if (lumen) Color(0xFF6F5A52) else Color(0xFF685F72) }
        else if (dark) Color(0xFF8E8E93) else Color(0xFF6C6C70)
    val faint get() = if (dark) Color(0xFF746A7D) else Color(0xFF9A939F)
    val designAccent get() = if (lumen) { if (dark) Color(0xFFD9A774) else Color(0xFF8A522B) }
        else { if (dark) Color(0xFF8DE9C5) else Color(0xFF126E58) }
    val pink: Color get() = Looks.custom ?: when (Looks.accent) {
        Looks.Accent.DESIGN -> if (liquid) designAccent else Looks.Accent.ROSE.color
        Looks.Accent.YOU -> Looks.dynamic ?: Looks.accent.color
        else -> Looks.accent.color
    }
    val violet: Color get() = if (Looks.accent == Looks.Accent.DESIGN && liquid) {
        if (lumen) if (dark) Color(0xFFB87956) else Color(0xFF6D4023)
        else if (dark) Color(0xFF5BC8B7) else Color(0xFF1B7B70)
    } else Looks.accent.second
    val gold = Color(0xFFFFD60A)
    val green = Color(0xFF30D158)
    val orange = Color(0xFFFF9F0A)
    val red = Color(0xFFFF453A)
    val blue = Color(0xFF0A84FF)
    val teal = Color(0xFF40C8E0)
    val purple = Color(0xFFBF5AF2)
    val indigo = Color(0xFF5E5CE6)
    val accent get() = Brush.horizontalGradient(listOf(pink, violet))
    val progress get() = Brush.horizontalGradient(listOf(pink, pink.copy(alpha = 0.6f)))

    fun score(s: Double): Color = when { s >= 8 -> green; s >= 6.5 -> orange; else -> red }
}

@Composable
fun AnixTheme(content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    Looks.light = when (Looks.mode) { Looks.Mode.LIGHT -> true; Looks.Mode.SYSTEM -> !system; else -> false }
    val base = Typography()
    val headlineFont = if (Looks.interfaceMode == Looks.Interface.CINEMA && Looks.design == Looks.Design.LUMEN)
        FontFamily.Serif else FontFamily.Default
    val context = LocalContext.current
    val onAccent = if (Pal.pink.luminance() > .45f) Color(0xFF201524) else Color.White
    val scheme = if (Looks.light) {
        (if (Looks.accent == Looks.Accent.YOU && Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(context) else lightColorScheme()).copy(
            primary = Pal.pink, onPrimary = onAccent, secondary = Pal.violet, background = Pal.bg, onBackground = Pal.text,
            surface = Pal.bg, onSurface = Pal.text, surfaceVariant = Pal.card, onSurfaceVariant = Pal.muted, surfaceContainer = Pal.card,
            surfaceContainerHigh = Pal.card, surfaceContainerHighest = Pal.cardHi, surfaceContainerLow = Pal.card, surfaceContainerLowest = Pal.bg,
            outline = Pal.faint, outlineVariant = Pal.cardHi, secondaryContainer = Pal.cardHi, onSecondaryContainer = Pal.text)
    } else {
        (if (Looks.accent == Looks.Accent.YOU && Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(context) else darkColorScheme()).copy(
            primary = Pal.pink, onPrimary = onAccent, secondary = Pal.violet, onSecondary = Color.White,
            background = Pal.bg, onBackground = Pal.text, surface = Pal.bg, onSurface = Pal.text,
            surfaceVariant = Pal.card, onSurfaceVariant = Pal.muted, surfaceContainer = Pal.card,
            surfaceContainerHigh = Pal.cardHi, surfaceContainerHighest = Pal.cardHi, surfaceContainerLow = Pal.card,
            surfaceContainerLowest = Pal.bg, outline = Pal.faint, outlineVariant = Pal.cardHi,
            secondaryContainer = Pal.cardHi, onSecondaryContainer = Pal.text)
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = if (Looks.interfaceMode != Looks.Interface.CINEMA) Shapes() else if (Looks.design == Looks.Design.LUMEN)
            Shapes(extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
                large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(22.dp))
            else Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
                large = RoundedCornerShape(25.dp), extraLarge = RoundedCornerShape(30.dp)),
        typography = base.copy(
            titleLarge = TextStyle(fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            headlineLarge = TextStyle(fontFamily = headlineFont, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        ),
    ) {
        // Without a Surface the default text colour is black: use the theme's text colour everywhere.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Pal.text, content = content)
    }
}
