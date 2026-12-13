package com.droiddeck.launcher.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class ScufDongleTest {
    @Test
    fun theDonglesHidButtonsLandOnTheirXboxPositions() {
        val measured = mapOf(
            0x130 to KeyEvent.KEYCODE_BUTTON_A, 0x131 to KeyEvent.KEYCODE_BUTTON_B,
            0x132 to KeyEvent.KEYCODE_BUTTON_X, 0x133 to KeyEvent.KEYCODE_BUTTON_Y,
            0x134 to KeyEvent.KEYCODE_BUTTON_L1, 0x135 to KeyEvent.KEYCODE_BUTTON_R1,
            0x136 to KeyEvent.KEYCODE_BUTTON_SELECT, 0x137 to KeyEvent.KEYCODE_BUTTON_START,
            0x138 to KeyEvent.KEYCODE_BUTTON_THUMBL, 0x139 to KeyEvent.KEYCODE_BUTTON_THUMBR,
            0x13a to KeyEvent.KEYCODE_BUTTON_MODE,
        )
        for ((scan, key) in measured) assertEquals("scan 0x${scan.toString(16)}", key, ScufDongle.key(scan))
    }

    @Test
    fun paddlesAndUnknownCodesAreLeftAlone() {
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScufDongle.key(0x13b))
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScufDongle.key(0x2c0))
    }

    @Test
    fun aTriggerAxisBecomesAPullFromZeroToOne() {
        assertEquals(0f, ScufDongle.pull(-1f, -1f, 1f), 0.001f)
        assertEquals(0.5f, ScufDongle.pull(0f, -1f, 1f), 0.001f)
        assertEquals(1f, ScufDongle.pull(1f, -1f, 1f), 0.001f)
        assertEquals(0f, ScufDongle.pull(0.3f, 1f, 1f), 0.001f)
    }
}
