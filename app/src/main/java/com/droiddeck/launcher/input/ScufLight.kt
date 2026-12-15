package com.droiddeck.launcher.input

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Experiment: the SCUF Envision Pro's light strip set to one colour from the phone, through the receiver's vendor HID
 * interface (4; Corsair's "Bragi" reports, ID 2). The frames are the ones stock iCUE was seen sending on Windows:
 * software mode, open the lighting buffer, write 9 LEDs as planar R, G, B, then a periodic keep-alive. Holding the
 * interface detaches the kernel from it, so the controller's volume and mute keys pause until it is released.
 * Findings and the capture: private briefs `scuf-static-lighting.md`. Every frame and reply goes to files/scuf-light.log.
 */
object ScufLight {
    private const val VENDOR = 0x2e95
    private val PRODUCTS = setOf(0x434e, 0x434d, 0x5046)
    private const val IFACE = 4
    private const val ACTION = "com.droiddeck.launcher.SCUF_LIGHT_PERMISSION"
    private const val KEEP_ALIVE_MS = 15_000L
    const val COLOR = 0xFF0600
    private const val SOFTWARE_MODE = true

    var on by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var connection: UsbDeviceConnection? = null
    private var iface: UsbInterface? = null
    private var out: UsbEndpoint? = null
    private var input: UsbEndpoint? = null
    private var thread: Thread? = null

    fun set(context: Context, enable: Boolean) {
        val app = context.applicationContext
        if (enable) start(app) else stop(app, "stopped")
    }

    private fun start(app: Context) {
        val usb = app.getSystemService(UsbManager::class.java) ?: return report(app, "no USB service")
        val device = usb.deviceList.values.firstOrNull { it.vendorId == VENDOR && it.productId in PRODUCTS }
            ?: return report(app, "no SCUF receiver connected")
        if (!usb.hasPermission(device)) {
            val intent = PendingIntent.getBroadcast(app, 0, Intent(ACTION).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE)
            usb.requestPermission(device, intent)
            return report(app, "allow USB access, then turn this on again")
        }
        on = true
        thread = Thread({ run(app, usb, device) }, "scuf-light").also { it.start() }
    }

    private fun run(app: Context, usb: UsbManager, device: UsbDevice) {
        val conn = usb.openDevice(device) ?: return report(app, "could not open the receiver").also { main.post { on = false } }
        val intf = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { it.id == IFACE }
            ?: return fail(app, conn, null, "the receiver has no interface $IFACE")
        val eps = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
        val o = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: return fail(app, conn, intf, "no OUT endpoint")
        val i = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
        if (!conn.claimInterface(intf, true)) return fail(app, conn, intf, "could not claim interface $IFACE")
        connection = conn; iface = intf; out = o; input = i
        log(app, "claimed ${"%04x:%04x".format(device.vendorId, device.productId)} interface $IFACE, out ${"%02x".format(o.address)}")
        // Second test: stay in hardware mode, where the controller applies its own paddle and button mappings.
        if (SOFTWARE_MODE) send(app, "software mode", bytes(0x02, 0x09, 0x01, 0x03, 0x00, 0x02))
        send(app, "open lighting", bytes(0x02, 0x09, 0x0d, 0x00, 0x01))
        send(app, "colour", colourFrame(COLOR))
        report(app, "sent #%06X; keeping it alive".format(COLOR))
        // The kernel no longer polls this interface while it is claimed; the receiver's reports have to be read here
        // or they back up, which looks like what made it re-enumerate in the first test.
        val buf = ByteArray(64)
        var nextPing = android.os.SystemClock.uptimeMillis() + KEEP_ALIVE_MS
        var drained = 0L
        var paddles = 0
        while (on && connection === conn) {
            val r = i?.let { conn.bulkTransfer(it, buf, buf.size, 200) } ?: run { Thread.sleep(200); 0 }
            if (r > 0) {
                drained++
                // Report 03 01 02 carries the buttons in software mode; byte 5 holds the paddles (0x04-0x20) and side buttons.
                if (r > 5 && buf[0] == 0x03.toByte() && buf[1] == 0x01.toByte() && buf[2] == 0x02.toByte()) {
                    val mask = buf[5].toInt() and 0x3c
                    if (mask != paddles) { paddles = mask; sendPaddles(app, mask) }
                }
            }
            if (android.os.SystemClock.uptimeMillis() >= nextPing) {
                nextPing += KEEP_ALIVE_MS
                log(app, "drained $drained reports since the last ping")
                if (!send(app, "keep-alive", bytes(0x02, 0x09, 0x12))) { stop(app, "receiver gone"); break }
            }
        }
    }

    /** The SCUF bridge presses the face buttons the paddles stand for; see `scuf-bridge.c`, PADDLE_PORT. */
    private var paddleSocket: java.net.Socket? = null

    private fun sendPaddles(app: Context, mask: Int) {
        for (attempt in 0..1) {
            val sock = paddleSocket ?: runCatching { java.net.Socket("127.0.0.1", 47123).also { it.tcpNoDelay = true; paddleSocket = it } }
                .onFailure { log(app, "paddles: bridge not reachable (${it.message})") }.getOrNull() ?: return
            if (runCatching { sock.getOutputStream().apply { write(mask); flush() } }.isSuccess) return
            runCatching { sock.close() }
            paddleSocket = null
        }
    }

    private fun closePaddles() {
        paddleSocket?.let { s -> runCatching { s.getOutputStream().apply { write(0); flush() } }; runCatching { s.close() } }
        paddleSocket = null
    }

    private fun stop(app: Context, why: String) {
        val conn = connection
        on = false
        thread?.interrupt()
        thread = null
        if (conn != null) {
            Thread({
                closePaddles()
                runCatching { sendOn(app, conn, "hardware mode", bytes(0x02, 0x09, 0x01, 0x03, 0x00, 0x01)) }
                iface?.let { runCatching { conn.releaseInterface(it) } }
                runCatching { conn.close() }
                connection = null; iface = null; out = null; input = null
                log(app, "released interface $IFACE")
            }, "scuf-light-stop").start()
        }
        report(app, why)
    }

    private fun send(app: Context, what: String, frame: ByteArray): Boolean = connection?.let { sendOn(app, it, what, frame) } ?: false

    private fun sendOn(app: Context, conn: UsbDeviceConnection, what: String, frame: ByteArray): Boolean {
        val o = out ?: return false
        val n = conn.bulkTransfer(o, frame, frame.size, 500)
        val reply = input?.let { ep ->
            val buf = ByteArray(64)
            val r = conn.bulkTransfer(ep, buf, buf.size, 300)
            if (r > 0) hex(buf.copyOf(r)) else "none"
        } ?: "no IN endpoint"
        log(app, "$what: sent $n bytes ${hex(frame.copyOf(12))}…, reply $reply")
        return n == frame.size
    }

    internal fun colourFrame(rgb: Int): ByteArray {
        val f = ByteArray(64)
        byteArrayOf(0x02, 0x09, 0x06, 0x00, 0x1b, 0x00, 0x00, 0x00).copyInto(f)
        val r = (rgb shr 16 and 0xff).toByte(); val g = (rgb shr 8 and 0xff).toByte(); val b = (rgb and 0xff).toByte()
        for (k in 0 until 9) { f[8 + k] = r; f[17 + k] = g; f[26 + k] = b }
        return f
    }

    private fun bytes(vararg v: Int) = ByteArray(64).also { f -> v.forEachIndexed { k, x -> f[k] = x.toByte() } }

    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    private fun fail(app: Context, conn: UsbDeviceConnection, intf: UsbInterface?, why: String) {
        intf?.let { runCatching { conn.releaseInterface(it) } }
        runCatching { conn.close() }
        main.post { on = false }
        report(app, why)
    }

    private fun report(app: Context, text: String) {
        log(app, text)
        main.post { status = text }
    }

    private fun log(app: Context, text: String) {
        runCatching { File(app.filesDir, "scuf-light.log").appendText("${java.time.LocalTime.now()} $text\n") }
    }
}
