package com.droiddeck.launcher.ui

import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.core.KustomFeed
import com.droiddeck.launcher.frontend.AndroidEmulators
import com.droiddeck.launcher.frontend.Library
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ShelfLaunchKeyTest {
    private fun game(source: String, storeId: String?) =
        Library.SteamGame(7, "Game", null, "/steam", source = source, storeId = storeId)

    private fun entry(game: Library.SteamGame, installed: Boolean) =
        LibraryEntry("app:7", game.source, "Renamed", game, null, installed)

    @Test fun pcGamesUseTheKeyTheirLaunchReports() {
        val steam = game(Library.SOURCE_STEAM, null)
        val epic = game("epic", "abc")
        assertEquals(steam.launchKey, shelfLaunchKey(entry(steam, true), listOf(steam)))
        assertEquals("epic:abc", shelfLaunchKey(entry(epic, true), listOf(epic)))
    }

    @Test fun aGameThatIsNotInstalledStartsNothing() {
        assertNull(shelfLaunchKey(entry(game(Library.SOURCE_STEAM, null), false), emptyList()))
    }

    @Test fun appsAndRomsUseTheKeyTheirLaunchReports() {
        val app = HomeApp.LaunchableApp("Lost Crown", "com.ubisoft.poplc", "Main", null)
        val appEntry = LibraryEntry("android:x", Library.SOURCE_ANDROID, "Lost Crown", null, null, installed = true, app = app)
        assertEquals(KustomFeed.appKey(app), shelfLaunchKey(appEntry, emptyList()))
        val rom = AndroidEmulators.Game(AndroidEmulators.systems.first { it.id == "ps2" }, "GT4", File("/roms/ps2/gt4.iso"))
        assertEquals(rom.key, shelfLaunchKey(romEntries(listOf(rom))[0], emptyList()))
    }

    @Test fun theLastGameIsFoundByItsKeyAndOlderRecordsByTheirTitle() {
        val steam = game(Library.SOURCE_STEAM, null)
        val app = HomeApp.LaunchableApp("Lost Crown", "com.ubisoft.poplc", "Main", null)
        val appEntry = LibraryEntry("android:x", Library.SOURCE_ANDROID, "My Lost Crown", null, null, installed = true, app = app)
        val entries = listOf(entry(steam, true), appEntry)
        assertEquals(appEntry, lastPlayedEntry(KustomFeed.Last(KustomFeed.appKey(app), "Lost Crown", 1), entries, listOf(steam)))
        assertEquals(appEntry, lastPlayedEntry(KustomFeed.Last(null, "My Lost Crown", null), entries, listOf(steam)))
        assertNull(lastPlayedEntry(KustomFeed.Last("app:gone/Main", "My Lost Crown", 1), entries, listOf(steam)))
    }
}
