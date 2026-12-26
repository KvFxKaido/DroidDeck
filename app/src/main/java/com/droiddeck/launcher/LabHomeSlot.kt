package com.droiddeck.launcher

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.droiddeck.launcher.core.WirelessAdbFix

/**
 * REDMAGIC's launcher takes the home task at boot and keeps it although DroidDeck is the home app, so closing an app
 * lands there. Stopping it clears that task, and it comes back only for Recents.
 */
internal object LabHomeSlot {
    private const val TAG = "LabHomeSlot"
    private const val PACKAGE = "com.zte.mifavor.launcher"
    private const val RECHECK_MS = 60_000L
    private const val RETRY_MS = 15_000L
    private const val TRIES = 20
    private const val CLEARED = "cleared"

    /** Its home on another display is listed by A= and has to stay: Android starts that one again at once. */
    internal const val STALE = "type=home I=com\\.zte\\.mifavor\\.launcher/[A-Za-z0-9_.]*QuickstepLauncher"

    @Volatile private var checking = false
    private var lastCheck: Long? = null

    /** Call on the main thread. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (checking || lastCheck?.let { now - it < RECHECK_MS } == true) return
        lastCheck = now
        if (!applies(app)) return
        checking = true
        Thread({
            try {
                if (!WirelessAdbFix.savedPairingIsLocal(app)) return@Thread
                // After a boot, Wi-Fi and Wireless debugging can come up later than the front end.
                for (attempt in 1..TRIES) {
                    if (!applies(app)) return@Thread
                    val output = runCatching { WirelessAdbFix.shell(app, command()) }
                        .onFailure { Log.w(TAG, "try $attempt: $it") }.getOrNull()
                    if (output != null) {
                        if (CLEARED in output) TvOutput.log(app, "home: REDMAGIC's launcher held the home task and was stopped")
                        return@Thread
                    }
                    Thread.sleep(RETRY_MS)
                }
            } finally {
                checking = false
            }
        }, "lab-home-slot").apply { isDaemon = true }.start()
    }

    internal fun command() =
        "if [ \"\$(dumpsys activity activities | grep -cE '$STALE')\" -gt 0 ]; then am force-stop $PACKAGE && echo $CLEARED; fi; true"

    private fun applies(app: Context): Boolean =
        runCatching { app.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess && HomeApp.isDefault(app) &&
            TvOutput.displayId(app) == null && WirelessAdbFix.hasSavedPairing(app)
}
