package ru.qmods.anixq.tv.ui

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device preference: never exported to the library or applied to the phone. */
object TvAppearance {
    enum class Mode { CLASSIC, PANORAMA, NEON, GLASS }
    enum class GlassQuality { AUTO, FULL, ECONOMY }
    enum class Motion { AUTO, FULL, OFF }
    enum class AmbientStyle(val title: String, val detail: String) {
        CINEMA("Кино", "Арты во весь экран, плавный пролёт"),
        GALLERY("Галерея", "Парящая рамка и отражённый свет"),
        CLOCK("Тихие часы", "Часы в центре, спокойный фон")
    }
    enum class AmbientInterval(val seconds: Int) { SHORT(12), NORMAL(24), LONG(45) }
    /** Device-local text sizing for Aperture; never affects classic, panorama or neon. */
    enum class TextSize(val multiplier: Float) { COMPACT(1f), STANDARD(1.06f), LARGE(1.13f) }
    private var preferences: SharedPreferences? = null
    private val _mode = MutableStateFlow(Mode.CLASSIC)
    val mode = _mode.asStateFlow()
    private val _motion = MutableStateFlow(Motion.AUTO)
    val motion = _motion.asStateFlow()
    private val _glassQuality = MutableStateFlow(GlassQuality.AUTO)
    val glassQuality = _glassQuality.asStateFlow()
    private val _textSize = MutableStateFlow(TextSize.STANDARD)
    val textSize = _textSize.asStateFlow()
    private val _ambientStyle = MutableStateFlow(AmbientStyle.CINEMA)
    val ambientStyle = _ambientStyle.asStateFlow()
    private val _ambientInterval = MutableStateFlow(AmbientInterval.SHORT)
    val ambientInterval = _ambientInterval.asStateFlow()
    fun init(context: Context) {
        preferences = context.applicationContext.getSharedPreferences("tv.appearance", Context.MODE_PRIVATE)
        _mode.value = runCatching { Mode.valueOf(preferences?.getString("interface", null).orEmpty()) }.getOrDefault(Mode.CLASSIC)
        _motion.value = runCatching { Motion.valueOf(preferences?.getString("motionPolicy", null).orEmpty()) }.getOrDefault(Motion.AUTO)
        _glassQuality.value = runCatching { GlassQuality.valueOf(preferences?.getString("glassQuality", null).orEmpty()) }.getOrDefault(GlassQuality.AUTO)
        _ambientStyle.value = runCatching { AmbientStyle.valueOf(preferences?.getString("ambientStyle", null).orEmpty()) }.getOrDefault(AmbientStyle.CINEMA)
        _ambientInterval.value = runCatching { AmbientInterval.valueOf(preferences?.getString("ambientInterval", null).orEmpty()) }.getOrDefault(AmbientInterval.SHORT)
        _textSize.value = runCatching { TextSize.valueOf(preferences?.getString("textSize", null).orEmpty()) }.getOrDefault(TextSize.STANDARD)
    }
    fun select(mode: Mode) {
        preferences?.edit()?.putString("interface", mode.name)?.apply()
        Focus.barActive = false
        Focus.reset("settings")
        Focus.reset("panorama:settings")
        Focus.reset("neon:home")
        _mode.value = mode
    }
    fun chooseMotion(value: Motion) {
        preferences?.edit()?.putString("motionPolicy", value.name)?.apply()
        _motion.value = value
    }
    fun chooseGlassQuality(value: GlassQuality) {
        preferences?.edit()?.putString("glassQuality", value.name)?.apply()
        _glassQuality.value = value
    }
    fun chooseTextSize(value: TextSize) {
        preferences?.edit()?.putString("textSize", value.name)?.apply()
        _textSize.value = value
    }
    fun chooseAmbientStyle(value: AmbientStyle) {
        preferences?.edit()?.putString("ambientStyle", value.name)?.apply()
        _ambientStyle.value = value
    }
    fun chooseAmbientInterval(value: AmbientInterval) {
        preferences?.edit()?.putString("ambientInterval", value.name)?.apply()
        _ambientInterval.value = value
    }
    fun cycleMotion() = chooseMotion(when (_motion.value) {
        Motion.AUTO -> Motion.FULL
        Motion.FULL -> Motion.OFF
        Motion.OFF -> Motion.AUTO
    })
}
