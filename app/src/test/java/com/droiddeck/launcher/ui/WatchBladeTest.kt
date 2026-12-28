package com.droiddeck.launcher.ui

import com.droiddeck.launcher.playback.WatchRow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBladeTest {
    @Test
    fun thePageOpensOnWhatPlaysThenOnTheLastShow() {
        val keys = listOf("show:avatar", "show:korra", "app:tube")
        assertEquals("app:tube", watchLanding(listOf("app:tube"), "show:korra", keys))
        assertEquals("show:korra", watchLanding(listOf("app:gone"), "show:korra", keys))
        assertEquals("show:avatar", watchLanding(emptyList(), "show:gone", keys))
        assertNull(watchLanding(emptyList(), null, emptyList()))
    }

    @Test
    fun timeLeftIsSpelledOut() {
        assertEquals("Less than a minute left", timeLeft(20_000))
        assertEquals("ONE minute left", timeLeft(60_000))
        assertEquals("FIVE minutes left", timeLeft(5 * 60_000 + 10_000))
        assertEquals("ONE hour left", timeLeft(60 * 60_000))
        assertEquals("ONE hour TWELVE minutes left", timeLeft(72 * 60_000))
    }

    @Test
    fun episodeNumbersAreSpelledUpToNinetyNine() {
        assertEquals(listOf("EIGHT", "TWENTY", "TWENTY ONE", "EIGHTY FIVE", "104"), listOf(8, 20, 21, 85, 104).map(::spelled))
    }

    @Test
    fun aShowGoesByItsShortNameUnlessAnotherSharesIt() {
        val all = listOf("Avatar - The Last Airbender", "Batman", "X-Men: Evolution", "X-Men T.A.S")
        assertEquals(listOf("Avatar", "Batman", "X-Men", "X-Men T.A.S"), all.map { showLabel(it, all) })
        val twins = listOf("Avatar - The Last Airbender", "Avatar - The Legend of Korra")
        assertEquals(twins, twins.map { showLabel(it, twins) })
    }

    @Test
    fun anAppGoesByItsNameWithoutItsStore() {
        assertEquals(listOf("SmartTube", "YT Music", "F-Droid"), listOf("SmartTube F-Droid", "YT Music", "F-Droid").map(::appWord))
    }

    @Test
    fun theListRemembersItsLineInEveryFolder() {
        val folders = listOf("Avatar", "Films").map { WatchRow(File("/Movies/$it"), true, File("/Movies/$it/a.mkv")) }
        val films = listOf("Heat.mkv", "Ran.mkv").map { File("/Movies/Films/$it") }.map { WatchRow(it, false, it) }
        val browse = WatchBrowse()
        assertFalse(browse.up())
        browse.enter(null)
        browse.show(null, folders)
        assertFalse(browse.select(-1))
        assertTrue(browse.select(1))
        browse.enter(folders[1].file)
        assertNull(browse.row)
        browse.show(null, folders)
        assertNull(browse.row)
        browse.show(folders[1].file, films)
        assertEquals(films[0], browse.row)
        assertTrue(browse.up())
        browse.show(null, folders)
        assertEquals(folders[1], browse.row)
        browse.show(null, folders.take(1))
        assertEquals(folders[0], browse.row)
        assertTrue(browse.up())
        assertFalse(browse.open)
    }

    @Test
    fun theListStartsOverWhenItsFoldersChange() {
        val browse = WatchBrowse()
        browse.restart(File("/Movies"))
        assertFalse(browse.open)
        browse.enter(File("/Movies"))
        browse.enter(File("/Movies/Films"))
        browse.restart(null)
        assertTrue(browse.open)
        assertNull(browse.folder)
        assertNull(browse.rows)
        assertTrue(browse.up())
        assertFalse(browse.open)
    }
}
