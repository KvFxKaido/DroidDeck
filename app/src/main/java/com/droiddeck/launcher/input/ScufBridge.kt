package com.droiddeck.launcher.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.core.WirelessAdbFix
import com.droiddeck.launcher.runtime.LinuxRuntime
import java.io.File

/**
 * The SCUF dongle fixed for every app, not just DroidDeck ([ScufDongle]): a helper run as the adb shell user grabs the
 * dongle and replays it as a virtual Xbox pad (045e:02ea), which Android maps with its stock layout. The helper waits for
 * the dongle itself and outlives the adb session; DroidDeck copies it where the shell can read it, starts it and asks how
 * it is doing. Its source and the measurements are in the private briefs (`scuf-global-remap.md`).
 */
object ScufBridge {
    private const val TAG = "ScufBridge"
    private const val PREFS = "scuf_bridge"
    private const val KEY_ON = "on"
    /** Built in the Linux userland; a Lab build cannot ship a new binary in the APK. */
    private const val SOURCE = "usr/local/lib/droiddeck-scuf/scuf-bridge"
    private const val TARGET = "/data/local/tmp/scuf-bridge"
    private const val RECHECK_MS = 60_000L
    private val main = Handler(Looper.getMainLooper())

    var enabled by mutableStateOf(false)
        private set
    /** The helper's own word ("bridging /dev/input/eventN", "waiting", "stopped") or why it could not be reached. */
    var status by mutableStateOf<String?>(null)
        private set
    private var loaded = false
    @Volatile private var busy = false
    private var lastCheck = 0L

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)
    }

    fun available(context: Context): Boolean = File(LinuxRuntime.rootDir(context), SOURCE).isFile

    fun set(context: Context, on: Boolean) {
        val app = context.applicationContext
        load(app)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        enabled = on
        lastCheck = 0L
        run(app, if (on) ::startCommand else { _ -> "$TARGET stop" })
    }

    /** Starts the helper if it is switched on and not running; called when the front end comes back, at most once a minute. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        load(app)
        if (!enabled || SystemClock.elapsedRealtime() - lastCheck < RECHECK_MS) return
        lastCheck = SystemClock.elapsedRealtime()
        run(app, ::startCommand)
    }

    private fun startCommand(staged: String): String =
        // A changed helper replaces the running one; an unchanged one that is running is left alone.
        "if ! cmp -s '$staged' $TARGET 2>/dev/null; then [ -x $TARGET ] && $TARGET stop >/dev/null; " +
            "cp '$staged' $TARGET && chmod 755 $TARGET || exit 1; fi; " +
            "$TARGET status >/dev/null || $TARGET daemon >/dev/null; sleep 1; $TARGET status; true"

    private fun run(app: Context, command: (String) -> String) {
        if (busy) return
        busy = true
        Thread({
            val result = runCatching {
                val staged = stage(app)
                WirelessAdbFix.shell(app, command(staged.path)).trim().lineSequence().lastOrNull()?.takeIf { it.isNotBlank() }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "helper not reached", it) }
            main.post {
                busy = false
                status = result.getOrElse { it.message ?: it.javaClass.simpleName }
            }
        }, "scuf-bridge").start()
    }

    /** The helper copied to the app's external files, which the adb shell can read; the rootfs is private to the app. */
    private fun stage(app: Context): File {
        val source = File(LinuxRuntime.rootDir(app), SOURCE)
        check(source.isFile) { "the bridge helper is not built: $SOURCE" }
        val dir = app.getExternalFilesDir(null) ?: error("no external files directory")
        val staged = File(dir, "scuf-bridge")
        if (!staged.isFile || staged.length() != source.length() || staged.lastModified() < source.lastModified()) {
            source.copyTo(staged, overwrite = true)
        }
        return staged
    }
}
