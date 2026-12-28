package com.droiddeck.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class GameSpaceGamesTest {
    class GameSpace : ContentProvider() {
        val games = mutableListOf<ContentValues>()
        val removed = mutableListOf<String>()
        val notified = mutableListOf<Boolean>()
        var stuck = false

        private fun changed(uri: Uri) { if (uri.path == "/appadd") notified += uri.getQueryParameter("notify") == "true" }
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            assertEquals("component=?", selection)
            val rows = MatrixCursor(projection!!)
            games.filter { it.getAsString("component") == args!![0] }.forEach { g -> rows.addRow(projection.map { g.get(it) }) }
            return rows
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            if (!stuck) games += ContentValues(values)
            changed(uri)
            return null
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
            if (!stuck) games.filter { it.getAsString("component") == args!![0] }.forEach { it.putAll(values) }
            changed(uri)
            return 0
        }
        override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
            assertEquals("/user_remove", uri.path)
            removed.remove(args!![0])
            return 0
        }
    }

    private val context = RuntimeEnvironment.getApplication()
    private val recomp = HomeApp.LaunchableApp("Recomp", "io.example.recomp", "io.example.recomp.MainActivity", null)
    private val component = "io.example.recomp,io.example.recomp.MainActivity"

    private fun gameSpace(): GameSpace {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "cn.nubia.gamelauncher" })
        return Robolectric.buildContentProvider(GameSpace::class.java).create("cn.nubia.gamelauncher.db.AppAddProvider").get()
    }

    @Test fun aNewGameGetsOneEntryGameSpaceCanShow() {
        val space = gameSpace()
        space.removed += component
        assertEquals(false, GameSpaceGames.listed(context, recomp))
        assertTrue(GameSpaceGames.write(context, recomp, true))
        assertTrue(GameSpaceGames.write(context, recomp, true))
        val entry = space.games.single()
        assertEquals(component, entry.getAsString("component"))
        assertEquals("Recomp", entry.getAsString("gamename"))
        assertEquals(1, entry.getAsInteger("isAdd"))
        assertFalse("Game Space numbers its entries", entry.containsKey("_id"))
        assertEquals(emptyList<String>(), space.removed)
        assertEquals(listOf(true), space.notified)
        assertEquals(true, GameSpaceGames.listed(context, recomp))
    }

    @Test fun takingAGameOutKeepsItsEntryAndTheOthers() {
        val space = gameSpace()
        val other = recomp.copy(packageName = "io.example.other")
        GameSpaceGames.write(context, recomp, true)
        GameSpaceGames.write(context, other, true)
        space.games.first().put("autoOpenFan", 0)
        assertTrue(GameSpaceGames.write(context, recomp, false))
        assertEquals(false, GameSpaceGames.listed(context, recomp))
        assertEquals(true, GameSpaceGames.listed(context, other))
        assertTrue(GameSpaceGames.write(context, recomp, true))
        assertEquals(2, space.games.size)
        assertEquals(0, space.games.first().getAsInteger("autoOpenFan"))
    }

    @Test fun aChangeGameSpaceDropsIsReported() {
        gameSpace().stuck = true
        assertFalse(GameSpaceGames.write(context, recomp, true))
    }

    @Test fun nothingIsOfferedWithoutGameSpaceOrForAWorkApp() {
        assertNull(GameSpaceGames.listed(context, recomp))
        gameSpace()
        assertNull(GameSpaceGames.listed(context, recomp.copy(userSerial = 10L)))
    }
}
