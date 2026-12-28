package com.droiddeck.launcher.playback

import java.io.File
import java.io.RandomAccessFile

/** When the next episode is offered and played. It goes by the video's own time, so a pause holds the countdown. */
internal class WatchNextUp(val path: String, private val creditsMs: Long, private val lengthMs: Long) {
    private var since: Long? = null

    /** The user would rather see the credits. */
    var declined = false

    /** What to keep as the spot: an episode left in its credits has been watched, however long they are. */
    fun spot(positionMs: Long): Long = if (positionMs >= creditsMs) lengthMs else positionMs

    /** How long until the next episode plays, or null while it is not offered. */
    fun left(positionMs: Long): Long? {
        if (declined || positionMs < creditsMs) {
            since = null
            return null
        }
        val from = minOf(since ?: positionMs, positionMs).also { since = it }
        return (minOf(from + COUNT_MS, lengthMs) - positionMs).coerceAtLeast(0)
    }

    companion object {
        const val COUNT_MS = 15_000L
    }
}

/** Chapter marks of Matroska files, which Media3 does not pass on. */
internal object WatchChapters {
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CLUSTER = 0x1F43B675L
    private const val CHAPTERS = 0x1043A770L
    private const val EDITION = 0x45B9L
    private const val CHAPTER = 0xB6L
    private const val START = 0x91L
    private const val MOST_BYTES = 1L shl 20

    /** Where the credits begin: the last chapter, when it is as short as credits are. */
    fun credits(file: File, lengthMs: Long): Long? = credits(runCatching { starts(file) }.getOrDefault(emptyList()), lengthMs)

    fun credits(starts: List<Long>, lengthMs: Long): Long? =
        starts.maxOrNull()?.takeIf { starts.size > 1 && lengthMs - it in 10_000L..150_000L && it > lengthMs * 3 / 4 }

    fun starts(file: File): List<Long> = RandomAccessFile(file, "r").use { it.chapters() }

    private class Element(val id: Long, val start: Long, val size: Long) {
        val end get() = start + size
    }

    private fun RandomAccessFile.chapters(): List<Long> {
        var top = element(0) ?: return emptyList()
        while (top.id != SEGMENT) top = element(top.end) ?: return emptyList()
        var elsewhere: Long? = null
        var at = top.start
        while (true) {
            val part = element(at) ?: break
            when (part.id) {
                CHAPTERS -> return times(part)
                SEEK_HEAD -> children(part).filter { it.id == SEEK }.map { children(it) }.forEach { seek ->
                    if (seek.firstOrNull { it.id == SEEK_ID }?.let { number(it) } == CHAPTERS) elsewhere = seek.firstOrNull { it.id == SEEK_POSITION }?.let { number(it) }
                }
                CLUSTER -> break
            }
            at = part.end
        }
        return elsewhere?.let { element(top.start + it) }?.takeIf { it.id == CHAPTERS }?.let { times(it) }.orEmpty()
    }

    private fun RandomAccessFile.times(chapters: Element): List<Long> =
        children(chapters).filter { it.id == EDITION }.take(1).flatMap { children(it) }.filter { it.id == CHAPTER }
            .mapNotNull { chapter -> children(chapter).firstOrNull { it.id == START }?.let { number(it) / 1_000_000 } }

    private fun RandomAccessFile.children(parent: Element): List<Element> {
        if (parent.size > MOST_BYTES) return emptyList()
        return generateSequence(element(parent.start)) { element(it.end) }.takeWhile { it.end <= parent.end }.toList()
    }

    private fun RandomAccessFile.number(element: Element): Long {
        seek(element.start)
        return (0 until element.size.coerceAtMost(8)).fold(0L) { value, _ -> value shl 8 or readUnsignedByte().toLong() }
    }

    private fun RandomAccessFile.element(at: Long): Element? {
        if (at < 0 || at >= length()) return null
        seek(at)
        val id = variable(marker = true) ?: return null
        val size = variable(marker = false) ?: return null
        return Element(id, filePointer, size)
    }

    private fun RandomAccessFile.variable(marker: Boolean): Long? {
        val first = read()
        if (first <= 0) return null
        val more = Integer.numberOfLeadingZeros(first) - 24
        var value = (if (marker) first else first and (0x7F shr more)).toLong()
        repeat(more) {
            val next = read()
            if (next < 0) return null
            value = value shl 8 or next.toLong()
        }
        // A size of only ones means the element runs to the end of the file.
        return if (!marker && value == (1L shl 7 * (more + 1)) - 1) length() - filePointer else value
    }
}
