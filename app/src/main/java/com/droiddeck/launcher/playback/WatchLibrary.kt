package com.droiddeck.launcher.playback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class WatchShow(val folder: File, val episodes: List<File>) {
    val name: String get() = folder.name

    /** The episode to go on with, and how the last one watched was left. */
    fun now(spotOf: (File) -> WatchSpot?): WatchNow {
        val (last, spot) = episodes.mapNotNull { file -> spotOf(file)?.let { file to it } }.maxByOrNull { it.second.at }
            ?: return WatchNow(episodes.first(), null, 0L)
        if (!spot.finished) return WatchNow(last, spot, spot.at)
        val next = episodes.getOrNull(episodes.indexOf(last) + 1) ?: return WatchNow(last, spot, spot.at)
        return WatchNow(next, spotOf(next), spot.at)
    }
}

/** [watchedAt] is when the show was last watched, or 0. */
internal data class WatchNow(val file: File, val spot: WatchSpot?, val watchedAt: Long) {
    val resumeMs: Long get() = spot?.resumeMs ?: 0L
}

/** A line of the video list. [peek] is the video whose picture stands for it: the video itself, or the first one in the folder. */
internal data class WatchRow(val file: File, val isFolder: Boolean, val peek: File?)

/** [loose] are the videos that belong to no show, newest first. */
internal class WatchScan(val shows: List<WatchShow>, val loose: List<File>)

/** The videos in [WatchFolders]. A folder with numbered episodes, in its season folders or directly, is a show. */
internal object WatchLibrary {
    private const val DEPTH = 4
    private val one = Mutex()

    var folders by mutableStateOf<List<File>>(emptyList())
        private set
    var shows by mutableStateOf<List<WatchShow>>(emptyList())
        private set
    var loose by mutableStateOf<List<File>>(emptyList())
        private set

    /** Changes with every [refresh], for lists that read the folders themselves. */
    var version by mutableIntStateOf(0)
        private set

    suspend fun refresh(context: Context) = one.withLock {
        val from = WatchFolders.of(context)
        val found = withContext(Dispatchers.IO) { scan(from) }
        folders = from
        if (found.shows != shows) shows = found.shows
        if (found.loose != loose) loose = found.loose
        version++
    }

    fun scan(folders: List<File>): WatchScan {
        val all = folders.map { root -> root to root.walkTopDown().maxDepth(DEPTH).onEnter { it == root || visible(it) }.filter { WatchFiles.isVideo(it) && it.isFile }.toList() }
        val found = all.flatMap { (root, videos) -> showsIn(root, videos) }
        val taken = found.flatMapTo(HashSet()) { it.episodes }
        // One show can be spread over the phone and a drive.
        val shows = found.groupBy { it.name.lowercase() }.values.map { parts ->
            WatchShow(parts.first().folder, WatchFiles.ordered(parts.flatMap { it.episodes }.distinctBy { it.name.lowercase() }))
        }.sortedBy { it.name.lowercase() }
        val loose = all.flatMap { it.second }.distinct().filter { it !in taken }.map { it to it.lastModified() }.sortedByDescending { it.second }.map { it.first }
        return WatchScan(shows, loose)
    }

    private fun showsIn(root: File, videos: List<File>): List<WatchShow> {
        val names = videos.map { WatchFiles.parse(it.name) }.filter { it.first != null }.map { it.show }
        if (names.isNotEmpty() && names.all { it != null && sameShow(it, root.name) }) return listOf(WatchShow(root, WatchFiles.ordered(videos)))
        return videos.groupBy { it.toRelativeString(root).substringBefore('/', "") }.filterKeys { it.isNotEmpty() }
            .filterValues { files -> files.any { WatchFiles.parse(it.name).first != null } }
            .map { (name, files) -> WatchShow(File(root, name), WatchFiles.ordered(files)) }
    }

    /** Whether the folder chosen is one show's own, such as "Batman" with "Batman The Animated Series S01E01" in it. */
    private fun sameShow(show: String, folder: String): Boolean {
        val a = show.lowercase().filter(Char::isLetterOrDigit)
        val b = folder.lowercase().filter(Char::isLetterOrDigit)
        return minOf(a.length, b.length) >= 3 && (a.startsWith(b) || b.startsWith(a))
    }

    private fun visible(file: File) = !file.name.startsWith(".") && file.name != "Android"

    /** Folders that lead to a video, then videos. */
    fun rows(folder: File): List<WatchRow> {
        val inside = folder.listFiles().orEmpty().filter(::visible)
        val videos = inside.filter { WatchFiles.isVideo(it) && it.isFile }
        val folders = inside.filter { it.isDirectory }.mapNotNull { dir -> firstIn(dir, DEPTH - 1)?.let { WatchRow(dir, true, it) } }
        val seasons = folders.map { WatchFiles.parse(it.peek!!.name) }
        val ofOneShow = seasons.isNotEmpty() && seasons.all { it.season != null } && seasons.distinctBy { it.show?.lowercase() }.size == 1
        return folders.sortedWith(compareBy({ if (ofOneShow) WatchFiles.parse(it.peek!!.name).season else 0 }, { it.file.name.lowercase() })) +
            WatchFiles.ordered(videos).map { WatchRow(it, false, it) }
    }

    fun top(folders: List<File>): List<WatchRow> = folders.map { WatchRow(it, true, firstIn(it, DEPTH - 1)) }

    private fun firstIn(folder: File, depth: Int): File? {
        val inside = folder.listFiles().orEmpty().filter(::visible)
        val video = WatchFiles.ordered(inside.filter { WatchFiles.isVideo(it) && it.isFile }).firstOrNull()
        return video ?: if (depth == 0) null else inside.filter { it.isDirectory }.sortedBy { it.name.lowercase() }.firstNotNullOfOrNull { firstIn(it, depth - 1) }
    }
}
