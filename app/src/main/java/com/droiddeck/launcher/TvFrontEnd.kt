package com.droiddeck.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.SystemClock
import android.view.Display
import com.droiddeck.launcher.core.AppUiPrefs
import com.droiddeck.launcher.session.SessionState
import com.droiddeck.launcher.stores.download.StoreDownloadService
import com.droiddeck.launcher.ui.DualScreenPanel

/**
 * The front end's side of TV output: following a TV that connects, and what to do with the phone's panel when
 * something covers the front end on the TV. Main thread only.
 */
internal class TvFrontEnd(
    private val activity: Activity,
    private val ui: Handler,
    private val started: () -> Boolean,
    private val landOn: (String) -> Unit,
) {
    private val budget = ReclaimBudget()
    private var sessionStartedAt = 0L

    private fun display(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30) activity.display?.displayId ?: Display.DEFAULT_DISPLAY else Display.DEFAULT_DISPLAY

    /** Docked, the front end is on the TV and its dual-screen panel on the phone. */
    val panelOnPhone: Boolean get() = TvOutput.panelOnPhone(activity, display())

    /** A TV connected while docked: go to it, landing where Home lands, or say in the log why not. */
    fun follow(added: Int) {
        if (activity.isFinishing || activity.isDestroyed) return
        val own = display()
        val tv = TvOutput.displayId(activity)
        when {
            tv == null -> TvOutput.log(activity, "display $added added, but there is no TV to use (Game Space mirror, glasses, or more than one external display)")
            own == tv -> TvOutput.log(activity, "display $added added; the front end is already on TV $tv")
            SessionState.running -> TvOutput.log(activity, "display $added added during a session; the front end stays on display $own until Home")
            else -> {
                TvOutput.log(activity, "TV $tv connected: moving the front end there from display $own (started=${started()})")
                val intent = Intent(activity, FrontEndActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                homePage()?.let { intent.putExtra(StoreDownloadService.EXTRA_NAV, it) }
                runCatching { HomeApp.showFrontEnd(activity, intent, ActivityOptions.makeBasic().setLaunchDisplayId(tv).toBundle()) }
                    .onFailure { TvOutput.log(activity, "could not move the front end to TV $tv: $it") }
            }
        }
    }

    /** The front end is about to start a session on the phone's screen. */
    fun sessionStarting() {
        TvOutput.log(activity, "front end on the TV: starting the session on the phone screen")
        sessionStartedAt = SystemClock.uptimeMillis()
        TvLanding.cancel()
    }

    fun onStart() {
        ui.removeCallbacks(reclaim)
        ui.removeCallbacks(giveUp)
    }

    /** The front end stopped. True when the phone's panel is to close now. */
    fun onStop(): Boolean {
        val now = SystemClock.uptimeMillis()
        val session = sessionCovers(sessionStartedAt, now)
        val what = covered(
            leaving = activity.isFinishing || activity.isChangingConfigurations,
            panelOnPhone = panelOnPhone,
            panelFocused = DualScreenPanel.focusTask(true) == activity.taskId && !DualScreenPanel.openedAppWithin(APP_OPENS_MS, now),
            sessionCovers = session,
        ) { budget.take(now) }
        when (what) {
            Covered.RECLAIM -> {
                TvOutput.log(activity, "front end covered on the TV; bringing it back in $RECLAIM_MS ms")
                ui.postDelayed(reclaim, RECLAIM_MS)
                ui.postDelayed(giveUp, GIVE_UP_MS)
            }
            Covered.KEEP_PANEL -> TvOutput.log(activity, "an app covers the front end on the TV; the phone keeps its panel")
            Covered.CLOSE_PANEL -> if (session) TvOutput.log(activity, "a session covers the front end on the TV; the phone panel closes for its controls")
        }
        return what == Covered.CLOSE_PANEL
    }

    private fun gone() = started() || activity.isFinishing || activity.isDestroyed

    private val reclaim = Runnable {
        if (gone() || sessionCovers(sessionStartedAt, SystemClock.uptimeMillis())) return@Runnable
        TvOutput.log(activity, "front end hidden on the TV; bringing it back")
        // What covered it was a Home press, so land where Home lands.
        homePage()?.let(landOn)
        runCatching { (activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).moveTaskToFront(activity.taskId, 0) }
    }

    private val giveUp = Runnable {
        if (gone()) return@Runnable
        android.util.Log.i("TvOutput", "front end still hidden on the TV; closing the phone panel")
        DualScreenPanel.hide(activity.taskId)
    }

    private fun homePage(): String? = AppUiPrefs.homePage(activity).takeIf { it != AppUiPrefs.HOME_PAGE_STEAM }

    enum class Covered { RECLAIM, KEEP_PANEL, CLOSE_PANEL }

    /** At most [MAX] reclaims in [WINDOW_MS]: a secondary home that keeps coming back is left alone. */
    class ReclaimBudget {
        private var windowStart = 0L
        private var taken = 0

        fun take(now: Long): Boolean {
            if (now - windowStart > WINDOW_MS) {
                windowStart = now
                taken = 0
            }
            return ++taken <= MAX
        }

        companion object {
            const val WINDOW_MS = 15_000L
            const val MAX = 3
        }
    }

    companion object {
        private const val RECLAIM_MS = 350L
        private const val GIVE_UP_MS = 2_500L
        private const val APP_OPENS_MS = 3_000L
        const val SESSION_COVERS_MS = 15_000L

        /**
         * A session the front end just started is what covers it, not Android's secondary home: it owns the phone now,
         * so no reclaim and no panel.
         */
        fun sessionCovers(startedAt: Long, now: Long): Boolean = startedAt > 0 && now - startedAt < SESSION_COVERS_MS

        /**
         * What a stopped front end does. On the TV, Home puts Android's own secondary home over it while the phone's
         * panel still has the focus: it comes back, within [budget]. An Android app it opened on the TV takes the
         * focus instead: the panel stays, or the phone would fall to recents.
         */
        fun covered(leaving: Boolean, panelOnPhone: Boolean, panelFocused: Boolean, sessionCovers: Boolean, budget: () -> Boolean): Covered = when {
            leaving || !panelOnPhone || sessionCovers -> Covered.CLOSE_PANEL
            !panelFocused -> Covered.KEEP_PANEL
            budget() -> Covered.RECLAIM
            else -> Covered.CLOSE_PANEL
        }
    }
}
