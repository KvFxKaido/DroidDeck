package com.droiddeck.launcher.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.R
import com.droiddeck.launcher.agent.AgentHost
import com.droiddeck.launcher.core.RedmagicPerformance
import com.droiddeck.launcher.core.WirelessAdbFix
import java.util.concurrent.Executors

/** Lets RedMagic's red switch show and hide the agent pet instead of opening Game Space. */
internal object RedSwitch {
    /** RedMagic keeps the switch's position here, also while its own action is off. */
    internal const val POSITION = "zte_keypad_slide_on_or_off"
    /** What RedMagic does when the switch moves: 0 is nothing, and no value is Game Space. */
    internal const val ACTION = "fourth_physical_key_function_value"
    private const val KEY = "pet_red_switch"
    private const val BEFORE = "pet_red_switch_before"
    private const val SEEN = "pet_red_switch_seen"

    var on by mutableStateOf(false)
        private set
    internal var shell: (Context, String) -> String = WirelessAdbFix::shell
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "red-switch").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private var watch: ContentObserver? = null

    fun available(context: Context): Boolean = RedmagicPerformance.supported(context) && position(context) != null

    private fun position(context: Context): Boolean? =
        runCatching { Settings.Global.getString(context.contentResolver, POSITION) }.getOrNull()?.let { it == "1" }

    fun load(context: Context) {
        val app = context.applicationContext
        on = AgentHost.prefs(app).getBoolean(KEY, false)
        if (on) start(app)
    }

    private fun start(app: Context) {
        if (watch != null) return
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = follow(app)
        }
        runCatching { app.contentResolver.registerContentObserver(Settings.Global.getUriFor(POSITION), false, observer) }
            .onSuccess { watch = observer }
            .onFailure { Log.w("RedSwitch", "the switch is not watched", it) }
        follow(app)
    }

    private fun stop(app: Context) {
        watch?.let { app.contentResolver.unregisterContentObserver(it) }
        watch = null
    }

    /** Only a move of the switch counts, so a pet closed or opened by hand stays that way until the next one. */
    internal fun follow(app: Context) {
        if (!on) return
        val now = position(app) ?: return
        val prefs = AgentHost.prefs(app)
        if (prefs.contains(SEEN) && prefs.getBoolean(SEEN, false) == now) return
        prefs.edit().putBoolean(SEEN, now).apply()
        if (AgentPet.enabled != now) AgentPet.set(app, now)
    }

    /** Takes the switch from RedMagic, or hands it back with the action it had. */
    internal fun claim(app: Context, take: Boolean) {
        val prefs = AgentHost.prefs(app)
        if (take) {
            if (!prefs.contains(BEFORE)) prefs.edit().putString(BEFORE, shell(app, "settings get system $ACTION").trim()).commit()
            shell(app, "settings put system $ACTION 0")
        } else {
            val before = prefs.getString(BEFORE, null)?.toIntOrNull()
            shell(app, if (before == null) "settings delete system $ACTION" else "settings put system $ACTION $before")
            prefs.edit().remove(BEFORE).commit()
        }
    }

    fun set(context: Context, take: Boolean) {
        val app = context.applicationContext
        worker.execute {
            val done = runCatching { claim(app, take) }.onFailure { Log.w("RedSwitch", "the switch's action was not changed", it) }.isSuccess
            main.post {
                if (!done) {
                    Toast.makeText(app, R.string.red_switch_failed, Toast.LENGTH_LONG).show()
                    return@post
                }
                on = take
                AgentHost.prefs(app).edit().putBoolean(KEY, take).remove(SEEN).apply()
                if (take) start(app) else stop(app)
            }
        }
    }
}
