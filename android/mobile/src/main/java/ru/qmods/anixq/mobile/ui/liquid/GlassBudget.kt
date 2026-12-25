package ru.qmods.anixq.mobile.ui.liquid

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** No device polling, new permissions or per-card receivers. Explicit choices always win. */
internal fun effectiveGlassQuality(
    selected: GlassQuality, powerSave: Boolean, lowRam: Boolean, thermalLimited: Boolean,
): GlassQuality = if (selected == GlassQuality.AUTO && (powerSave || lowRam || thermalLimited)) {
    GlassQuality.ECONOMY
} else selected

internal object GlassBudget {
    private var installed = false
    private var lowRam by mutableStateOf(false)
    private var powerSave by mutableStateOf(false)
    private var thermalLimited by mutableStateOf(false)
    val effective: GlassQuality
        get() = effectiveGlassQuality(GlassPreferences.quality, powerSave, lowRam, thermalLimited)

    /** Registered once for the application process, never holding an Activity or composable. */
    fun start(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val power = app.getSystemService(PowerManager::class.java) ?: return
        lowRam = app.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                powerSave = power.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        powerSave = power.isPowerSaveMode
        if (Build.VERSION.SDK_INT >= 29) {
            try { ThermalBudget29.observe(power) { thermalLimited = it } }
            catch (_: RuntimeException) { /* vendor service unavailable; other signals still apply */ }
        }
    }
}

@RequiresApi(29)
private object ThermalBudget29 {
    fun observe(power: PowerManager, limited: (Boolean) -> Unit) {
        power.addThermalStatusListener { status -> limited(status >= PowerManager.THERMAL_STATUS_MODERATE) }
        limited(power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
    }
}
