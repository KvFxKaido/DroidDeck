package com.droiddeck.launcher.agent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.session.OrphanReaper

/**
 * Claude Code's Remote Control (`claude remote-control`) kept running in the Linux userland, so the Claude app or
 * claude.ai/code on another device can always reach this handheld. It runs apart from any chat, starts again when
 * DroidDeck comes back (after a Lab build, a crash or an update) and holds [AgentHostService] so the app stays alive.
 */
object AgentRemoteControl {
    private const val TAG = "AgentRemoteControl"
    private const val KEY_ON = "remote_control_on"
    private const val KEY_NAME = "remote_control_name"
    const val DEFAULT_NAME = "droiddeck"
    // Claude Code only offers Remote Control in a folder whose workspace trust was accepted in its own dialog.
    private const val WORKDIR = "/"
    private val main = Handler(Looper.getMainLooper())

    enum class State { OFF, STARTING, CONNECTED, RETRYING, FAILED }

    var state by mutableStateOf(State.OFF)
        private set
    var detail by mutableStateOf<String?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set
    private var loaded = false

    @Volatile private var process: Process? = null
    @Volatile private var pid = 0
    private var generation = 0
    private var failures = 0

    val running: Boolean get() = enabled && state != State.OFF && state != State.FAILED

    fun name(context: Context): String = AgentHost.prefs(context).getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        enabled = AgentHost.prefs(context).getBoolean(KEY_ON, false)
    }

    fun set(context: Context, on: Boolean) {
        val app = context.applicationContext
        load(app)
        AgentHost.prefs(app).edit().putBoolean(KEY_ON, on).apply()
        enabled = on
        failures = 0
        if (on) start(app) else stop(app)
    }

    /** Starts it if it is switched on and not running; called whenever the front end comes back. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        load(app)
        if (enabled && process == null && state != State.FAILED && state != State.RETRYING) start(app)
    }

    private fun start(app: Context) {
        if (process != null) return
        val gen = ++generation
        state = State.STARTING
        detail = null
        AgentHostService.remoteChanged(app)
        // Remote Control asks its questions on a terminal; script gives it one.
        val command = listOf("script", "-qfec", "${ClaudeCode.binary} remote-control --name ${name(app)}", "/dev/null")
        Thread({
            val child = try {
                AgentHost.guest(app, command, WORKDIR).start()
            } catch (e: Exception) {
                Log.w(TAG, "could not start", e)
                main.post { if (gen == generation) ended(app, gen, e.message ?: "could not start") }
                return@Thread
            }
            process = child
            pid = AgentProcesses.pidOf(child)
            OrphanReaper.keep(pid)
            var last: String? = null
            runCatching {
                child.inputStream.bufferedReader().forEachLine { raw ->
                    for (line in clean(raw)) {
                        last = line
                        val update = read(line) ?: continue
                        main.post {
                            if (gen != generation) return@post
                            state = update.first
                            detail = update.second
                            if (update.first == State.CONNECTED) failures = 0
                            AgentHostService.remoteChanged(app)
                        }
                    }
                }
            }
            runCatching { child.waitFor() }
            main.post { if (gen == generation) ended(app, gen, last) }
        }, "remote-control").start()
    }

    private fun ended(app: Context, gen: Int, last: String?) {
        if (gen != generation) return
        process = null
        pid = 0
        if (!enabled) { state = State.OFF; AgentHostService.remoteChanged(app); return }
        // Sign-in, trust and the opt-in need the user; retrying cannot fix them.
        if (state == State.FAILED || last != null && fatal(last)) {
            state = State.FAILED
            detail = last
            AgentHostService.remoteChanged(app)
            return
        }
        failures++
        state = State.RETRYING
        detail = last
        AgentHostService.remoteChanged(app)
        val delay = (30_000L shl (failures - 1).coerceAtMost(4)).coerceAtMost(600_000L)
        main.postDelayed({ if (gen == generation && enabled) { state = State.OFF; start(app) } }, delay)
    }

    private fun stop(app: Context) {
        generation++
        val p = pid
        process = null
        pid = 0
        if (p > 0) Thread({ AgentProcesses.killTree(p) }, "remote-control-stop").start()
        state = State.OFF
        detail = null
        AgentHostService.remoteChanged(app)
    }

    /** What a line of Remote Control's output says about its state, or null when it says nothing new. */
    internal fun read(line: String): Pair<State, String?>? = when {
        line.contains("Reconnecting") || line.contains("Disconnected") -> State.STARTING to line
        line.contains("Connected") -> State.CONNECTED to null
        line.startsWith("Error:") || line.contains("did not start") || line.contains("Couldn't") -> State.FAILED to line
        else -> null
    }

    internal fun fatal(line: String) =
        listOf("not trusted", "must be logged in", "did not start", "only available with").any { line.contains(it, ignoreCase = true) }

    /** The terminal UI's output as plain lines: escape codes removed, carriage-return redraws split. */
    internal fun clean(raw: String): List<String> =
        raw.replace(Regex("\u001B\\][^\u0007]*\u0007"), "")
            .replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")
            .split('\r').map { it.trim().trimStart('·', '✔', '︎', ' ') .trim() }.filter { it.isNotEmpty() }
}
