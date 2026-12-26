package com.droiddeck.launcher.ui

import com.droiddeck.launcher.core.NowPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashboardMusicTest {
    @Test fun titlesLoseTheirGuests() {
        assertEquals("WORTH SOMETHING", songTitle("WORTH SOMETHING (feat. Someone, Else)"))
        assertEquals("Song (Remix)", songTitle("Song [ft. A] (Remix)"))
        assertEquals("Song", songTitle("Song feat. A & B"))
        assertEquals("Defeat. The End", songTitle("Defeat. The End"))
        assertEquals("(feat. A)", songTitle("(feat. A)"))
    }

    @Test fun whatPlaysIsShownAndAPauseKeepsIt() {
        assertNull(musicSource(null, null, MusicSource.APP))
        assertEquals(MusicSource.APP, musicSource(false, true, MusicSource.SOUNDTRACK))
        assertEquals(MusicSource.APP, musicSource(false, false, MusicSource.APP))
        assertEquals(MusicSource.SOUNDTRACK, musicSource(false, false, null))
        assertEquals(MusicSource.SOUNDTRACK, musicSource(true, true, MusicSource.APP))
        assertEquals(MusicSource.SOUNDTRACK, musicSource(false, null, MusicSource.APP))
    }

    @Test fun downReachesTheButtonsAndEveryEdgeLeadsOut() {
        fun step(at: MusicControl?, direction: ShelfCommand) = musicStep(at, direction).let { if (it.leaves) "out" else it.control?.name ?: "title" }
        assertEquals("TOGGLE", step(null, ShelfCommand.DOWN))
        for (direction in listOf(ShelfCommand.UP, ShelfCommand.LEFT, ShelfCommand.RIGHT)) assertEquals("out", step(null, direction))
        assertEquals("PREVIOUS", step(MusicControl.TOGGLE, ShelfCommand.LEFT))
        assertEquals("NEXT", step(MusicControl.TOGGLE, ShelfCommand.RIGHT))
        for (control in MusicControl.entries) {
            assertEquals("title", step(control, ShelfCommand.UP))
            assertEquals("out", step(control, ShelfCommand.DOWN))
        }
        assertEquals("out", step(MusicControl.PREVIOUS, ShelfCommand.LEFT))
        assertEquals("out", step(MusicControl.NEXT, ShelfCommand.RIGHT))
    }

    @Test fun albumArtIsSquareAndVideoPicturesAreWide() {
        assertEquals(1f, coverAspect(576f, 576f))
        assertEquals(16f / 9f, coverAspect(480f, 360f))
        assertEquals(16f / 9f, coverAspect(1280f, 720f))
        assertEquals(1f, coverAspect(Float.NaN, Float.NaN))
    }

    @Test fun aTrackIsReadAndItsPositionRunsOn() {
        val track = NowPlaying.parseTrack("S\tapp\t1\t200000\tTitle\tArtist\t10000\t5000\t1.0") { it }!!
        assertEquals("Title" to "Artist", track.title to track.artist)
        assertEquals(12_000L, track.position(7_000))
        assertEquals(200_000L, track.position(900_000))
        assertEquals(10_000L, track.copy(speed = 0f).position(900_000))
        assertNull(NowPlaying.parseTrack("S\tapp\t1") { it })
    }
}
