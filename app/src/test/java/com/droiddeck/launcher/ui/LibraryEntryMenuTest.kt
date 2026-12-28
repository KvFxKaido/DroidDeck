package com.droiddeck.launcher.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.frontend.AndroidEmulators
import com.droiddeck.launcher.frontend.Library
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w640dp-h480dp-land", application = android.app.Application::class)
class LibraryEntryMenuTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val app = HomeApp.LaunchableApp("Original", "example.app", "Main", null)
    private val appEntry = LibraryEntry("android:example.app", "android", "Original", null, null, true, app)

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun show(title: String, onRemove: (() -> Unit)?) = compose.setContent {
        DroidDeckTheme {
            LibraryEntryDialog(title, favorite = false, onFavorite = {}, onArt = {}, onPerformance = null, hidden = false, onHide = {}, onRemove = onRemove) {}
        }
    }

    @Test fun onlyEntriesWithAPageOfTheirOwnOpenIt() {
        val rom = romEntries(listOf(AndroidEmulators.Game(AndroidEmulators.systems.first { it.id == "ps2" }, "GT4", File("/roms/ps2/gt4.iso"))))[0]
        val deckRom = Library.Rom("WipEout HD", File("/roms/ps3/w"), "/root/ROMs/w", "rpcs3")
        val deck = emulationEntries(emptyList(), emptySet(), listOf(Library.Emulator("rpcs3", "RPCS3", "ps3", "/opt/rpcs3", true, listOf(deckRom))))[0]
        for (e in listOf(appEntry, rom, deck)) assertEquals(LIB_DETAIL + e.key, e.detailKey)
        val steam = LibraryEntry("steam:1", Library.SOURCE_STEAM, "Game", null, null, installed = true)
        assertEquals("steam:1", steam.detailKey)
    }

    @Test fun aRenamedAppShowsItsNewNameAndCanBeRemoved() {
        val entry = renamedEntries(listOf(appEntry), mapOf(appEntry.key to "Renamed")).single()
        var removed = 0
        show(entry.title) { removed++ }
        compose.onNodeWithText("Renamed").assertIsDisplayed()
        compose.onNodeWithText("Original").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.library_remove)).performClick()
        assertEquals(1, removed)
    }

    @Test fun aRenamedRomKeepsItsNewNameInItsMenuAndItsModeHint() {
        val game = AndroidEmulators.Game(AndroidEmulators.systems.first { it.id == "ps2" }, "GT4", File("/roms/ps2/gt4.iso"))
        val entry = renamedEntries(romEntries(listOf(game)), mapOf(game.key to "Gran Turismo 4")).single()
        compose.setContent {
            DroidDeckTheme { RomGameDialog(entry.title, game, emptyList(), null, onPick = {}, onClear = {}, onSystemDefault = {}, onArt = {}) {} }
        }
        val app = RuntimeEnvironment.getApplication()
        compose.onNodeWithText(app.getString(R.string.library_rom_game_emulator, "Gran Turismo 4")).assertIsDisplayed()
        val emulator = AndroidEmulators.Installed(AndroidEmulators.recipes.first { it.system == "ps2" }, "example.ps2", "PS2")
        val target = modeTarget(entry, mapOf("ps2" to listOf(emulator)), emptyMap(), emptyMap())
        assertEquals(ModeTarget.App("example.ps2", "PS2", forRom = "Gran Turismo 4", game = game.key), target)
    }

    @Test fun gameSpaceIsOfferedOnlyWhereItsListCanBeRead() {
        val listed = androidx.compose.runtime.mutableStateOf<Boolean?>(null)
        var asked = 0
        compose.setContent {
            DroidDeckTheme {
                LibraryEntryDialog(
                    "Game", favorite = false, onFavorite = {}, onArt = {}, onPerformance = {}, hidden = false, onHide = {}, onRemove = {},
                    inGameSpace = listed.value, onGameSpace = { asked++ },
                ) {}
            }
        }
        compose.onNodeWithText(text(R.string.game_space_add)).assertDoesNotExist()
        listed.value = false
        compose.onNodeWithText(text(R.string.game_space_add)).performScrollTo().performClick()
        assertEquals(1, asked)
        listed.value = true
        compose.onNodeWithText(text(R.string.game_space_remove)).assertExists()
        compose.onNodeWithText(text(R.string.game_space_add)).assertDoesNotExist()
    }

    @Test fun anEntryThatIsFoundAutomaticallyOffersNoRemove() {
        show("GT4", onRemove = null)
        compose.onNodeWithText(text(R.string.common_hide)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.library_remove)).assertDoesNotExist()
    }
}
