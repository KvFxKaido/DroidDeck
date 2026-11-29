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

/** Spike: keeps the front end on a docked TV. Turned on with `droiddeckctl prefs set app-ui spike-tv-output true --type bool`. */
object TvOutput {
    private const val TAG = "TvOutput"
    private const val PREFS = "app-ui"
    private const val KEY = "spike-tv-output"

    /** REDMAGIC's Game Space mirror; while it exists Game Space owns the TV and the two would fight. */
    private const val GAME_SPACE_MIRROR = "NubiaAppMirrorDisplay"

    /** Spike: a swapped session keeps its picture on the second screen while another app covers it. `app-ui` / `spike-keep-on-tv`. */
    fun keepOnTv(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("spike-keep-on-tv", false)

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** The spike is on and a TV it would use is connected (not while Game Space mirrors). */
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

    /** Bumped when the TV mode choice changes, so composables reading it redraw and windows on the TV re-pick their mode. */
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

    /** Whether [displayId] is the TV this spike would use. */
    fun isTv(context: Context, displayId: Int): Boolean = docked(context) && panelOnPhone(context, displayId)

    fun options(context: Context): Bundle? =
        displayId(context)?.let { ActivityOptions.makeBasic().setLaunchDisplayId(it).toBundle() }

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
