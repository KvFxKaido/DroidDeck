package com.droiddeck.launcher

import android.app.ActivityOptions
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.glasses.Glasses
import com.droiddeck.launcher.ui.CompanionQuit
import com.droiddeck.launcher.ui.DualScreenPanel

/**
 * "Docked to a TV" (Settings › Launcher): with a TV connected the front end goes to it, the phone becomes its second
 * screen, and a swapped session keeps its picture on the TV while a phone app covers the session.
 */
object TvOutput {
    private const val TAG = "TvOutput"
    private const val PREFS = "app-ui"
    private const val KEY = "docked-tv"
    private val SPIKE_KEYS = listOf("spike-tv-output", "spike-keep-on-tv")
    private const val DESKTOP_MODE = "force_desktop_mode_on_external_displays"

    /** REDMAGIC's Game Space mirror; while it exists Game Space owns the TV and the two would fight. */
    private const val GAME_SPACE_MIRROR = "NubiaAppMirrorDisplay"

    /** The setting, for the settings row to redraw from; null until first read. */
    var setting by androidx.compose.runtime.mutableStateOf<Boolean?>(null)
        private set

    /** A swapped session keeps its picture on the TV while another app covers it. Part of the one setting now. */
    fun keepOnTv(context: Context): Boolean = enabled(context)

    fun enabled(context: Context): Boolean {
        setting?.let { return it }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // The spike's two adb-set switches carry over, so an owner who had them on stays docked.
        val on = if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else SPIKE_KEYS.any { prefs.getBoolean(it, false) }
        setting = on
        return on
    }

