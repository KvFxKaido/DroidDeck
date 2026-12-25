package com.droiddeck.launcher.input

import org.junit.Assert.assertEquals
import org.junit.Test

class StickPointerTest {
    @Test
    fun onlyGoogleTvPointsUntilAnAppIsChosen() {
        val tv = "com.google.android.videos"
        val game = "com.example.game"
        assertEquals(true, StickPointer.wanted(tv, emptyMap()))
        assertEquals(false, StickPointer.wanted(game, emptyMap()))
        assertEquals(false, StickPointer.wanted(tv, mapOf(tv to false)))
        assertEquals(true, StickPointer.wanted(game, mapOf(game to true)))
    }
}
