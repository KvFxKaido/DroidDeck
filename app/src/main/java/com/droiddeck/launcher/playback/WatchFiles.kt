package com.droiddeck.launcher.playback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.files.FileKind
import com.droiddeck.launcher.files.FileKinds
import java.io.File

internal data class WatchEpisode(val show: String?, val season: Int?, val first: Int?, val last: Int?, val title: String)

internal object WatchFiles {
    private val NUMBERED = Regex(
        """^(.*?)[\s._-]*\bS(\d{1,2})[\s._-]*E(\d{1,3})(?:(?:\s*[-&]\s*E|[-&])(\d{1,3})(?=[\s._-]|$))?[\s._-]*(.*)$""", RegexOption.IGNORE_CASE,
    )

    fun parse(name: String): WatchEpisode {
        val base = name.substringBeforeLast('.')
        val match = NUMBERED.find(base) ?: return WatchEpisode(null, null, null, null, title(name))
        val (show, season, first, last, title) = match.destructured
        return WatchEpisode(show.ifBlank { null }, season.toInt(), first.toInt(), (last.ifEmpty { first }).toInt(), title)
    }

    private val RELEASE = Regex("""[\s\[(]+(?:\d{3,4}[pi]|4k|uhd|blu-?ray|b[dr]rip|web-?dl|web-?rip|hdtv|dvd-?rip|[xh]\.?26[45]|hevc)\b.*$""", RegexOption.IGNORE_CASE)

    /** "Big.Buck.Bunny.2008.1080p.x264.mkv" is Big Buck Bunny 2008. */
    fun title(name: String): String {
        val base = name.substringBeforeLast('.')
        val spaced = if (' ' in base) base else base.replace(Regex("[._]+"), " ")
        return spaced.replace(RELEASE, "").trim().ifEmpty { base }
    }

    /** The episodes of the same show in [beside], or the video alone: a film does not run on into the next one. */
    fun run(file: File, beside: List<File>): List<File> {
        val episode = parse(file.name)
        if (episode.first == null) return listOf(file)
        return ordered(beside.filter { other -> parse(other.name).let { it.first != null && it.show.equals(episode.show, ignoreCase = true) } })
    }

    /** Seasons and episodes in number order. Files without numbers follow, by name. */
    fun ordered(files: List<File>): List<File> = files.map { it to parse(it.name) }
        .sortedWith(compareBy({ it.second.season ?: Int.MAX_VALUE }, { it.second.first ?: Int.MAX_VALUE }, { it.first.name.lowercase() }))
        .map { it.first }

    fun isVideo(file: File) = FileKinds.of(file.name) == FileKind.VIDEO && !file.name.startsWith(".")

    fun beside(file: File): List<File> {
        val files = file.parentFile?.listFiles { f -> f.isFile && isVideo(f) }?.toList().orEmpty()
        return if (file in files) ordered(files) else listOf(file)
    }
}

internal data class WatchSpot(val positionMs: Long, val durationMs: Long, val at: Long) {
    val finished get() = durationMs > 0 && positionMs >= durationMs - (durationMs / 20).coerceIn(30_000L, 300_000L)

    val begun get() = positionMs >= 10_000L

    /** Where to go on from: the start for a video barely begun, or stopped in its credits. */
    val resumeMs get() = if (!begun || finished) 0L else positionMs

    fun encode() = "$positionMs,$durationMs,$at"

    companion object {
        fun decode(text: String?): WatchSpot? = text?.split(',')?.mapNotNull { it.toLongOrNull() }
            ?.takeIf { it.size == 3 }?.let { WatchSpot(it[0], it[1], it[2]) }
    }
}

internal object WatchProgress {
    /** Changes with every [save], for screens that show a spot. */
    var version by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("watch_progress", Context.MODE_PRIVATE)

    fun of(context: Context, id: String): WatchSpot? = WatchSpot.decode(prefs(context).getString(id, null))?.takeIf { it.begun }

    fun save(context: Context, id: String, positionMs: Long, durationMs: Long) {
        val spot = WatchSpot(positionMs.coerceAtMost(durationMs), durationMs, System.currentTimeMillis())
        // An episode opened by mistake keeps its old spot, and the show stays on the one being watched.
        if (durationMs <= 0 || !spot.begun) return
        prefs(context).edit().putString(id, spot.encode()).apply()
        version++
    }
}
