package com.droiddeck.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeDockTest {
    @Test
    fun anUnsetDockIsTheFiveDroidDeckPages() {
        assertEquals(DockPrefs.DEFAULT, dockParse(null))
        assertEquals(listOf("page:games", "page:stores", "page:android-apps", "page:setup", "page:steam"), DockPrefs.DEFAULT)
    }

    @Test
    fun theLibraryCannotBeLostOrRemoved() {
        assertEquals(listOf("page:games", "app:com.android.chrome/.Main"), dockParse("app:com.android.chrome/.Main"))
        assertEquals(listOf("page:games"), dockRemove(listOf("page:games"), "page:games"))
    }

    @Test
    fun unknownAndDuplicateItemsAreDropped() {
        assertEquals(listOf("page:games", "page:steam"), dockParse("page:games\npage:nowhere\npage:steam\npage:steam\napp:broken\n"))
    }

    @Test
    fun appIdsRoundTrip() {
        val id = appDockId("com.android.vending", "com.android.vending.AssetBrowserActivity")
        assertEquals("com.android.vending" to "com.android.vending.AssetBrowserActivity", dockApp(id))
        assertNull(dockApp("page:games"))
        assertEquals("stores", dockPage("page:stores"))
    }

    @Test
    fun popoutAppsToggleAndParseCleanly() {
        val one = popoutToggle(emptyList(), "app:com.google.android.gm/.Main")
        val two = popoutToggle(one, "app:com.facebook.orca/.Main")
        assertEquals(listOf("app:com.google.android.gm/.Main", "app:com.facebook.orca/.Main"), two)
        assertEquals(listOf("app:com.facebook.orca/.Main"), popoutToggle(two, "app:com.google.android.gm/.Main"))
        assertEquals(two + "page:stores", popoutParse(two.joinToString("\n") + "\npage:stores\npage:nowhere\napp:com.facebook.orca/.Main\n"))
        assertEquals("droiddeck.dock/stores", pageIconApp("stores", "Stores").key)
    }

    @Test
    fun popoutMovesUseVisiblePositionsAndSurviveReload() {
        val saved = listOf("app:a/A", "app:missing/M", "page:agent", "page:desktop", "app:b/B")
        val visible = listOf("app:a/A", "page:desktop", "app:b/B")
        val moved = popoutMove(saved, "app:a/A", 2, visible)
        assertEquals(listOf("app:missing/M", "page:agent", "page:desktop", "app:b/B", "app:a/A"), moved)
        assertEquals(moved, popoutParse(moved.joinToString("\n")))
        val back = popoutMove(moved, "app:a/A", 1, visible)
        assertEquals(listOf("page:desktop", "app:a/A", "app:b/B"), back.filter { it in visible })
    }

    @Test
    fun invalidPopoutMovesLeaveTheListAlone() {
        val list = listOf("page:steam", "app:a/A")
        assertEquals(list, popoutMove(list, "page:steam", -1, list))
        assertEquals(list, popoutMove(list, "app:a/A", 2, list))
        assertEquals(list, popoutMove(list, "page:agent", 0, list))
        assertEquals(list, popoutMove(list, "app:a/A", 0, list.take(1)))
    }

    @Test
    fun addingTwiceKeepsOneAndMovingStaysInBounds() {
        val list = dockAdd(dockAdd(listOf("page:games"), "app:a/b"), "app:a/b")
        assertEquals(listOf("page:games", "app:a/b"), list)
        assertEquals(listOf("app:a/b", "page:games"), dockMove(list, "app:a/b", -1))
        assertEquals(list, dockMove(list, "app:a/b", 1))
        assertEquals(list, dockMove(list, "page:games", -1))
    }

    @Test
    fun devHarnessIsAKnownPageButNotInTheDefaultDock() {
        assertEquals(listOf("page:games", "page:agent"), dockParse("page:games\npage:agent"))
        assertEquals(listOf("page:agent"), popoutParse("page:agent"))
        assertEquals(false, "page:agent" in DockPrefs.DEFAULT)
    }

    @Test
    fun movingStepsOverHiddenItems() {
        val list = listOf("page:games", "page:agent", "app:a/b", "page:steam")
        val shown: (String) -> Boolean = { it != "page:agent" }
        assertEquals(listOf("app:a/b", "page:games", "page:agent", "page:steam"), dockMove(list, "app:a/b", -1, shown))
        assertEquals(listOf("page:agent", "app:a/b", "page:steam", "page:games"), dockMove(listOf("page:agent", "app:a/b", "page:games", "page:steam"), "page:games", 1, shown))
        assertEquals(listOf("page:agent", "page:games"), dockMove(listOf("page:agent", "page:games"), "page:games", -1, shown))
    }

    @Test
    fun dockAndGamesOwnDifferentXActions() {
        val x = android.view.KeyEvent.KEYCODE_BUTTON_X
        assertEquals(ShelfCommand.SHORTCUTS, shelfCommand(x, dock = true))
        assertEquals(ShelfCommand.SWITCH, shelfCommand(x, dock = false))
        for (dock in listOf(false, true)) {
            assertEquals(ShelfCommand.SETTINGS, shelfCommand(android.view.KeyEvent.KEYCODE_BUTTON_START, dock))
            assertNull(shelfCommand(android.view.KeyEvent.KEYCODE_BUTTON_Y, dock))
            assertNull(shelfCommand(android.view.KeyEvent.KEYCODE_BUTTON_A, dock))
        }
    }

    @Test
    fun enteringAMovedDockUsesLibraryAndItsVisibleNeighbour() {
        val slots = listOf("page:setup", DockPrefs.LIBRARY, "page:steam")
        val last = ShelfPosition(4, false)
        val library = last.copy(dock = DockPrefs.LIBRARY)
        assertEquals(library, last.move(ShelfCommand.DOWN, 5, slots))
        assertEquals(library, last.move(ShelfCommand.BACK, 5, slots))
        assertEquals(library, last.move(ShelfCommand.LEFT, 5, slots))
        assertEquals(last, library.move(ShelfCommand.UP, 5, slots))
        val steam = last.move(ShelfCommand.RIGHT, 5, slots)
        assertEquals("page:steam", steam.dock)
        assertEquals(steam, steam.move(ShelfCommand.RIGHT, 5, slots))
        assertEquals(last, steam.move(ShelfCommand.BACK, 5, slots))
        assertEquals(library, last.move(ShelfCommand.RIGHT, 5, slots.dropLast(1)))
        val empty = ShelfPosition(-1, false, DockPrefs.LIBRARY)
        assertEquals(empty, empty.move(ShelfCommand.BACK, 0, slots))
        assertEquals(empty, empty.move(ShelfCommand.UP, 0, slots))
    }
}
