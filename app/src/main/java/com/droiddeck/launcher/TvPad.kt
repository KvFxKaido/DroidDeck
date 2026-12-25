package com.droiddeck.launcher

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import com.droiddeck.launcher.core.WirelessAdbFix
import com.droiddeck.launcher.input.ScufBridge

/**
 * Docked to a TV, a pad's buttons go to whichever screen was last touched, so one tap on the phone panel strands the
 * controller there. The SCUF bridge's virtual pad ([ScufBridge]) is pinned to the TV the same way as the mouse
 * ([TvMouse]): its buttons always reach the TV, and the first one pressed brings the sticks back too. Android disables a
 * device whose pinned display is gone, so the pin comes off as soon as the TV does.
 */
object TvPad {
    private const val PREFS = "app-ui"
    private const val KEY = "tv-pad-pinned"
    /** The input port scuf-bridge gives its virtual pad (UI_SET_PHYS). */
    private const val PORT = "scuf-bridge/input0"
    /** And its mouse, which exists only while the stick pointer is on ([com.droiddeck.launcher.input.StickPointer]). */
    private const val POINTER = "scuf-bridge/pointer"

    private val main = Handler(Looper.getMainLooper())
    private var applied: Int? = null
    private var appliedKnown = false
    private var watching = false

    /** Follows the TV coming and going for as long as the app runs; DroidDeck is the home app, so that is all the time. */
    fun watch(context: Context) {
        val app = context.applicationContext
        if (watching) return
        watching = true
        app.getSystemService(DisplayManager::class.java)?.registerDisplayListener(object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = sync(app)
            override fun onDisplayRemoved(displayId: Int) = sync(app)
            override fun onDisplayChanged(displayId: Int) {}
        }, main)
    }

    /** Pins the pad to the TV while docked with the bridge on, and unpins it otherwise. Cheap to call often. */
    fun sync(context: Context) {
        val app = context.applicationContext
        ScufBridge.load(app)
        // A session reads the pad through its window on the phone; a pad pinned to the TV would bypass it.
        val tv = if (ScufBridge.enabled && !TvSession.holds) TvOutput.displayId(app) else null
        if (appliedKnown && tv == applied) return
        val pinned = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        if (tv == null && !pinned) { applied = null; appliedKnown = true; return }
        if (!WirelessAdbFix.hasSavedPairing(app)) return
        applied = tv
        appliedKnown = true
        // Marked before the pin runs, so a release asked for while it is still queued is not skipped.
        if (tv != null) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
        TvMouse.worker.execute {
            runCatching {
                val out = if (tv != null) TvMouse.assoc(app, "add $tv '$PORT' '$POINTER'") else TvMouse.assoc(app, "remove '$PORT' '$POINTER'")
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, tv != null).apply()
                TvOutput.log(app, "pad: ${if (tv != null) "pinned $PORT to TV $tv" else "released $PORT"} (${out.trim()})")
            }.onFailure {
                main.post { appliedKnown = false }
                TvOutput.log(app, "pad: could not ${if (tv != null) "pin to TV $tv" else "release"}: ${it.message ?: it.javaClass.simpleName}")
            }
        }
    }
}
