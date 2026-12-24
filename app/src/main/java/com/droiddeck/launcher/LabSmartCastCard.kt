package com.droiddeck.launcher

import android.content.Context
import com.droiddeck.launcher.core.WirelessAdbFix

/**
 * REDMAGIC's Smart Cast asks about privacy mode each time the TV connects, whatever its settings say, and the task
 * of that prompt stays in Recents after it is answered. Once the prompt has closed, its task is removed.
 */
internal object LabSmartCastCard {
    private const val PACKAGE = "cn.nubia.touping"
    private const val PROMPT = "PrivateModeActivity"
    private const val POLL_MS = 3_000L
    private const val WINDOW_MS = 120_000L

    @Volatile private var watching = false

    internal fun checkCommand(): String {
        val p = PACKAGE.replace(".", "\\.")
        return "dumpsys activity recents | grep -cE 'Recent #.*(A=[0-9]+:$p[} ]|I=$p/)'; " +
            "dumpsys activity activities | grep -cE 'ResumedActivity.*$p/\\.$PROMPT'; true"
    }

    /** The counts from [checkCommand]: Smart Cast tasks in Recents, and whether its prompt is in front. */
    internal fun parse(output: String): Pair<Int, Boolean>? {
        val counts = output.lines().mapNotNull { it.trim().toIntOrNull() }
        if (counts.size < 2) return null
        return counts[0] to (counts[1] > 0)
    }

    fun tvConnected(context: Context) {
        val app = context.applicationContext
        if (watching || !WirelessAdbFix.hasSavedPairing(app)) return
        watching = true
        Thread({
            try {
                val end = System.currentTimeMillis() + WINDOW_MS
                while (System.currentTimeMillis() < end) {
                    Thread.sleep(POLL_MS)
                    val (tasks, showing) = runCatching { parse(WirelessAdbFix.shell(app, checkCommand())) }.getOrNull() ?: continue
                    if (tasks == 0 || showing) continue
                    runCatching { WirelessAdbFix.shell(app, com.droiddeck.launcher.ui.CompanionQuit.removeCards(PACKAGE)) }
                        .onSuccess { TvOutput.log(app, "Smart Cast's privacy prompt closed: its Recents card removed") }
                        .onFailure { TvOutput.log(app, "Smart Cast's Recents card not removed: $it") }
                    return@Thread
                }
            } finally {
                watching = false
            }
        }, "lab-smartcast-card").start()
    }
}
