package com.droiddeck.launcher.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.FrontEndActivity
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.TvOutput
import com.droiddeck.launcher.agent.AgentGuest
import com.droiddeck.launcher.core.AppUiPrefs
import com.droiddeck.launcher.core.WirelessAdbFix
import org.json.JSONObject

/** Spike: what the phone companion's Quit button stops while docked to a TV. */
internal object CompanionQuit {
    /** [game] is false for an app neither Android nor Game Space counts as a game: the phone shows the default panel for it. */
    class Target(val packageName: String, val label: String, val game: Boolean = true)

    /** The Android app or emulator the front end last opened on the TV, until the front end is back in front. */
    var app by mutableStateOf<Target?>(null)
        private set
    /** The last such app once the front end is back in front of it: it can still be running. */
    var behind by mutableStateOf<Target?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    /** Android's own Steam app hosts nothing DroidDeck launches; stopping it would only sign the owner out of its chat. */
    private val NEVER = setOf("com.valvesoftware.android.steam.community")
    private const val STEAM_CLIENT_APP = 769L
    private val main = Handler(Looper.getMainLooper())

    fun launched(context: Context, packageName: String, label: String, game: Boolean = true) {
        if (!TvOutput.docked(context) || packageName == context.packageName || packageName in NEVER || !PACKAGE.matches(packageName)) return
        app = Target(packageName, label, game)
        behind = null
        if (game) com.droiddeck.launcher.core.RedmagicPerformance.followGameOnTv(context, packageName)
        TvOutput.log(context, "companion: Quit offered for $packageName")
    }

    fun clear() {
        app = null
        behind = null
    }

    fun canStopFully(context: Context): Boolean = WirelessAdbFix.hasSavedPairing(context)

    /** The front end is in front again. The app may still run behind it, so Quit stays offered unless it is seen to be gone. */
    fun returned(context: Context) {
        val left = app ?: return
        app = null
        behind = left
        val appContext = context.applicationContext
        if (busy || !canStopFully(appContext)) return
        Thread({
            val processes = runCatching { WirelessAdbFix.shell(appContext, LIST_PROCESSES) }.getOrNull() ?: return@Thread
            if (processes.isBlank() || leftovers(processes, left.packageName).isNotEmpty()) return@Thread
            main.post { if (behind === left) behind = null }
        }, "companion-quit-check").start()
    }

    /** The processes of [packageName] in a list of process names, its `:named` ones included. */
    internal fun leftovers(processes: String, packageName: String): List<String> =
        processes.lines().map(String::trim).filter { it == packageName || it.startsWith("$packageName:") }

    /**
     * With the Wireless debugging pairing the app is force-stopped, then the front end comes back on the TV.
     * Without it, or when Wireless debugging does not answer, Android only lets DroidDeck kill a background
     * process, so the front end comes back first.
     */
    fun quitApp(context: Context, target: Target) {
        if (busy) return
        busy = true
        val appContext = context.applicationContext
        val covered = app === target
        Thread({
            val paired = canStopFully(appContext)
            val stop = if (paired) runCatching {
                WirelessAdbFix.shell(appContext, "am force-stop ${target.packageName} && (${removeCards(target.packageName)}; true) && sleep 1 && ($LIST_PROCESSES)")
            } else null
            val processes = stop?.getOrNull()
            if (processes != null) {
                val left = leftovers(processes, target.packageName)
                main.post {
                    busy = false
                    if (left.isEmpty()) forget(target)
                    TvOutput.log(appContext, "companion: force-stopped ${target.packageName}, " + when {
                        processes.isBlank() -> "result not checked"
                        left.isEmpty() -> "no process left"
                        else -> "still running: ${left.joinToString()}"
                    })
                    if (covered) showFrontEnd(appContext)
                    if (left.isNotEmpty()) toast(appContext, appContext.getString(R.string.companion_quit_still_running, target.label))
                }
                return@Thread
            }
            stop?.exceptionOrNull()?.let { TvOutput.log(appContext, "companion: could not force-stop ${target.packageName}: $it") }
            if (covered) {
                main.post { showFrontEnd(appContext) }
                Thread.sleep(BACKGROUND_WAIT_MS)
            }
            val closed = runCatching {
                checkNotNull(appContext.getSystemService(ActivityManager::class.java)).killBackgroundProcesses(target.packageName)
            }
            main.post {
                busy = false
                closed.onSuccess {
                    TvOutput.log(appContext, "companion: asked Android to close ${target.packageName} in the background")
                    val message = if (paired) R.string.companion_quit_unreachable else R.string.companion_quit_background_done
                    toast(appContext, appContext.getString(message, target.label))
                }.onFailure { error ->
                    TvOutput.log(appContext, "companion: could not stop ${target.packageName}: $error")
                    toast(appContext, appContext.getString(R.string.companion_quit_failed, target.label, error.message ?: error.toString()))
                }
            }
        }, "companion-quit").start()
    }

    /**
     * Android keeps a force-stopped app's tasks in Recents, so the app looks open there. This removes each task whose
     * affinity or intent is the package. [launched] only takes names that look like packages, so they are safe in a shell.
     */
    internal fun removeCards(packageName: String): String {
        val p = packageName.replace(".", "\\.")
        return "for t in \$(dumpsys activity recents | grep -E 'Recent #.*(A=[0-9]+:$p[} ]|I=$p/)' | " +
            "sed -n 's/.*{[0-9a-f]* #\\([0-9]*\\) .*/\\1/p'); do am stack remove \$t; done"
    }

    private fun forget(target: Target) {
        if (app === target) app = null
        if (behind === target) behind = null
    }

    private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    /** The running Steam game, through the client and then signals: the same request `droiddeckctl quit` sends. */
    fun quitGame(context: Context) {
        if (busy) return
        busy = true
        val appContext = context.applicationContext
        Thread({
            val result = runCatching {
                val focused = AgentGuest.focus(appContext)?.optLong("focusedApp")?.takeIf { it > 0 && it != STEAM_CLIENT_APP }
                    ?: error(appContext.getString(R.string.companion_quit_no_game))
                val answer = AgentGuest.call(appContext, JSONObject().put("kind", "quit").put("appId", focused).put("timeout", 15), 60_000)
                check(answer.optBoolean("ok", true)) { answer.optJSONObject("error")?.optString("message").orEmpty() }
                focused
            }
            main.post {
                busy = false
                result.onSuccess { TvOutput.log(appContext, "companion: quit Steam app $it") }
                    .onFailure { error ->
                        TvOutput.log(appContext, "companion: could not quit the game: $error")
                        Toast.makeText(appContext, error.message ?: error.toString(), Toast.LENGTH_LONG).show()
                    }
            }
        }, "companion-quit-game").start()
    }

    internal fun showFrontEnd(context: Context) {
        val intent = Intent(context, FrontEndActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val page = AppUiPrefs.homePage(context)
        if (page != AppUiPrefs.HOME_PAGE_STEAM) intent.putExtra(com.droiddeck.launcher.stores.download.StoreDownloadService.EXTRA_NAV, page)
        runCatching { HomeApp.showFrontEnd(context, intent, TvOutput.options(context)) }
            .onFailure { TvOutput.log(context, "companion: could not bring the front end back: $it") }
    }

    private const val BACKGROUND_WAIT_MS = 1500L
    private const val LIST_PROCESSES = "ps -A -o NAME || true"
}
