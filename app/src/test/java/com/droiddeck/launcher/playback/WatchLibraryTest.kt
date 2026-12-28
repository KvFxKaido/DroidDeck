package com.droiddeck.launcher.playback

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchLibraryTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(path: String) = File(folder.root, path).apply { parentFile?.mkdirs(); createNewFile() }

    @Test
    fun aShowIsAFolderWithNumberedEpisodesAcrossItsSeasons() {
        file("Avatar/Book Two/Avatar - S02E01 - The Avatar State.mkv")
        file("Avatar/Book One/Avatar - S01E02 - The Avatar Returns.mkv")
        file("Avatar/Book One/Avatar - S01E01 - The Boy in the Iceberg.mkv")
        file("Avatar/Book One/notes.txt")
        file("Batman/Batman S01E01 On Leather Wings.mkv")
        file("Instagram/VID_20261201.mp4")
        file(".thumbnails/Show S01E01.mkv")
        file("Holiday.mp4")
        val found = WatchLibrary.scan(listOf(folder.root))
        val shows = found.shows
        assertEquals(listOf("Avatar", "Batman"), shows.map { it.name })
        assertEquals(
            listOf("The Boy in the Iceberg", "The Avatar Returns", "The Avatar State"),
            shows.first().episodes.map { WatchFiles.parse(it.name).title },
        )
        assertEquals(setOf("VID_20261201.mp4", "Holiday.mp4"), found.loose.map { it.name }.toSet())
        assertEquals(emptyList<WatchShow>(), WatchLibrary.scan(listOf(File(folder.root, "missing"))).shows)
    }

    @Test
    fun aShowSpreadOverTwoFoldersIsOne() {
        val first = file("phone/Avatar/Avatar - S01E01 - The Boy in the Iceberg.mkv")
        file("drive/avatar/Avatar - S01E01 - The Boy in the Iceberg.mkv")
        val second = file("drive/avatar/Avatar - S02E01 - The Avatar State.mkv")
        val found = WatchLibrary.scan(listOf(File(folder.root, "phone"), File(folder.root, "drive")))
        assertEquals(listOf(WatchShow(File(folder.root, "phone/Avatar"), listOf(first, second))), found.shows)
        assertEquals(emptyList<File>(), found.loose)
    }

    @Test
    fun theFolderChosenCanBeTheShowItself() {
        file("Batman/Season 1/Batman The Animated Series S01E01 On Leather Wings.mkv")
        file("Batman/Season 2/Batman The Animated Series S02E01 Sideshow.mkv")
        val batman = File(folder.root, "Batman")
        assertEquals(listOf(batman), WatchLibrary.scan(listOf(batman)).shows.map { it.folder })
        assertEquals(listOf("Batman"), WatchLibrary.scan(listOf(folder.root)).shows.map { it.name })
    }

    @Test
    fun theListLeadsToVideosOnly() {
        file("Avatar/Book Two/Avatar - S02E01 - The Avatar State.mkv")
        file("Avatar/Book Three/Avatar - S03E01 - The Awakening.mkv")
        val one = file("Avatar/Book One/Avatar - S01E01 - The Boy in the Iceberg.mkv")
        file("Papers/notes.txt")
        file(".hidden/x.mkv")
        val film = file("Holiday.mp4")
        file("readme.txt")
        val avatar = File(folder.root, "Avatar")
        assertEquals(listOf(WatchRow(avatar, true, one), WatchRow(film, false, film)), WatchLibrary.rows(folder.root))
        assertEquals(listOf("Book One", "Book Two", "Book Three"), WatchLibrary.rows(avatar).map { it.file.name })
        assertEquals(listOf(null, one), WatchLibrary.top(listOf(File(folder.root, "gone"), avatar)).map { it.peek })
    }

    @Test
    fun aFilmPlaysAloneAndAnEpisodeWithItsShow() {
        val files = listOf("Heat.mkv", "Show S01E02.mkv", "Show S01E01.mkv", "Other S01E01.mkv").map(::File)
        assertEquals(listOf(files[0]), WatchFiles.run(files[0], files))
        assertEquals(listOf(files[2], files[1]), WatchFiles.run(files[1], files))
        assertEquals("Big Buck Bunny 2008", WatchFiles.title("Big.Buck.Bunny.2008.1080p.x264.mkv"))
        assertEquals("Holiday 2025", WatchFiles.title("Holiday 2025.mp4"))
        assertEquals("Test Film 2026", WatchFiles.parse("Test.Film.2026.1080p.x264.mkv").title)
    }

    @Test
    fun aShowGoesOnWhereItWasLastWatched() {
        val episodes = (1..3).map { File("/Movies/Show/Show S01E0$it.mkv") }
        val show = WatchShow(File("/Movies/Show"), episodes)
        val length = 1_400_000L
        fun now(vararg spots: Pair<Int, WatchSpot>) = show.now { file -> spots.toMap()[episodes.indexOf(file)] }

        assertEquals(WatchNow(episodes[0], null, 0L), now())
        val half = WatchSpot(700_000L, length, 20L)
        assertEquals(WatchNow(episodes[1], half, 20L), now(0 to WatchSpot(length, length, 10L), 1 to half))
        val done = WatchSpot(length, length, 30L)
        assertEquals(WatchNow(episodes[2], null, 30L), now(1 to done))
        assertEquals(WatchNow(episodes[1], half, 30L), now(0 to done, 1 to half))
        assertEquals(0L, now(2 to done).resumeMs)
        assertEquals(episodes[2], now(2 to done).file)
    }

    @Test
    fun aFadeToBlackHasNoDetail() {
        assertEquals(0f, WatchFrames.detail(IntArray(100)), 0.01f)
        assertTrue(WatchFrames.detail(IntArray(100) { if (it % 2 == 0) 0xFFFFFF else 0 }) > WatchFrames.ENOUGH_DETAIL)
    }
}
