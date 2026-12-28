package com.droiddeck.launcher.playback

import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.Dispatchers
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

/** The shows on the phone: each folder in Movies that holds numbered episodes, in its season folders or directly. */
internal object WatchLibrary {
    private const val SEASON_DEPTH = 3

    var shows by mutableStateOf<List<WatchShow>>(emptyList())
        private set

    suspend fun refresh() {
        val found = withContext(Dispatchers.IO) { find(File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_MOVIES)) }
        if (found != shows) shows = found
    }

    fun find(root: File): List<WatchShow> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { folder ->
            val videos = folder.walkTopDown().maxDepth(SEASON_DEPTH).onEnter { !it.name.startsWith(".") }
                .filter { it.isFile && WatchFiles.isVideo(it) }.toList()
            if (videos.none { WatchFiles.parse(it.name).first != null }) null else WatchShow(folder, WatchFiles.ordered(videos))
        }
        .sortedBy { it.name.lowercase() }
}
