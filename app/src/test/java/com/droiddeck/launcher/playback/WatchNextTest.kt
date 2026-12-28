package com.droiddeck.launcher.playback

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchNextTest {
    @get:Rule val folder = TemporaryFolder()

    private fun bytes(value: Long, count: Int) = ByteArray(count) { (value shr 8 * (count - 1 - it)).toByte() }

    private fun element(id: Long, body: ByteArray): ByteArray {
        val name = bytes(id, (64 - id.countLeadingZeroBits() + 7) / 8)
        return name + bytes(body.size.toLong() or (1L shl 28), 4) + body
    }

    private fun join(vararg parts: ByteArray) = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()

    private fun chapters(vararg seconds: Long) = element(0x1043A770, element(0x45B9, join(
        *seconds.map { element(0xB6, join(element(0x73C4, bytes(1, 1)), element(0x91, bytes(it * 1_000_000_000, 8)))) }.toTypedArray(),
    )))

    private fun video(vararg parts: ByteArray): File =
        folder.newFile().apply { writeBytes(join(element(0x1A45DFA3, ByteArray(5)), element(0x18538067, join(*parts)))) }

    @Test
    fun chaptersAreReadBeforeTheVideoOrAfterIt() {
        val info = element(0x1549A966, ByteArray(75))
        val cluster = element(0x1F43B675, ByteArray(300))
        assertEquals(listOf(0L, 90_000L, 1_373_000L), WatchChapters.starts(video(info, chapters(0, 90, 1373), cluster)))
        fun seek(position: Long) = element(0x114D9B74, element(0x4DBB, join(element(0x53AB, bytes(0x1043A770, 4)), element(0x53AC, bytes(position, 4)))))
        val position = (seek(0).size + info.size + cluster.size).toLong()
        assertEquals(listOf(0L, 60_000L), WatchChapters.starts(video(seek(position), info, cluster, chapters(0, 60))))
        assertEquals(emptyList<Long>(), WatchChapters.starts(video(info, cluster)))
    }

    @Test
    fun aFileThatIsNotMatroskaHasNoCredits() {
        assertNull(WatchChapters.credits(folder.newFile().apply { writeBytes(ByteArray(64) { it.toByte() }) }, 1_400_000))
        assertNull(WatchChapters.credits(folder.newFile(), 1_400_000))
        assertNull(WatchChapters.credits(File(folder.root, "gone.mkv"), 1_400_000))
    }

    @Test
    fun onlyAShortLastChapterIsTheCredits() {
        assertEquals(1_373_000L, WatchChapters.credits(listOf(0L, 90_000L, 1_373_000L), 1_420_533))
        assertNull(WatchChapters.credits(listOf(0L, 90_000L, 1_000_000L), 1_420_533))
        assertNull(WatchChapters.credits(listOf(0L, 1_418_000L), 1_420_533))
        assertNull(WatchChapters.credits(listOf(0L), 60_000))
        assertNull(WatchChapters.credits(emptyList(), 1_420_533))
    }

    @Test
    fun theNextEpisodeCountsDownFromTheCredits() {
        val next = WatchNextUp("a", 100_000, 147_000)
        assertNull(next.left(99_900))
        assertEquals(15_000L, next.left(100_100))
        assertEquals(5_000L, next.left(110_100))
        assertEquals(5_000L, next.left(110_100))
        assertEquals(0L, next.left(116_000))
    }

    @Test
    fun anEpisodeLeftInItsCreditsHasBeenWatched() {
        val next = WatchNextUp("a", 1_300_000, 1_420_000)
        assertEquals(1_299_000L, next.spot(1_299_000))
        assertEquals(1_420_000L, next.spot(1_300_000))
    }

    @Test
    fun goingBackStartsTheCountAgainAndSkippingAheadDoesNotEndIt() {
        val next = WatchNextUp("a", 100_000, 147_000)
        assertEquals(15_000L, next.left(120_000))
        assertEquals(15_000L, next.left(110_000))
        assertNull(next.left(90_000))
        assertEquals(7_000L, next.left(140_000))
        next.declined = true
        assertNull(next.left(141_000))
    }
}
