package com.droiddeck.launcher.playback

import android.content.Context
import android.os.Environment
import java.io.File
import org.json.JSONArray

/** Where the Watch page looks for videos: Movies, until the user says otherwise. A folder on an unplugged drive stays in the list. */
internal object WatchFolders {
    private const val KEY = "folders"

    private fun prefs(context: Context) = context.getSharedPreferences("watch_folders", Context.MODE_PRIVATE)

    fun of(context: Context): List<File> = prefs(context).getString(KEY, null)?.let(::decode)
        ?: listOf(File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_MOVIES))

    fun chosen(context: Context): Boolean = prefs(context).contains(KEY)

    fun add(context: Context, folder: File) = set(context, (of(context) + folder).distinct())

    fun remove(context: Context, folder: File) = set(context, of(context) - folder)

    private fun set(context: Context, folders: List<File>) =
        prefs(context).edit().putString(KEY, JSONArray(folders.map { it.path }).toString()).apply()

    private fun decode(text: String): List<File>? = runCatching {
        JSONArray(text).let { paths -> List(paths.length()) { File(paths.getString(it)) } }
    }.getOrNull()

    /** "Movies" or "Download/Shows" on the phone, "Drive: Shows" elsewhere. */
    fun label(folder: File): String {
        val phone = Environment.getExternalStorageDirectory().path
        val path = folder.path
        return when {
            path == phone -> "Phone"
            path.startsWith("$phone/") -> path.removePrefix("$phone/")
            path.startsWith("/storage/") -> path.removePrefix("/storage/").substringAfter('/', "").let { if (it.isEmpty()) "Drive" else "Drive: $it" }
            else -> folder.name
        }
    }
}
