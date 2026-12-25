package com.droiddeck.launcher

import android.app.Activity
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.os.Handler
import android.provider.Settings
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface

internal class LauncherRotation(
    private val activity: Activity, private val ui: Handler, private val touching: () -> Boolean,
) : OrientationEventListener(activity) {
    private var watching = false
    private var listening = false
    private var target: Int? = null
    private var temporary: Int? = null
    private val resolver = activity.contentResolver
    private val rotationSetting = object : ContentObserver(ui) {
        override fun onChange(selfChange: Boolean) = sync()
    }

    fun update(resumed: Boolean, preference: Int) {
        val follow = resumed && preference == ActivityInfo.SCREEN_ORIENTATION_USER
        if (follow == watching) return
        watching = follow
        if (watching) {
            resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, rotationSetting)
        } else resolver.unregisterContentObserver(rotationSetting)
        sync()
    }

    private fun unlocked() = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    private fun sync() {
        listening = watching && unlocked()
        if (listening) {
            if (canDetectOrientation()) enable()
        } else {
            disable()
            target = null
            ui.removeCallbacks(correct)
            ui.removeCallbacks(restore)
            restore.run()
        }
    }

    override fun onOrientationChanged(angle: Int) {
        if (!listening) return
        val next = when (angle) {
            in 0..25, in 335..359 -> Surface.ROTATION_0
            in 245..295 -> Surface.ROTATION_90
            in 65..115 -> Surface.ROTATION_270
            else -> null
        }
        if (next == target) return
        target = next
        ui.removeCallbacks(correct)
        if (next != null) ui.postDelayed(correct, 750)
    }

    private val restore = Runnable {
        val forced = temporary ?: return@Runnable
        temporary = null
        if (activity.requestedOrientation == forced) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
    }

    // Android can leave the display unchanged after a stable turn on a tilted phone.
    private val correct = object : Runnable {
        override fun run() {
            val rotation = target ?: return
            val display = activity.window.decorView.display ?: return
            if (display.displayId != Display.DEFAULT_DISPLAY || display.rotation == rotation ||
                display.mode.physicalWidth >= display.mode.physicalHeight || activity.isInMultiWindowMode ||
                activity.isFinishing || activity.isDestroyed || !unlocked()) return
            if (activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_USER) return
            if (touching()) {
                ui.postDelayed(this, 400)
                return
            }
            val requested = when (rotation) {
                Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            temporary = requested
            activity.requestedOrientation = requested
            ui.removeCallbacks(restore)
            ui.postDelayed(restore, 700)
        }
    }
}
