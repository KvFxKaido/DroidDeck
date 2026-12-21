package com.droiddeck.launcher.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabDesktopMouseTest {
    @Test
    fun speedScalesEveryMoveWithoutAcceleration() {
        assertEquals(1f, LabDesktopMouse.gain(1f, 0f, 100, false), 0f)
        assertEquals(2f, LabDesktopMouse.gain(40f, 30f, 200, false), 0f)
    }

    @Test
    fun accelerationLeavesSlowMovesAtTheSetSpeed() {
        assertEquals(1.5f, LabDesktopMouse.gain(1f, 1f, 150, true), 1e-4f)
    }

    @Test
    fun accelerationGrowsWithSpeedAndIsCapped() {
        val mid = LabDesktopMouse.gain(10f, 0f, 100, true)
        val fast = LabDesktopMouse.gain(200f, 0f, 100, true)
        assertTrue(mid > 1f && mid < fast)
        assertEquals(2.5f, fast, 1e-4f)
    }

    @Test
    fun speedRangeAllows600AndProduces6xGain() {
        assertTrue(600 in LabDesktopMouse.speedRange)
        assertEquals(6f, LabDesktopMouse.gain(1f, 0f, 600, false), 0f)
    }
}
