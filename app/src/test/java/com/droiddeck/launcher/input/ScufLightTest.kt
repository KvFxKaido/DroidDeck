package com.droiddeck.launcher.input

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScufLightTest {
    private fun bytes(hex: String) = hex.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun theColourFrameIsTheOneCapturedFromIcue() {
        val captured = bytes(
            """
            02 09 06 00 1b 00 00 00 ff ff ff ff ff ff ff ff
            ff 06 06 06 06 06 06 06 06 06 00 00 00 00 00 00
            00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            """,
        )
        assertArrayEquals(captured, ScufLight.colourFrame(0xFF0600))
    }

    @Test
    fun theColourIsPlanarNotInterleaved() {
        val frame = ScufLight.colourFrame(0x407DFF)
        assertEquals(List(9) { 0x40.toByte() }, frame.slice(8..16))
        assertEquals(List(9) { 0x7d.toByte() }, frame.slice(17..25))
        assertEquals(List(9) { 0xff.toByte() }, frame.slice(26..34))
        assertTrue(frame.drop(35).all { it == 0.toByte() })
    }

    private fun buttons(byte5: Int) = ByteArray(64).also {
        it[0] = 0x03; it[1] = 0x01; it[2] = 0x02; it[5] = byte5.toByte()
    }

    @Test
    fun eachPaddleIsReadFromTheButtonsReport() {
        for (paddle in listOf(0x10, 0x08, 0x20, 0x04)) assertEquals(paddle, ScufLight.paddleMask(buttons(paddle), 64))
        assertEquals(0x3c, ScufLight.paddleMask(buttons(0x3c), 64))
        assertEquals(0, ScufLight.paddleMask(buttons(0), 64))
    }

    @Test
    fun theSideButtonsAreNotPaddles() {
        assertEquals(0, ScufLight.paddleMask(buttons(0xc0), 64))
        assertEquals(0x10, ScufLight.paddleMask(buttons(0xd0), 64))
    }

    @Test
    fun otherReportsAndFailedReadsSayNothingAboutThePaddles() {
        val reply = ByteArray(64).also { it[0] = 0x01; it[1] = 0x01; it[2] = 0x06; it[5] = 0x10 }
        assertNull(ScufLight.paddleMask(reply, 64))
        assertNull(ScufLight.paddleMask(buttons(0x10), -1))
        assertNull(ScufLight.paddleMask(buttons(0x10), 5))
    }

    @Test
    fun theStripIsHeldOnlyWhileTheBridgeIsOnToo() {
        assertTrue(ScufLight.runs(light = true, bridge = true))
        assertFalse(ScufLight.runs(light = true, bridge = false))
        assertFalse(ScufLight.runs(light = false, bridge = true))
    }
}
