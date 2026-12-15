package com.droiddeck.launcher

import android.content.Context
import android.util.Base64
import android.view.InputDevice
import com.droiddeck.launcher.core.WirelessAdbFix
import java.util.concurrent.Executors

/**
 * Docked to a TV, Android creates the mouse pointer on the phone's screen even while the TV has focus. The adb shell
 * user may associate an input device's port with a display's physical port (ASSOCIATE_INPUT_DEVICE_TO_DISPLAY), which
 * puts the pointer on the TV. This sends a small helper (tools/tv-mouse) over the Wireless debugging pairing and runs
 * it for every mouse. Associations end at a reboot; they are removed when the TV goes or the setting is turned off,
 * and while a session runs: it captures the mouse through its window on the phone, which a pinned mouse bypasses.
 */
object TvMouse {
    private const val PREFS = "app-ui"
    private const val KEY = "tv-mouse-ports"
    private const val REMOTE = "/data/local/tmp/droiddeck-tv-mouse.dex"
    private val PORT = Regex("[A-Za-z0-9._:/@-]{1,160}")
    private val DEVICE = Regex("^\\s*-?\\d+: .+$")
    private const val CLASS_CURSOR = 0x8L

    /** Every association change, the pad's too ([TvPad]): both run the same helper file, which [assoc] rewrites. */
    internal val worker = Executors.newSingleThreadExecutor { Thread(it, "tv-input").apply { isDaemon = true } }
    @Volatile private var applied: String? = null

    /** The input ports ("Location") of every device the event hub classes as a cursor, from `dumpsys input`. */
    internal fun cursorPorts(dumpsysInput: String): List<String> {
        val ports = LinkedHashSet<String>()
        var cursor = false
        var location: String? = null
        fun close() {
            val port = location
            if (cursor && !port.isNullOrEmpty() && PORT.matches(port)) ports += port
            cursor = false
            location = null
        }
        for (line in dumpsysInput.lineSequence()) {
            val text = line.trim()
            when {
                DEVICE.matches(line) -> close()
                text.startsWith("Classes:") -> {
                    val classes = text.removePrefix("Classes:").trim()
                    cursor = "CURSOR" in classes ||
                        (classes.startsWith("0x") && (classes.removePrefix("0x").toLongOrNull(16) ?: 0L) and CLASS_CURSOR != 0L)
                }
                text.startsWith("Location:") -> location = text.removePrefix("Location:").trim()
            }
        }
        close()
        return ports.toList()
    }

    private fun mice(): String = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_MOUSE) }
        .map { it.descriptor }.sorted().joinToString(",")

    /** Cheap to call often: the shell work only runs when the TV or the set of mice changed. */
    fun sync(context: Context, tvDisplayId: Int) {
        val app = context.applicationContext
        val state = "$tvDisplayId|${mice()}"
        if (state == applied) return
        if (state.endsWith("|")) { applied = state; return }
        if (!WirelessAdbFix.hasSavedPairing(app)) {
            TvOutput.log(app, "mouse: not pinned to the TV, Wireless debugging is not paired")
            return
        }
        applied = state
        worker.execute {
            runCatching {
                val ports = cursorPorts(WirelessAdbFix.shell(app, "dumpsys input"))
                if (ports.isEmpty()) {
                    applied = null
                    TvOutput.log(app, "mouse: no cursor device with a port found in dumpsys input")
                    return@runCatching
                }
                val out = assoc(app, "add $tvDisplayId " + ports.joinToString(" ") { "'$it'" })
                remember(app, saved(app) + ports)
                TvOutput.log(app, "mouse: pinned ${ports.joinToString()} to TV $tvDisplayId (${out.trim()})")
            }.onFailure {
                applied = null
                TvOutput.log(app, "mouse: could not pin to TV $tvDisplayId: ${it.message ?: it.javaClass.simpleName}")
            }
        }
    }

    /** Runs the association helper (tools/tv-mouse) with [args], sending it first so a reboot or a new build cannot leave it stale. */
    internal fun assoc(app: Context, args: String): String {
        val dex = app.resources.openRawResource(R.raw.tv_mouse_assoc).use { it.readBytes() }
        val encoded = Base64.encodeToString(dex, Base64.NO_WRAP)
        return WirelessAdbFix.shell(app, "echo '$encoded' | base64 -d > $REMOTE.tmp && mv -f $REMOTE.tmp $REMOTE && CLASSPATH=$REMOTE app_process / TvMouseAssoc $args")
    }

    /** Removes what [sync] added, so a mouse is not left tied to a display that is gone. */
    fun clear(context: Context) {
        val app = context.applicationContext
        applied = null
        worker.execute {
            val ports = saved(app).filter { PORT.matches(it) }
            if (ports.isEmpty()) return@execute
            runCatching {
                val out = assoc(app, "remove " + ports.joinToString(" ") { "'$it'" })
                remember(app, emptySet())
                TvOutput.log(app, "mouse: released ${ports.joinToString()} (${out.trim()})")
            }.onFailure { TvOutput.log(app, "mouse: could not release ${ports.joinToString()}: ${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private fun saved(app: Context): Set<String> =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty().toSet()

    private fun remember(app: Context, ports: Set<String>) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, ports).apply()
    }
}
