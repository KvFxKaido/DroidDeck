package com.droiddeck.launcher.playback

import android.view.KeyEvent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchPlayerTest {
    @Test
    fun namesAreReadFromTheUsualForms() {
        assertEquals(
            WatchEpisode("Avatar - The Last Airbender", 1, 8, 8, "Winter Solstice, Part 2 - Avatar Roku"),
            WatchFiles.parse("Avatar - The Last Airbender - S01E08 - Winter Solstice, Part 2 - Avatar Roku.mkv"),
        )
        assertEquals(
            WatchEpisode("Avatar - The Last Airbender", 2, 19, 20, "The Guru, and The Crossroads of Destiny"),
            WatchFiles.parse("Avatar - The Last Airbender - S02E19&E20 - The Guru, and The Crossroads of Destiny.mkv"),
        )
        assertEquals(21, WatchFiles.parse("Avatar - The Last Airbender - S03E18-E21 - Sozin's Comet, Part 1.mkv").last)
        assertEquals(WatchEpisode("X-Men T.A.S", 3, 43, 43, "The Dark Phoenix (Part 4)"), WatchFiles.parse("X-Men T.A.S - S03 E43 - The Dark Phoenix (Part 4).mp4"))
        assertEquals(WatchEpisode("Batman The Animated Series", 1, 60, 60, "The Demon's Quest (1)"), WatchFiles.parse("Batman The Animated Series S01E60 The Demon's Quest (1).mkv"))
        assertEquals(WatchEpisode("Some Show", 1, 5, 5, "24 Hours"), WatchFiles.parse("Some Show - S01E05 - 24 Hours.mkv"))
        assertEquals(WatchEpisode("Some Show", 1, 5, 6, "Pilot"), WatchFiles.parse("Some Show - S01E05-06 - Pilot.mkv"))
        assertEquals(WatchEpisode(null, null, null, null, "Holiday 2025"), WatchFiles.parse("Holiday 2025.mp4"))
    }

    @Test
    fun episodesGoInNumberOrderAndTheRestFollowByName() {
        val names = listOf("Zoo.mkv", "Show S01E10 B.mkv", "Show S02E01 A.mkv", "Show S01E09 C.mkv", "Apple.mkv")
        assertEquals(
            listOf("Show S01E09 C.mkv", "Show S01E10 B.mkv", "Show S02E01 A.mkv", "Apple.mkv", "Zoo.mkv"),
            WatchFiles.ordered(names.map(::File)).map { it.name },
        )
    }

    @Test
    fun aVideoGoesOnWhereItStoppedUnlessItHardlyBeganOrReachedItsCredits() {
        val length = 23 * 60_000L
        assertEquals(0L, WatchSpot(9_000, length, 0).resumeMs)
        assertEquals(600_000L, WatchSpot(600_000, length, 0).resumeMs)
        assertEquals(0L, WatchSpot(length - 48_000, length, 0).resumeMs)
        assertEquals(length - 120_000, WatchSpot(length - 120_000, length, 0).resumeMs)
        assertEquals(0L, WatchSpot(length, length, 0).resumeMs)
    }

    @Test
    fun aSpotSurvivesBeingStored() {
        val spot = WatchSpot(1_100_000, 1_392_000, 5)
        assertEquals(spot, WatchSpot.decode(spot.encode()))
        assertNull(WatchSpot.decode(null))
        assertNull(WatchSpot.decode("12,x,3"))
    }

    @Test
    fun aHeldDirectionSpeedsUp() {
        assertEquals(10_000L, watchStepMs(0))
        assertEquals(0L, watchStepMs(1))
        assertEquals(10_000L, watchStepMs(4))
        assertEquals(30_000L, watchStepMs(40))
    }

    @Test
    fun theVolumeKeysStayAndroids() {
        assertNull(watchKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(WatchKey.TOGGLE, watchKey(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(WatchKey.CLOSE, watchKey(KeyEvent.KEYCODE_BACK))
        assertEquals(WatchKey.OTHER, watchKey(KeyEvent.KEYCODE_BUTTON_L2))
    }
}
