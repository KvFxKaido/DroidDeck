package com.droiddeck.launcher

import com.droiddeck.launcher.TvPad.Pads
import com.droiddeck.launcher.input.PlayStationLight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvPadTest {
    private val one = "5c5f31e47af8c0312530e9dfacd56f6046657960"
    private val two = "07beb18e8e4c7f70ff62b5895075efaf2242ae9a"

    @Test fun dockedPinsEveryConnectedPadToTheTv() {
        assertEquals("pin 16 $two $one", TvPad.padCommand(Pads(16, setOf(one, two)), emptySet()))
    }

    @Test fun withoutTheTvPinnedPadsMoveToThePhone() {
        assertEquals("move 0 $one", TvPad.padCommand(Pads(null, setOf(one)), setOf(one)))
    }

    @Test fun aPadThatDisconnectedBeforeTheTvWentIsReleasedToo() {
        assertEquals("move 0 $two", TvPad.padCommand(Pads(null, emptySet()), setOf(two)))
    }

    @Test fun aPadThatWasNeverPinnedIsLeftAlone() {
        assertNull(TvPad.padCommand(Pads(null, setOf(one)), emptySet()))
        assertNull(TvPad.padCommand(Pads(16, emptySet()), setOf(one)))
    }

    @Test fun onlyDescriptorsReachTheShell() {
        assertNull(TvPad.padCommand(Pads(16, setOf("x; reboot")), emptySet()))
    }

    @Test fun theLightIsTheScufColourOrTheUsualBlue() {
        assertEquals(0xFFFF0600.toInt(), PlayStationLight.argb(true))
        assertEquals(0xFF000040.toInt(), PlayStationLight.argb(false))
    }
}
