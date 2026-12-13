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
        TvOutput.log(context, "companion: Quit offered for $packageName")
    }

    fun clear() {
        app = null
    }

    fun canStopFully(context: Context): Boolean = WirelessAdbFix.hasSavedPairing(context)

    /**
     * With the Wireless debugging pairing the app is force-stopped, then the front end comes back on the TV.
     * Without it Android only lets DroidDeck kill a background process, so the front end comes back first.
     */
    fun quitApp(context: Context, target: Target) {
        if (busy) return
        busy = true
        val appContext = context.applicationContext
        val fully = canStopFully(appContext)
        if (!fully) showFrontEnd(appContext)
        Thread({
            val result = runCatching {
                if (fully) {
                    WirelessAdbFix.shell(appContext, "am force-stop ${target.packageName}")
                } else {
                    Thread.sleep(BACKGROUND_WAIT_MS)
                    appContext.getSystemService(ActivityManager::class.java)?.killBackgroundProcesses(target.packageName)
                }
            }
            main.post {
                busy = false
                result.onSuccess {
                    if (app === target) app = null
                    TvOutput.log(appContext, "companion: ${if (fully) "force-stopped" else "closed in the background"} ${target.packageName}")
                    if (fully) showFrontEnd(appContext)
                    else Toast.makeText(appContext, appContext.getString(R.string.companion_quit_background_done, target.label), Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    TvOutput.log(appContext, "companion: could not stop ${target.packageName}: $error")
                    Toast.makeText(appContext, appContext.getString(R.string.companion_quit_failed, target.label, error.message ?: error.toString()), Toast.LENGTH_LONG).show()
                }
            }
        }, "companion-quit").start()
    }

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

    private fun showFrontEnd(context: Context) {
        val intent = Intent(context, FrontEndActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val page = AppUiPrefs.homePage(context)
        if (page != AppUiPrefs.HOME_PAGE_STEAM) intent.putExtra(com.droiddeck.launcher.stores.download.StoreDownloadService.EXTRA_NAV, page)
        runCatching { HomeApp.showFrontEnd(context, intent, TvOutput.options(context)) }
            .onFailure { TvOutput.log(context, "companion: could not bring the front end back: $it") }
    }

    private const val BACKGROUND_WAIT_MS = 1500L
}
