package com.droiddeck.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KustomFeedTest {
    private val opening = KustomFeed.Opening("androidrom:/roms/ps2/def-jam.iso", "Def Jam: Fight for NY", "ARMSX2")

    @Test fun aLaunchedGameIsSentWithItsEngineAndTimeInSeconds() {
        assertEquals(
            mapOf("game" to "Def Jam: Fight for NY", "engine" to "ARMSX2", "played_at" to "1798250000"),
            KustomFeed.values(opening, opening.key, 1_798_250_000_999),
        )
    }

    @Test fun anotherLaunchDoesNotCountAsTheGameThatWasOpened() {
        assertNull(KustomFeed.values(opening, "app:com.android.chrome/Main", 0))
        assertNull(KustomFeed.values(null, opening.key, 0))
    }
}
