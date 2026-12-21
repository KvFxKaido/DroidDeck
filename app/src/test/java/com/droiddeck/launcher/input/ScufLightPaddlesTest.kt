package com.droiddeck.launcher.input

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bridge helper stood in for by a local socket: one client, one byte per paddle change. */
class ScufLightPaddlesTest {
    private val helper = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    private val paddles = ScufLight.Paddles(helper.localPort)
    private val opened = ArrayList<Socket>()

    @After fun close() {
        paddles.close()
        opened.forEach { runCatching { it.close() } }
        runCatching { helper.close() }
    }

    private fun accept(): Socket = helper.accept().also { it.soTimeout = 2_000; opened += it }

    /** The far end closing reaches this side a moment later, so what follows from it is waited for, within two seconds. */
    private fun within(what: () -> Boolean): Boolean {
        val end = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < end) if (what()) return true
        return false
    }

    @Test fun aChangeReachesTheHelperOnce() {
        assertTrue(paddles.sync())
        val client = accept()
        assertTrue(paddles.set(0x10))
        assertTrue(paddles.set(0x10))
        assertTrue(paddles.set(0))
        assertEquals(0x10, client.getInputStream().read())
        assertEquals(0, client.getInputStream().read())
    }

    @Test fun aHelperThatWentAwayIsNotTakenAsTold() {
        assertTrue(paddles.sync())
        accept().close()
        helper.close()
        assertTrue(within { !paddles.sync() })
        assertFalse(paddles.set(0x04))
    }

    @Test fun aHelperThatCameBackIsToldWhatIsHeld() {
        assertTrue(paddles.sync())
        val first = accept()
        assertTrue(paddles.set(0x20))
        assertEquals(0x20, first.getInputStream().read())
        first.close()
        helper.soTimeout = 50
        var second: Socket? = null
        assertTrue(within {
            paddles.sync()
            second = try { accept() } catch (_: SocketTimeoutException) { null }
            second != null
        })
        assertEquals(0x20, second!!.getInputStream().read())
    }

    @Test fun closingLetsGoOfAHeldPaddleFirst() {
        assertTrue(paddles.sync())
        val client = accept()
        assertTrue(paddles.set(0x08))
        assertEquals(0x08, client.getInputStream().read())
        paddles.close()
        assertEquals(0, client.getInputStream().read())
        assertEquals(-1, client.getInputStream().read())
    }

    @Test fun nothingListeningIsAnAnswerNotAnError() {
        val port = helper.localPort
        helper.close()
        assertFalse(ScufLight.Paddles(port).sync())
    }
}
