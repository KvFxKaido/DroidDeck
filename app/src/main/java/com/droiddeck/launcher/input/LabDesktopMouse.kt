package com.droiddeck.launcher.input

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.hypot

/**
 * Desktop sessions take the mouse with Android pointer capture, which reports raw counts without the system pointer
 * speed or acceleration, and each count moves the desktop cursor one output pixel: slow on a large desktop. This
 * scales that movement in desktop sessions only, with an optional acceleration curve. Games keep the raw counts.
 */
object LabDesktopMouse {
    private const val PREFS = "app-ui"
    private const val KEY_SPEED = "lab-desktop-mouse-speed"
    private const val KEY_ACCEL = "lab-desktop-mouse-accel"
    const val DEFAULT_SPEED = 100
    val speedRange = 50..600
    const val SPEED_STEP = 25

    /** Counts per event below which acceleration adds nothing, so slow, precise moves stay at the set speed. */
    private const val ACCEL_START = 2f
    /** Counts per event over which acceleration climbs to its cap. */
    private const val ACCEL_SPAN = 18f
    private const val ACCEL_MAX = 2.5f

    var speed by mutableIntStateOf(DEFAULT_SPEED)
        private set
    var acceleration by mutableStateOf(false)
        private set
    private var loaded = false

    /** [force] rereads the saved values, for a session that may have been changed from Settings meanwhile. */
    fun load(context: Context, force: Boolean = false) {
        if (loaded && !force) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        speed = prefs.getInt(KEY_SPEED, DEFAULT_SPEED).coerceIn(speedRange)
        acceleration = prefs.getBoolean(KEY_ACCEL, false)
    }

    fun setSpeed(context: Context, percent: Int) {
        speed = percent.coerceIn(speedRange)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_SPEED, speed).apply()
    }

    fun setAcceleration(context: Context, on: Boolean) {
        acceleration = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ACCEL, on).apply()
    }

    /** The factor one captured-mouse movement of [dx], [dy] counts is multiplied by. */
    fun gain(dx: Float, dy: Float): Float = gain(dx, dy, speed, acceleration)

    internal fun gain(dx: Float, dy: Float, speedPercent: Int, accelerate: Boolean): Float {
        val base = speedPercent / 100f
        if (!accelerate) return base
        val extra = ((hypot(dx, dy) - ACCEL_START) / ACCEL_SPAN).coerceIn(0f, 1f) * (ACCEL_MAX - 1f)
        return base * (1f + extra)
    }
}
