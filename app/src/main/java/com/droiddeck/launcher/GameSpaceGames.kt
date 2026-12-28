package com.droiddeck.launcher

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.core.RedmagicPerformance

/** Adds Android apps to RedMagic's Game Space, whose own screen for it is only reachable from inside Game Space. */
object GameSpaceGames {
    private const val PROVIDER = "content://cn.nubia.gamelauncher.db.AppAddProvider"
    private const val COVER = "android.resource://cn.nubia.gamelauncher/mipmap/wallpaper_0"
    private const val MATCH = "component=?"
    private val GAMES = Uri.parse("$PROVIDER/appadd")

    // An open Game Space only reads the list again for "notify=true".
    private val GAMES_NOTIFY = Uri.parse("$PROVIDER/appadd?notify=true")
    private val USER_REMOVED = Uri.parse("$PROVIDER/user_remove?notify=false")

    /** Goes up when the list was changed from here, as Game Space's games count as games in the Library. */
    var revision by mutableIntStateOf(0)
        private set

    private fun id(app: HomeApp.LaunchableApp) = "${app.packageName},${app.className}"

    /** Null when there is no Game Space, its list cannot be read, or it cannot hold the app. Call off the UI thread. */
    fun listed(context: Context, app: HomeApp.LaunchableApp): Boolean? =
        if (app.work || !HomeApp.hasGameSpace(context)) null else runCatching { row(context, id(app)) ?: false }.getOrNull()

    /** Whether Game Space holds any screen of [pkg]. Call off the UI thread. */
    fun hasPackage(context: Context, pkg: String): Boolean = runCatching {
        context.contentResolver.query(GAMES, arrayOf("component", "isAdd"), null, null, null)?.use { rows ->
            var found = false
            while (!found && rows.moveToNext()) found = rows.getInt(1) == 1 && rows.getString(0)?.startsWith("$pkg,") == true
            found
        }
    }.getOrNull() ?: false

    /** The entry's `isAdd`, or null without an entry. */
    private fun row(context: Context, component: String): Boolean? {
        val rows = context.contentResolver.query(GAMES, arrayOf("isAdd"), MATCH, arrayOf(component), null) ?: error("no list")
        return rows.use { if (it.moveToFirst()) it.getInt(0) == 1 else null }
    }

    /** False when Game Space did not take the change. Call off the UI thread. */
    internal fun write(context: Context, app: HomeApp.LaunchableApp, on: Boolean): Boolean = runCatching {
        val component = id(app)
        val resolver = context.contentResolver
        val before = row(context, component)
        if (on) runCatching { resolver.delete(USER_REMOVED, MATCH, arrayOf(component)) }
        when {
            before == on || (before == null && !on) -> Unit
            before != null -> resolver.update(GAMES_NOTIFY, ContentValues().apply { put("isAdd", if (on) 1 else 0) }, MATCH, arrayOf(component))
            else -> resolver.insert(GAMES_NOTIFY, ContentValues().apply {
                put("component", component)
                put("gamename", app.label)
                put("isAdd", 1)
                put("isGame", 1)
                put("urlType", "net")
                put("imageUrl", COVER)
                put("middleImageUrl", COVER)
                put("lastStartTime", 0L)
                put("lastUpdateUrlTime", 0L)
            })
        }
        (row(context, component) ?: false) == on
    }.onFailure { Log.w("GameSpaceGames", "game space list", it) }.getOrDefault(false)

    fun set(context: Context, app: HomeApp.LaunchableApp, on: Boolean) {
        val ctx = context.applicationContext
        Thread({
            val done = write(ctx, app, on)
            if (done && on) RedmagicPerformance.addApp(ctx, app.packageName)
            val message = when {
                !done -> R.string.game_space_failed
                on -> R.string.game_space_added
                else -> R.string.game_space_removed
            }
            Handler(Looper.getMainLooper()).post {
                revision++
                Toast.makeText(ctx, ctx.getString(message, app.label), Toast.LENGTH_SHORT).show()
            }
        }, "game-space-games").start()
    }
}
