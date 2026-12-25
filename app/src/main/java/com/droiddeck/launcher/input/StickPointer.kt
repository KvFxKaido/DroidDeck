package com.droiddeck.launcher.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.TvOutput
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * The controller as a mouse in chosen Android apps on the TV: the right stick points, the left one scrolls, A and R3
 * click. The bridge helper ([ScufBridge]) does it for as long as the connection that asked for it stays open, so the
 * controller is a controller again if DroidDeck goes away.
 */
object StickPointer {
    /** `POINTER_PORT` in the bridge helper. */
    private const val PORT = 47124
    /** Tens of mouse counts per second with the stick fully pushed; 0 turns the pointer off. */
    private const val SPEED = 140
    private const val PREFS = "stick_pointer"
    /** Google's phone app stretched over a TV: nothing in it answers a controller. */
    private val DEFAULT_ON = setOf("com.google.android.videos")
    /** An app that opens through another screen can hand the front end back for a moment. */
    private const val OPENING_MS = 3_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "stick-pointer").apply { isDaemon = true } }
    private var socket: Socket? = null
    private var openedAt = 0L
    private var frontEnd = false
    private var chosen by mutableStateOf<Map<String, Boolean>?>(null)

    private fun chosen(context: Context): Map<String, Boolean> = chosen
        ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapNotNull { (app, on) -> (on as? Boolean)?.let { app to it } }.toMap().also { chosen = it }

    internal fun wanted(app: String, chosen: Map<String, Boolean>): Boolean = chosen[app] ?: (app in DEFAULT_ON)

    fun available(context: Context): Boolean {
        ScufBridge.load(context)
        return ScufBridge.enabled
    }

    fun uses(context: Context, app: String): Boolean = wanted(app, chosen(context))

    fun toggle(context: Context, app: String) {
        val on = !uses(context, app)
        chosen = chosen(context) + (app to on)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(app, on).apply()
    }

    /** The front end opened [app] on the TV. */
    fun opened(context: Context, app: String) {
        if (!available(context) || !uses(context, app)) return
        openedAt = SystemClock.uptimeMillis()
        val appContext = context.applicationContext
        worker.execute { ask(appContext, true) }
    }

    fun frontEnd(context: Context, shown: Boolean) {
        frontEnd = shown
        if (!shown || !available(context)) return
        val appContext = context.applicationContext
        val opening = openedAt + OPENING_MS - SystemClock.uptimeMillis()
        main.postDelayed({ if (frontEnd) off(appContext) }, if (openedAt > 0) opening.coerceIn(0, OPENING_MS) else 0)
    }

    /** Also undoes a pointer switched on from the controller, which holds no connection. */
    fun off(context: Context) {
        openedAt = 0
        val appContext = context.applicationContext
        if (available(appContext)) worker.execute { ask(appContext, false) }
    }

    private fun ask(app: Context, on: Boolean) {
        val held = socket
        socket = null
        val sent = runCatching {
            val link = Socket()
            try {
                link.connect(InetSocketAddress("127.0.0.1", PORT), 500)
                link.getOutputStream().apply { write(if (on) SPEED else 0); flush() }
                if (on) socket = link else link.close()
            } catch (e: Exception) {
                link.close()
                throw e
            }
        }
        runCatching { held?.close() }
        if (on) TvOutput.log(app, "stick pointer: ${sent.exceptionOrNull()?.let { "the bridge helper did not answer (${it.message})" } ?: "on"}")
    }
}
