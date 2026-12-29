package com.droiddeck.launcher

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import com.droiddeck.launcher.core.WirelessAdbFix
import com.droiddeck.launcher.input.PlayStationLight
import com.droiddeck.launcher.input.ScufBridge

/**
 * Docked to a TV, a pad's buttons go to whichever screen was last touched, so one tap on the phone panel strands the
 * controller there. The SCUF bridge's virtual pad ([ScufBridge]) is pinned to the TV the same way as the mouse
 * ([TvMouse]): its buttons always reach the TV, and the first one pressed brings the sticks back too. Android disables a
 * device whose pinned display is gone, so the pin comes off as soon as the TV does.
 *
 * PlayStation pads have no input port over Bluetooth and are pinned by descriptor, which takes Android 16. A connected
 * pad keeps such a pin after it is removed, so instead of being released it is moved to the phone's screen. That is only
 * safe once the TV is gone: Android gives a press for a screen without focus 8 seconds, then calls the app frozen. So
 * these pads stay on the TV through a session too, and the front end there hands it their input ([TvSession.padEvent]).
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

    private const val KEY_PADS = "tv-pad-descriptors"
    private const val SONY = 0x054c
    private const val RETRY_MS = 3_000L
    private const val RETRIES = 3
    private val DESCRIPTOR = Regex("[0-9a-f]{40}")
    private var padsApplied: Pads? = null
    private var padRetries = 0
    /** Connected pads that Android now sends to the phone's screen whatever has focus. */
    private var onPhone = emptySet<String>()
    private var afterPin: Runnable? = null
    private const val PIN_WAIT_MS = 3_000L

    /** Runs [move] once no pad is tied to the phone's screen any more, or after [PIN_WAIT_MS]. */
    fun beforeLeavingPhone(move: () -> Unit) {
        afterPin?.let(main::removeCallbacks)
        afterPin = null
        if (onPhone.isEmpty()) return move()
        val run = Runnable { afterPin = null; move() }
        afterPin = run
        main.postDelayed(run, PIN_WAIT_MS)
    }

    private fun padsLeftPhone() {
        if (onPhone.isNotEmpty()) com.droiddeck.launcher.ui.DualScreenPanel.catchPress()
        onPhone = emptySet()
        afterPin?.let { main.removeCallbacks(it); it.run() }
    }

    internal data class Pads(val tv: Int?, val connected: Set<String>)

    /** The helper command that brings the pads in line, or null when nothing is pinned or connected. */
    internal fun padCommand(want: Pads, pinned: Set<String>): String? {
        val pads = (if (want.tv != null) want.connected else pinned).filter { DESCRIPTOR.matches(it) }.sorted()
        if (pads.isEmpty()) return null
        return (if (want.tv != null) "pin ${want.tv} " else "move ${Display.DEFAULT_DISPLAY} ") + pads.joinToString(" ")
    }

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
        app.getSystemService(InputManager::class.java)?.registerInputDeviceListener(object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = devicesChanged()
            override fun onInputDeviceRemoved(deviceId: Int) = devicesChanged()
            override fun onInputDeviceChanged(deviceId: Int) = PlayStationLight.sync(app)
            private fun devicesChanged() {
                PlayStationLight.sync(app)
                syncPads(app)
            }
        }, main)
        PlayStationLight.sync(app)
    }

    private fun connectedPads(): Set<String> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter { it.vendorId == SONY && !it.isVirtual && it.supportsSource(InputDevice.SOURCE_GAMEPAD) }
        .map { it.descriptor }.toSet()

    private fun syncPads(app: Context, tv: Int? = TvOutput.displayId(app)) {
        if (Build.VERSION.SDK_INT < 36) return
        val want = Pads(tv, connectedPads())
        onPhone = onPhone intersect want.connected
        if (want == padsApplied) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pinned = prefs.getStringSet(KEY_PADS, emptySet()).orEmpty().toSet()
        val command = padCommand(want, pinned)
        if (command == null) { padsApplied = want; return }
        if (!WirelessAdbFix.hasSavedPairing(app)) return
        padsApplied = want
        if (tv != null) prefs.edit().putStringSet(KEY_PADS, pinned + want.connected).apply()
        else onPhone = want.connected intersect pinned
        TvMouse.worker.execute {
            val result = runCatching { TvMouse.assoc(app, command).trim() }
            TvOutput.log(app, "ps pad: $command: ${result.getOrElse { "failed, ${it.message ?: it.javaClass.simpleName}" }}")
            main.post { padsDone(app, want, result.isSuccess) }
        }
    }

    private fun padsDone(app: Context, want: Pads, ok: Boolean) {
        if (want != padsApplied) return
        if (!ok) {
            padsApplied = null
            if (padRetries++ < RETRIES) main.postDelayed({ syncPads(app) }, RETRY_MS)
            return
        }
        padRetries = 0
        if (want.tv == null) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PADS).apply()
        } else padsLeftPhone()
    }

    /** Pins the pad to the TV while docked with the bridge on, and unpins it otherwise. Cheap to call often. */
    fun sync(context: Context) {
        val app = context.applicationContext
        ScufBridge.load(app)
        val display = TvOutput.displayId(app)
        syncPads(app, display)
        // A session reads the pad through its window on the phone; a pad pinned to the TV would bypass it.
        val tv = display.takeIf { ScufBridge.enabled && !TvSession.holds }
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
