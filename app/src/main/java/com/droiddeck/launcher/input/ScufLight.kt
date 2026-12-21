package com.droiddeck.launcher.input

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * The SCUF Envision Pro's light strip held at one colour through the receiver's vendor HID interface (4; Corsair's
 * "Bragi" reports, ID 2), with the frames stock iCUE sends: software mode, open the lighting buffer, 9 LEDs as planar
 * R, G, B, then a keep-alive. Hardware mode acknowledges the same frames and keeps its rainbow. In software mode the
 * controller stops applying its own paddle mappings, so the paddles are read from the same interface and handed to the
 * [ScufBridge] helper, which presses the buttons they stand for. Holding the interface detaches the kernel from it:
 * the controller's volume and mute keys pause until it is released. Captures and device results are in the private
 * briefs (`scuf-static-lighting.md`).
 */
object ScufLight {
    private const val VENDOR = 0x2e95
    private val PRODUCTS = setOf(0x434e, 0x434d, 0x5046)
    private const val IFACE = 4
    private const val ACTION = "com.droiddeck.launcher.SCUF_LIGHT_PERMISSION"
    private const val PREFS = "scuf_light"
    private const val KEY_ON = "on"
    const val COLOR = 0xFF0600
    private const val KEEP_ALIVE_MS = 15_000L
    private const val POLL_MS = 2_000L
    /** `PADDLE_PORT` in the bridge helper. */
    private const val PADDLE_PORT = 47123
    /** The four paddles; the two side buttons in the same byte are left out, as the helper has no button for them. */
    private const val PADDLES = 0x3c
    private const val CONNECT_MS = 500
    private const val LOG_LIMIT = 64 * 1024
    private const val WAITING_FOR_BRIDGE = "waiting for the controller fix to start"

    private val SOFTWARE_MODE = frame(0x02, 0x09, 0x01, 0x03, 0x00, 0x02)
    private val HARDWARE_MODE = frame(0x02, 0x09, 0x01, 0x03, 0x00, 0x01)
    private val OPEN_LIGHTING = frame(0x02, 0x09, 0x0d, 0x00, 0x01)
    private val KEEP_ALIVE = frame(0x02, 0x09, 0x12)

