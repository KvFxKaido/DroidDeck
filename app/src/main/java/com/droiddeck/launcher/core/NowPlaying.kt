package com.droiddeck.launcher.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.R
import com.flyfishxu.kadb.shell.AdbShellPacket
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.delay

/**
 * What other apps are playing. Android tells only the shell user or a notification listener, so this runs a helper
 * (tools/now-playing) over the Wireless debugging pairing while something watches, and shows nothing without it.
 */
object NowPlaying {
    data class Track(
        val app: String, val playing: Boolean, val durationMs: Long, val title: String, val artist: String,
        val positionMs: Long, val at: Long, val speed: Float,
    ) {
        fun position(now: Long): Long = (positionMs + ((now - at) * speed).toLong())
            .coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }

    private const val TAG = "NowPlaying"
    private const val REMOTE = "/data/local/tmp/droiddeck-now-playing.dex"
    private const val LINGER_MS = 20_000L
    private const val RETRY_MS = 60_000L

    var track by mutableStateOf<Track?>(null)
        private set
    /** A [Bitmap], or the web address of a picture. */
    var cover by mutableStateOf<Any?>(null)
        private set

    private class Session {
        @Volatile var ended = false
        @Volatile var shell: WirelessAdbFix.LiveShell? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "now-playing-commands").apply { isDaemon = true } }
    private var session: Session? = null
    private var watchers = 0
    private val stop = Runnable {
        val last = session ?: return@Runnable
        session = null
        last.ended = true
        sender.execute { last.shell?.close() }
    }

    /** Keeps [track] current until cancelled. Call on the main thread. */
    suspend fun watch(context: Context) {
        val app = context.applicationContext
        watchers++
        main.removeCallbacks(stop)
        try {
            while (true) {
                if (session == null && WirelessAdbFix.hasSavedPairing(app)) start(app)
                delay(RETRY_MS)
            }
        } finally {
            if (--watchers == 0) main.postDelayed(stop, LINGER_MS)
        }
    }

    fun toggle() = send("toggle")
    fun next() = send("next")
    fun previous() = send("previous")

    private fun send(command: String) {
        val shell = session?.shell ?: return
        sender.execute {
            runCatching { shell.stream.write("$command\n") }.onFailure { Log.w(TAG, "$command not sent", it) }
        }
    }

    private fun start(app: Context) {
        val mine = Session()
        session = mine
        Thread({
            runCatching { read(app, mine) }.onFailure { if (!mine.ended) Log.w(TAG, "helper ended", it) }
            mine.shell?.close()
            main.post {
                if (session === mine) {
                    session = null
                    track = null
                    cover = null
                }
            }
        }, "now-playing").apply { isDaemon = true }.start()
    }

    private fun read(app: Context, mine: Session) {
        val dex = app.resources.openRawResource(R.raw.now_playing).use { it.readBytes() }
        val shell = WirelessAdbFix.openShell(
            app,
            "echo '${Base64.encodeToString(dex, Base64.NO_WRAP)}' | base64 -d > $REMOTE.tmp && mv -f $REMOTE.tmp $REMOTE && " +
                "CLASSPATH=$REMOTE exec app_process / NowPlaying ${app.packageName}",
        )
        mine.shell = shell
        val pending = ByteArrayOutputStream()
        while (!mine.ended) when (val packet = shell.stream.read()) {
            is AdbShellPacket.StdOut -> for (byte in packet.payload) {
                if (byte != '\n'.code.toByte()) {
                    pending.write(byte.toInt())
                    continue
                }
                accept(pending.toString("UTF-8"), mine)
                pending.reset()
            }
            is AdbShellPacket.StdError -> Log.w(TAG, String(packet.payload).trim())
            is AdbShellPacket.Exit -> return
        }
    }

    private fun accept(line: String, mine: Session) {
        fun show(change: () -> Unit) = main.post { if (session === mine) change() }
        when {
            line == "N" -> show {
                track = null
                cover = null
            }
            line.startsWith("S\t") -> parseTrack(line, ::decodeText)?.let { show { track = it } }
            line.startsWith("C\t") -> {
                val image = runCatching {
                    Base64.decode(line.substring(2), Base64.DEFAULT).takeIf { it.isNotEmpty() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                }.getOrNull()
                show { cover = image }
            }
            line.startsWith("U\t") -> {
                val address = runCatching { decodeText(line.substring(2)) }.getOrNull()?.takeIf { it.startsWith("https://") }
                show { cover = address }
            }
        }
    }

    private fun decodeText(value: String) = String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8)

    internal fun parseTrack(line: String, decode: (String) -> String): Track? = runCatching {
        val f = line.split('\t')
        Track(f[1], f[2] == "1", f[3].toLong(), decode(f[4]), decode(f[5]), f[6].toLong(), f[7].toLong(), f[8].trim().toFloat())
    }.getOrNull()

    fun now(): Long = SystemClock.elapsedRealtime()
}
