package com.droiddeck.launcher.agent

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Opens the Agent tab's own Claude Code chat in the Claude app: the CLI process turns on Remote Control for itself and
 * stays open between messages. Claude Code does not document the request, so an update may stop it working.
 */
object AgentChatLink {
    private const val KEY_ON = "chat_link_on"
    private const val KEY_BRIDGE = "chat_link_bridge_"
    internal const val REQUEST = "dd-link"
    private const val NAME = "DroidDeck chat"
    private const val ANSWER_MS = 30_000L
    private const val SETTLE_MS = 3_000L
    private const val MAX_RETRY_MS = 480_000L

    enum class State { OFF, WAITING, CONNECTING, CONNECTED, RETRYING }

    var state by mutableStateOf(State.OFF)
        private set
    var detail by mutableStateOf<String?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set
    /** The chat is, or is about to be, open in the Claude app, so DroidDeck has to stay alive. */
    val holding: Boolean get() = enabled && state != State.OFF && state != State.WAITING
    private var loaded = false
    private val main = Handler(Looper.getMainLooper())
    private var linked: AgentHost.Turn? = null
    private var linkedChat: String? = null
    private var failures = 0
    private var app: Context? = null
    private val check = Runnable { app?.let { ensure(it) } }
    private val unanswered = Runnable { app?.let { failed(it, "no answer from Claude Code") } }

    fun load(context: Context) {
        app = context.applicationContext
        if (loaded) return
        loaded = true
        enabled = AgentHost.prefs(context).getBoolean(KEY_ON, false)
    }

    fun set(context: Context, on: Boolean) {
        load(context)
        val app = context.applicationContext
        AgentHost.prefs(app).edit().putBoolean(KEY_ON, on).apply()
        enabled = on
        failures = 0
        detail = null
        main.removeCallbacks(check)
        main.removeCallbacks(unanswered)
        if (on) { ensure(app); return }
        linked?.let { write(it, request(false)) }
        linked = null
        state = State.OFF
        AgentHost.linkReleased()
        AgentHostService.linkChanged(app)
    }

    /** Links the open chat if it is not linked yet, starting its CLI process when none is running. */
    fun ensure(context: Context) {
        load(context)
        val app = context.applicationContext
        if (!enabled) return
        val session = AgentHost.linkable()
        when {
            session != null && session === linked -> return
            session != null -> link(app, session)
            AgentHost.state == AgentHost.State.WORKING -> change(app, State.CONNECTING)
            !AgentHost.openForLink(app) -> change(app, State.WAITING)
            else -> change(app, State.CONNECTING)
        }
    }

    /** The chat's process was started, ended or replaced; a process that follows at once is linked by its own start. */
    fun processChanged() {
        if (!enabled) return
        val app = app ?: return
        if (AgentHost.linkable() !== linked) linked = null
        main.removeCallbacks(check)
        if (AgentHost.linkable() != null) ensure(app) else main.postDelayed(check, SETTLE_MS)
    }

    /** The chat's process could not start or ended by itself. */
    internal fun ended(reason: String) {
        if (enabled) app?.let { failed(it, reason) }
    }

    private fun link(app: Context, session: AgentHost.Turn) {
        linked = session
        linkedChat = AgentHost.chat
        change(app, State.CONNECTING)
        main.removeCallbacks(unanswered)
        main.postDelayed(unanswered, ANSWER_MS)
        write(session, request(true, linkedChat?.let { AgentHost.prefs(app).getString(KEY_BRIDGE + it, null) }))
    }

    private fun write(to: AgentHost.Turn, line: String) = to.queueWrite { runCatching { to.write(listOf(line)) } }

    internal fun request(on: Boolean, reattach: String? = null): String = JSONObject()
        .put("type", "control_request").put("request_id", if (on) REQUEST else "$REQUEST-off")
        .put("request", JSONObject().put("subtype", "remote_control").put("enabled", on).apply {
            if (on) put("name", NAME)
            if (reattach != null) put("reattach_session_id", reattach)
        }).toString()

    internal sealed interface Reply {
        data class Linked(val bridge: String?) : Reply
        data class Failed(val reason: String) : Reply
        data class Bridge(val state: String, val reason: String?) : Reply
    }

    /** What a line of the CLI's output says about the link, or null when it is about something else. */
    internal fun parse(line: String): Reply? {
        if ("\"bridge_state\"" !in line && "\"$REQUEST\"" !in line) return null
        val o = runCatching { JSONObject(line) }.getOrNull() ?: return null
        if (o.optString("type") == "system" && o.optString("subtype") == "bridge_state")
            return Reply.Bridge(o.optString("state"), o.optString("detail").ifEmpty { o.optString("reason") }.ifEmpty { null })
        if (o.optString("type") != "control_response") return null
        val response = o.optJSONObject("response")?.takeIf { it.optString("request_id") == REQUEST } ?: return null
        if (response.optString("subtype") != "success") return Reply.Failed(response.optString("error").ifEmpty { "refused" })
        return Reply.Linked(response.optJSONObject("response")?.optString("bridge_session_id")?.ifEmpty { null })
    }

    /** The user's message typed in the Claude app. The CLI echoes the ones DroidDeck sends it too, but without an origin. */
    internal fun asked(line: String): AgentEvent? {
        if ("\"isReplay\"" !in line) return null
        val o = runCatching { JSONObject(line) }.getOrNull()?.takeIf { it.optString("type") == "user" && it.optBoolean("isReplay") } ?: return null
        if (o.optJSONObject("origin")?.optString("kind") != "human") return null
        val content = o.optJSONObject("message")?.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> (0 until content.length()).mapNotNull { i ->
                content.optJSONObject(i)?.takeIf { it.optString("type") == "text" }?.optString("text")
            }.joinToString("\n")
            else -> ""
        }
        if (text.isBlank()) return null
        return AgentEvent(o.optString("session_id").ifEmpty { null }, listOf(AgentHost.Entry.Asked(text)))
    }

    /** Reads one line from [from]'s output, on the reader's thread. */
    internal fun read(from: AgentHost.Turn, line: String) {
        val reply = parse(line) ?: return
        main.post { app?.let { if (enabled && from === linked) apply(it, reply) } }
    }

    private fun apply(app: Context, reply: Reply) {
        when (reply) {
            is Reply.Linked -> {
                main.removeCallbacks(unanswered)
                failures = 0
                linkedChat?.let { AgentHost.prefs(app).edit().putString(KEY_BRIDGE + it, reply.bridge).apply() }
                change(app, State.CONNECTED)
            }
            is Reply.Failed -> {
                // A saved link the server no longer knows would be refused every time.
                linkedChat?.let { AgentHost.prefs(app).edit().remove(KEY_BRIDGE + it).apply() }
                failed(app, reply.reason)
            }
            is Reply.Bridge -> when (reply.state) {
                "connected" -> change(app, State.CONNECTED)
                "failed", "disconnected", "disabled" -> failed(app, reply.reason ?: reply.state)
                "reconnecting" -> change(app, State.CONNECTING)
            }
        }
    }

    private fun failed(app: Context, reason: String) {
        main.removeCallbacks(unanswered)
        linked = null
        change(app, State.RETRYING, reason)
        main.removeCallbacks(check)
        main.postDelayed(check, (30_000L shl failures.coerceAtMost(4)).coerceAtMost(MAX_RETRY_MS))
        failures++
    }

    private fun change(app: Context, to: State, reason: String? = null) {
        state = to
        detail = reason
        AgentHostService.linkChanged(app)
    }
}