    var enabled by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val lock = Any()
    private var loaded = false
    private var thread: Thread? = null
    @Volatile private var wanted = false
    @Volatile private var asked: String? = null
    @Volatile private var reported: String? = null

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)
    }

    fun set(context: Context, on: Boolean) {
        val app = context.applicationContext
        load(app)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        enabled = on
        asked = null
        sync(app)
    }

    /** The strip is held only while the bridge is on too: without it nothing presses the paddles' buttons. */
    fun sync(context: Context) {
        val app = context.applicationContext
        load(app)
        ScufBridge.load(app)
        val run = runs(enabled, ScufBridge.enabled)
        synchronized(lock) {
            wanted = run
            if (!run) thread?.interrupt()
            else if (thread == null) thread = Thread({ loop(app) }, "scuf-light").apply { isDaemon = true; start() }
        }
        status = if (run) reported else null
    }

    internal fun runs(light: Boolean, bridge: Boolean) = light && bridge

    private fun loop(app: Context) {
        while (true) {
            synchronized(lock) {
                if (!wanted) {
                    thread = null
                    reported = null
                    asked = null
                    return
                }
            }
            val ended = runCatching { attempt(app) }.getOrElse { it.message ?: it.javaClass.simpleName }
            if (ended == null) {
                reported = null
                continue
            }
            report(app, ended)
            pause(POLL_MS)
        }
    }

    /** One look for the receiver: null once a hold was switched off, or what it is waiting for. */
    private fun attempt(app: Context): String? {
        val usb = app.getSystemService(UsbManager::class.java) ?: return "no USB service"
        val device = usb.deviceList.values.firstOrNull { it.vendorId == VENDOR && it.productId in PRODUCTS }
        if (device == null) {
            asked = null
            return "waiting for the receiver"
        }
        if (!usb.hasPermission(device)) {
            ask(app, usb, device)
            return "allow USB access for the receiver"
        }
        asked = null
        return hold(app, usb, device)
    }

    /** Android grants access per enumeration, so a receiver that comes back is asked for again, once. */
    private fun ask(app: Context, usb: UsbManager, device: UsbDevice) {
        if (asked == device.deviceName) return
        runCatching {
            usb.requestPermission(device, PendingIntent.getBroadcast(app, 0, Intent(ACTION).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE))
        }.onSuccess { asked = device.deviceName }
    }

    /** Holds the colour until it is switched off (null) or the receiver or the helper is lost (why). */
    private fun hold(app: Context, usb: UsbManager, device: UsbDevice): String? {
        // In software mode only the bridge helper presses the paddles' buttons, so without it the controller is left alone.
        val paddles = Paddles()
        if (!paddles.sync()) return WAITING_FOR_BRIDGE
        try {
            val conn = usb.openDevice(device) ?: return "could not open the receiver"
            try {
                return hold(app, usb, device, conn, paddles)
            } finally {
                runCatching { conn.close() }
            }
        } finally {
            paddles.close()
        }
    }

    private fun hold(app: Context, usb: UsbManager, device: UsbDevice, conn: UsbDeviceConnection, paddles: Paddles): String? {
        val intf = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { it.id == IFACE }
            ?: return "the receiver has no interface $IFACE"
        val ends = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
        val out = ends.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: return "the receiver has no OUT endpoint"
        val input = ends.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: return "the receiver has no IN endpoint"
        if (!conn.claimInterface(intf, true)) return "could not claim interface $IFACE"
        val buf = ByteArray(64)
        try {
            for (setup in listOf(SOFTWARE_MODE, OPEN_LIGHTING, colourFrame(COLOR))) {
                if (!write(conn, out, setup)) return "the receiver did not take the colour"
                val mask = paddleMask(buf, conn.bulkTransfer(input, buf, buf.size, 300))
                if (mask != null && !paddles.set(mask)) return WAITING_FOR_BRIDGE
            }
            report(app, "on")
            var nextPing = SystemClock.uptimeMillis() + KEEP_ALIVE_MS
            var nextLook = SystemClock.uptimeMillis() + POLL_MS
            // The kernel no longer polls a claimed interface; reports left unread back up and the receiver re-enumerates.
            while (wanted) {
                val before = SystemClock.uptimeMillis()
                val read = conn.bulkTransfer(input, buf, buf.size, 200)
                val mask = paddleMask(buf, read)
                if (mask != null && !paddles.set(mask)) return WAITING_FOR_BRIDGE
                val now = SystemClock.uptimeMillis()
                if (read <= 0 && now - before < 20) pause(20)
                if (now >= nextLook) {
                    nextLook = now + POLL_MS
                    if (usb.deviceList[device.deviceName] == null) return "waiting for the receiver"
                    if (!paddles.sync()) return WAITING_FOR_BRIDGE
                }
                if (now >= nextPing) {
                    nextPing = now + KEEP_ALIVE_MS
                    if (!write(conn, out, KEEP_ALIVE)) return "the receiver stopped answering"
                }
            }
            return null
        } finally {
            // First, so a paddle held now is not left pressed while the controller takes its paddles back.
            paddles.release()
            if (runCatching { usb.deviceList[device.deviceName] != null }.getOrDefault(true)) {
                // Without this the controller stays in software mode, its paddles dead, until the receiver is replugged.
                val restored = (1..2).any { runCatching { write(conn, out, HARDWARE_MODE) }.getOrDefault(false) }
                if (!restored) log(app, "the controller was not put back in hardware mode")
            }
            runCatching { conn.releaseInterface(intf) }
        }
    }

    private fun write(conn: UsbDeviceConnection, out: UsbEndpoint, frame: ByteArray): Boolean =
        conn.bulkTransfer(out, frame, frame.size, 500) == frame.size

    /**
     * The paddle state goes to the bridge helper as one byte per change. A helper that has gone away closes its end,
     * which a write does not show until the one after: only a read does, so each use reads first. A helper that came
     * back holds nothing and is told the current state again.
     */
    internal class Paddles(private val port: Int = PADDLE_PORT) {
        private var socket: Socket? = null
        private var want = 0
        private var sent = 0

        fun set(mask: Int): Boolean {
            want = mask
            return sync()
        }

        /** False when no helper could be brought up to date: what it holds, if it is there at all, is unknown. */
        fun sync(): Boolean {
            repeat(2) {
                if (connect()) {
                    if (sent == want) return true
                    if (send(want)) {
                        sent = want
                        return true
                    }
                }
                drop()
            }
            return false
        }

        fun release() {
            want = 0
            if (socket != null && sent != 0 && send(0)) sent = 0
        }

        fun close() {
            release()
            drop()
        }

        private fun connect(): Boolean {
            if (alive()) return true
            drop()
            val helper = InetSocketAddress("127.0.0.1", port)
            socket = runCatching {
                Socket().apply {
                    tcpNoDelay = true
                    connect(helper, CONNECT_MS)
                    soTimeout = 1
                }
            }.getOrNull()
            return socket != null
        }

        private fun alive(): Boolean {
            val open = socket ?: return false
            return try {
                open.getInputStream().read() >= 0
            } catch (_: SocketTimeoutException) {
                true
            } catch (_: Exception) {
                false
            }
        }

        private fun send(mask: Int): Boolean = runCatching { socket!!.getOutputStream().apply { write(mask); flush() } }.isSuccess

        private fun drop() {
            socket?.let { runCatching { it.close() } }
            socket = null
            sent = 0
        }
    }

    /** The paddles held, from the buttons report the receiver sends in software mode; null for any other report. */
    internal fun paddleMask(report: ByteArray, length: Int): Int? =
        if (length > 5 && report[0] == 0x03.toByte() && report[1] == 0x01.toByte() && report[2] == 0x02.toByte()) report[5].toInt() and PADDLES
        else null

    internal fun colourFrame(rgb: Int): ByteArray {
        val f = frame(0x02, 0x09, 0x06, 0x00, 0x1b)
        val r = (rgb shr 16 and 0xff).toByte(); val g = (rgb shr 8 and 0xff).toByte(); val b = (rgb and 0xff).toByte()
        for (k in 0 until 9) { f[8 + k] = r; f[17 + k] = g; f[26 + k] = b }
        return f
    }

    private fun frame(vararg v: Int) = ByteArray(64).also { f -> v.forEachIndexed { k, x -> f[k] = x.toByte() } }

    private fun pause(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }

    /** Only the loop thread calls this. A change of state is logged once, however long it lasts. */
    private fun report(app: Context, text: String) {
        if (text == reported) return
        reported = text
        log(app, text)
        main.post { if (wanted && reported == text) status = text }
    }

    private fun log(app: Context, text: String) {
        runCatching {
            val file = File(app.filesDir, "scuf-light.log")
            if (file.length() > LOG_LIMIT) file.delete()
            file.appendText("${java.time.LocalDateTime.now()} $text\n")
        }
    }
}
