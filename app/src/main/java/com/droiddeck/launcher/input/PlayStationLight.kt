package com.droiddeck.launcher.input

import android.content.Context
import android.hardware.lights.LightState
import android.hardware.lights.LightsManager
import android.hardware.lights.LightsRequest
import android.os.Build
import android.util.Log
import android.view.InputDevice
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The light of PlayStation controllers held at [ScufLight.COLOR]. Android turns a light off when the session that set it
 * closes, so one stays open per controller for as long as the app runs. Main thread only.
 */
object PlayStationLight {
    private const val TAG = "PlayStationLight"
    private const val PREFS = "ps_light"
    private const val KEY_ON = "on"
    private const val SONY = 0x054c
    /** What the kernel driver sets when a controller connects. */
    internal const val DEFAULT_COLOR = 0x000040

    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var enabled by mutableStateOf(true)
        private set
    private var loaded = false
    private val sessions = HashMap<Int, LightsManager.LightsSession>()

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)
    }

    fun set(context: Context, on: Boolean) {
        load(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        enabled = on
        if (supported) apply(InputDevice.getDeviceIds().toSet())
    }

    /** For controllers coming and going; one that already has its colour is left alone. */
    fun sync(context: Context) {
        load(context)
        if (!supported) return
        val ids = InputDevice.getDeviceIds().toSet()
        (sessions.keys - ids).forEach { id -> sessions.remove(id)?.let { runCatching { it.close() } } }
        apply(ids - sessions.keys)
    }

    internal fun argb(on: Boolean): Int = 0xFF000000.toInt() or (if (on) ScufLight.COLOR else DEFAULT_COLOR)

    @RequiresApi(Build.VERSION_CODES.S)
    private fun apply(ids: Set<Int>) {
        for (id in ids) {
            val device = InputDevice.getDevice(id)?.takeIf { it.vendorId == SONY && !it.isVirtual } ?: continue
            if (!enabled && id !in sessions) continue
            runCatching {
                val manager = device.lightsManager
                val lights = manager.lights.filter { it.hasRgbControl() }
                if (lights.isEmpty()) return@runCatching
                val state = LightState.Builder().setColor(argb(enabled)).build()
                val request = LightsRequest.Builder().apply { lights.forEach { addLight(it, state) } }.build()
                sessions.getOrPut(id) { manager.openSession() }.requestLights(request)
            }.onFailure { Log.w(TAG, "light of ${device.name} not set", it) }
        }
    }
}