    /**
     * Also sets Android's desktop mode for external displays over the Wireless debugging pairing: without it the mouse
     * pointer stays on the phone. Android applies it when the TV next connects. [done] gets null or why it failed,
     * on a background thread.
     */
    fun setEnabled(context: Context, on: Boolean, done: (String?) -> Unit = {}) {
        val app = context.applicationContext
        val editor = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on)
        SPIKE_KEYS.forEach { editor.remove(it) }
        editor.apply()
        setting = on
        log(app, "Docked to a TV: ${if (on) "on" else "off"}")
        if (!on) TvMouse.clear(app)
        TvPad.sync(app)
        modeListeners.toList().forEach { it() }
        Thread({
            val failure = runCatching {
                com.droiddeck.launcher.core.WirelessAdbFix.shell(app, if (on) "settings put global $DESKTOP_MODE 1" else "settings delete global $DESKTOP_MODE")
            }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            log(app, "desktop mode for external displays ${if (on) "on" else "off"}: ${failure ?: "done"}")
            done(failure)
        }, "docked-tv").start()
    }

    /** The setting is on and a TV it would use is connected (not while Game Space mirrors). */
    fun docked(context: Context): Boolean {
        if (!enabled(context)) return false
        val manager = context.getSystemService(DisplayManager::class.java) ?: return false
        return select(manager.displays.map { Candidate(it.displayId, it.name.orEmpty(), it.flags) }) != null
    }

    fun displayId(context: Context): Int? {
        if (!enabled(context)) return null
        val manager = context.getSystemService(DisplayManager::class.java) ?: return null
        val all = manager.displays.toList()
        val id = select(all.map { Candidate(it.displayId, it.name.orEmpty(), it.flags) })
        log(context, "displays=${all.joinToString { "${it.displayId}:${it.name}:0x${Integer.toHexString(it.flags)}" }} tv=$id")
        return id
    }

    /** This phone drops app info logs, so the picks also go to files/tv-output.log for the handheld to read. */
    fun log(context: Context, message: String) {
        Log.w(TAG, message)
        runCatching {
            val file = java.io.File(context.filesDir, "tv-output.log")
            if (file.length() > 64 * 1024) file.delete()
            file.appendText("${java.time.LocalDateTime.now()} $message\n")
        }
    }

    /** The front end is on the TV: its dual-screen panel goes on the phone's own screen. */
    fun panelOnPhone(context: Context, ownDisplayId: Int): Boolean {
        if (!enabled(context) || ownDisplayId == Display.DEFAULT_DISPLAY) return false
        val manager = context.getSystemService(DisplayManager::class.java) ?: return false
        return select(manager.displays.map { Candidate(it.displayId, it.name.orEmpty(), it.flags) }) == ownDisplayId
    }

    /** Bumped when the TV mode choice changes, so composables reading it redraw. [watchMode] also hears "Docked to a TV" change. */
    var modeVersion by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private val modeListeners = mutableSetOf<() -> Unit>()

    fun prefersRefresh(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("tv-mode", "resolution") == "refresh"

    fun setPrefersRefresh(context: Context, refresh: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("tv-mode", if (refresh) "refresh" else "resolution").apply()
        log(context, "TV mode choice: ${if (refresh) "refresh (1080p120)" else "resolution (4K60)"}")
        modeVersion++
        modeListeners.toList().forEach { it() }
    }

    fun watchMode(listener: () -> Unit) { modeListeners += listener }
    fun unwatchMode(listener: () -> Unit) { modeListeners -= listener }

    /** The TV's mode for the owner's choice: most pixels then highest refresh (4K60), or highest refresh then most pixels (1080p120). */
    fun preferredModeId(context: Context, display: Display): Int = pickMode(
        display.supportedModes.map { ModeChoice(it.modeId, it.physicalWidth * it.physicalHeight, it.refreshRate) }, prefersRefresh(context),
    )

    internal data class ModeChoice(val id: Int, val pixels: Int, val hz: Float)

    internal fun pickMode(modes: List<ModeChoice>, refresh: Boolean): Int {
        val order = if (refresh) compareBy<ModeChoice>({ Math.round(it.hz) }, { it.pixels }) else compareBy<ModeChoice>({ it.pixels }, { it.hz })
        return modes.maxWithOrNull(order)?.id ?: 0
    }

    @Volatile private var inputLoggedAt = 0L

    /**
     * Writes Android's focused display and mouse pointer display to the log, over the Wireless debugging pairing.
     * The pointer has been seen to stay on the phone after a TV replug; this shows where focus was when it did.
     */
    fun logInputState(context: Context, reason: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - inputLoggedAt < 5_000) return
        inputLoggedAt = now
        val app = context.applicationContext
        Thread({
            val state = runCatching {
                com.droiddeck.launcher.core.WirelessAdbFix.shell(app, "dumpsys input | grep -E 'FocusedDisplayId|Pointer Display ID|DefaultMouseDisplayId|TopFocusedDisplayId' | head -6")
                    .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; ")
            }.getOrElse { "unreadable: ${it.message ?: it.javaClass.simpleName}" }
            log(app, "input after $reason: $state")
        }, "docked-tv-input").start()
    }

    /** Whether [displayId] is the TV that "Docked to a TV" uses. */
    fun isTv(context: Context, displayId: Int): Boolean = docked(context) && panelOnPhone(context, displayId)

    fun options(context: Context): Bundle? =
        displayId(context)?.let { ActivityOptions.makeBasic().setLaunchDisplayId(it).toBundle() }

    /** The front end, for moving it when a TV connects. Weak, so a destroyed activity is not kept. */
    private var frontEnd = java.lang.ref.WeakReference<FrontEndActivity>(null)
    private var watching = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Until now only a Home press moved the front end to the TV, so a link that dropped and came back under a new
     * display id left it on the phone. This listener lives with the process, not with a started activity, and waits a
     * moment before acting so a flapping link is not chased.
     */
    fun attach(activity: FrontEndActivity) {
        frontEnd = java.lang.ref.WeakReference(activity)
        if (watching) return
        watching = true
        val app = activity.applicationContext
        val settled = SettledDisplay(main, SETTLE_MS) { displayId ->
            LabSmartCastCard.tvConnected(app)
            val target = frontEnd.get()
            if (target == null || target.isDestroyed) log(app, "display $displayId added, but no front end is alive to move; Home will put it on the TV")
            else TvPad.beforeLeavingPhone { if (!target.isDestroyed) target.followTv(displayId) }
        }
        app.getSystemService(DisplayManager::class.java)?.registerDisplayListener(object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                if (!enabled(app)) return
                log(app, "display $displayId added")
                settled.added(displayId)
            }
            override fun onDisplayRemoved(displayId: Int) {
                if (!enabled(app)) return
                log(app, "display $displayId removed")
                // The front end's own listener stops while an app covers it; Android disables a mouse pinned to a gone display.
                if (!docked(app)) {
                    TvMouse.clear(app)
                    CompanionQuit.clear()
                    com.droiddeck.launcher.input.StickPointer.off(app)
                    DualScreenPanel.hidePhonePanel()
                }
            }
            override fun onDisplayChanged(displayId: Int) = Unit
        }, main)
    }

    fun detach(activity: FrontEndActivity) {
        if (frontEnd.get() === activity) frontEnd.clear()
    }

    private const val SETTLE_MS = 800L

    /**
     * Acts once for a run of added displays, [delayMs] after the last. A removal does not cancel it: the old id can go
     * after the new one came, and [act] looks for the TV again anyway.
     */
    internal class SettledDisplay(private val handler: android.os.Handler, private val delayMs: Long, act: (Int) -> Unit) {
        private var last = -1
        private val run = Runnable { act(last) }

        fun added(displayId: Int) {
            last = displayId
            handler.removeCallbacks(run)
            handler.postDelayed(run, delayMs)
        }
    }

    internal data class Candidate(val id: Int, val name: String, val flags: Int)

    internal fun select(displays: List<Candidate>): Int? {
        if (displays.any { it.name == GAME_SPACE_MIRROR }) return null
        return displays.singleOrNull { display ->
            display.id != Display.DEFAULT_DISPLAY &&
                display.flags and Display.FLAG_PRESENTATION != 0 &&
                display.flags and Display.FLAG_PRIVATE == 0 &&
                !Glasses.isGlassesDisplayName(display.name)
        }?.id
    }
}
