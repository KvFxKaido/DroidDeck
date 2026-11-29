package com.droiddeck.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class TvOutputTest {
    private val k4p60 = TvOutput.ModeChoice(1, 3840 * 2160, 60f)
    private val p1080p120 = TvOutput.ModeChoice(2, 1920 * 1080, 119.88f)
    private val p1080p60 = TvOutput.ModeChoice(3, 1920 * 1080, 60f)
    private val vga = TvOutput.ModeChoice(4, 640 * 480, 60f)

    @Test fun resolutionChoicePicksFourK() {
        assertEquals(1, TvOutput.pickMode(listOf(vga, p1080p120, k4p60, p1080p60), refresh = false))
    }

    @Test fun refreshChoicePicksTheFastestThenTheLargest() {
        assertEquals(2, TvOutput.pickMode(listOf(vga, p1080p60, k4p60, p1080p120), refresh = true))
    }

    @Test fun aLinkWithoutFourKKeepsTheBestItHas() {
        assertEquals(2, TvOutput.pickMode(listOf(vga, p1080p120), refresh = false))
    }

    @Test fun noModesMeansNoPreference() {
        assertEquals(0, TvOutput.pickMode(emptyList(), refresh = false))
    }
}
