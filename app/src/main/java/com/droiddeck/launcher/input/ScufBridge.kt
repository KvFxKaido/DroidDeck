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
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "scuf-bridge") }
    private val queued = AtomicBoolean(false)

    var enabled by mutableStateOf(false)
        private set
    /** The helper's own word ("bridging /dev/input/eventN", "waiting", "stopped") or why it could not be reached. */
    var status by mutableStateOf<String?>(null)
        private set
    private var loaded = false
    private var lastCheck: Long? = null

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
        lastCheck = SystemClock.elapsedRealtime()
        apply(app)
        com.droiddeck.launcher.TvPad.sync(app)
        ScufLight.sync(app)
    }

    /** Starts the helper if it is switched on and not running; called when the front end comes back, at most once a minute. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        load(app)
        ScufLight.sync(app)
        val now = SystemClock.elapsedRealtime()
        if (!enabled || lastCheck?.let { now - it < RECHECK_MS } == true) return
        lastCheck = now
        apply(app)
    }

    /**
     * Brings the helper in line with [enabled] as it is when the work runs, so a toggle made while an earlier command is
     * in flight is applied after it instead of being dropped.
     */
    private fun apply(app: Context) {
        if (!queued.compareAndSet(false, true)) return
        worker.execute {
            queued.set(false)
            val on = enabled
            val result = runCatching {
                val command = if (on) startCommand(stage(app)) else STOP
                WirelessAdbFix.shell(app, command).trim().lineSequence().lastOrNull()?.takeIf { it.isNotBlank() }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "helper not reached", it) }
            main.post { status = result.getOrElse { it.message ?: it.javaClass.simpleName } }
        }
    }

    private const val STOP = "if [ -x $TARGET ]; then $TARGET stop; else echo stopped; fi"

    /**
     * The staged copy sits in shared storage, which apps with all-files access can rewrite, and the helper runs as the
     * shell user: only a copy in the shell's own directory whose hash matches the rootfs original is run.
     */
    internal fun startCommand(staged: Staged): String {
        val sum = "sha256sum %s 2>/dev/null | cut -d' ' -f1"
        return "want=${staged.sha256}; " +
            "if [ \"$(${sum.format(TARGET)})\" != \"\$want\" ]; then " +
            "[ -x $TARGET ] && $TARGET stop >/dev/null; rm -f $TARGET.new; " +
            "if cp '${staged.file.path}' $TARGET.new && [ \"$(${sum.format("$TARGET.new")})\" = \"\$want\" ]; " +
            "then chmod 700 $TARGET.new && mv -f $TARGET.new $TARGET; " +
            "else rm -f $TARGET.new; echo 'helper copy did not match the original, not started'; exit 0; fi; fi; " +
            "$TARGET status >/dev/null || $TARGET daemon >/dev/null; sleep 1; $TARGET status; true"
    }

    internal class Staged(val file: File, val sha256: String)

    /** The helper copied to the app's external files, which the adb shell can read; the rootfs is private to the app. */
    private fun stage(app: Context): Staged {
        val source = File(LinuxRuntime.rootDir(app), SOURCE)
        check(source.isFile) { "the bridge helper is not built: $SOURCE" }
        val dir = app.getExternalFilesDir(null) ?: error("no external files directory")
        val staged = File(dir, "scuf-bridge")
        source.copyTo(staged, overwrite = true)
        return Staged(staged, sha256(source))
    }

    internal fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
}
