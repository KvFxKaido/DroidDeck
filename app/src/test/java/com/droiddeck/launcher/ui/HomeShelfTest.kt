package com.droiddeck.launcher.ui

import android.view.KeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShelfTest {
    @Test
    fun bumpersGoRoundAndSkipWatchWithoutItsApp() {
        assertEquals(ShelfPage.GAMES, ShelfPage.DASHBOARD.turn(1, 3))
        assertEquals(ShelfPage.WATCH, ShelfPage.GAMES.turn(1, 3))
        assertEquals(ShelfPage.DASHBOARD, ShelfPage.WATCH.turn(1, 3))
        assertEquals(ShelfPage.WATCH, ShelfPage.DASHBOARD.turn(-1, 3))
        assertEquals(ShelfPage.GAMES, ShelfPage.GAMES.turn(1, 2))
        assertEquals(ShelfPage.DASHBOARD, ShelfPage.DASHBOARD.turn(-1, 2))
        assertEquals(ShelfPage.GAMES, WatchBumpers.target(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(ShelfPage.DASHBOARD, WatchBumpers.target(KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(null, WatchBumpers.target(KeyEvent.KEYCODE_BUTTON_A))
    }

    @Test
    fun watchPrefersSmartTubeThenYouTubesTvAppThenGoogleTv() {
        val smartTube = "app.smarttube.fdroid"
        val youtube = "com.google.android.youtube.tv"
        val googleTv = "com.google.android.videos"
        assertEquals(smartTube, watchPackage(listOf(googleTv, youtube, smartTube)))
        assertEquals(youtube, watchPackage(listOf(googleTv, youtube)))
        assertEquals(googleTv, watchPackage(listOf("com.google.android.youtube", googleTv)))
        assertEquals(null, watchPackage(listOf("com.google.android.youtube")))
    }

    @Test
    fun onlyTurningToWatchOpensItsApp() {
        assertEquals(true, opensWatch(ShelfPage.GAMES, ShelfPage.WATCH))
        assertEquals(false, opensWatch(null, ShelfPage.WATCH))
        assertEquals(false, opensWatch(ShelfPage.WATCH, ShelfPage.WATCH))
        assertEquals(false, opensWatch(ShelfPage.WATCH, ShelfPage.GAMES))
    }

    @Test
    fun touchHidesFocusUntilNavigationResumes() {
        val input = ShelfInput(showFocus = true)
        input.pointer(PointerEventType.Press, PointerType.Touch)
        input.key(KeyEvent.KEYCODE_VOLUME_UP)
        input.key(KeyEvent.KEYCODE_BACK)
        assertEquals(false, input.showFocus)
        val keys = listOf(
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER,
        )
        for (key in keys) {
            input.key(key)
            assertEquals(true, input.showFocus)
            input.pointer(PointerEventType.Press, PointerType.Touch)
            assertEquals(false, input.showFocus)
        }
    }

    @Test
    fun mouseMotionAndScrollHideControllerHintsWithoutWaitingForAClick() {
        val input = ShelfInput(showFocus = true)
        for (event in listOf(PointerEventType.Move, PointerEventType.Scroll, PointerEventType.Press)) {
            input.pointer(event, PointerType.Mouse)
            assertEquals(false, input.showFocus)
            input.key(KeyEvent.KEYCODE_BUTTON_L1)
            assertEquals(true, input.showFocus)
        }
    }

    @Test
    fun pointerBoundaryEventsDoNotOverrideControllerNavigation() {
        val input = ShelfInput(showFocus = true)
        input.pointer(PointerEventType.Enter, PointerType.Mouse)
        input.pointer(PointerEventType.Exit, PointerType.Mouse)
        input.pointer(PointerEventType.Release, PointerType.Touch)
        assertEquals(true, input.showFocus)
        input.pointer(PointerEventType.Press, PointerType.Stylus)
        assertEquals(false, input.showFocus)
    }

    @Test
    fun portraitDockFitsVisibleSlotsWithSideMargins() {
        assertEquals(71.6.dp, shelfDockStep(374.dp, 827.dp, 5))
        assertEquals(56.dp, shelfDockStep(352.dp, 720.dp, 6))
        assertEquals(86.dp, shelfDockStep(374.dp, 827.dp, 4))
    }

    @Test
    fun crowdedPortraitDocksKeepTouchTargetsAndLandscapeKeepsItsSpacing() {
        assertEquals(54.dp, shelfDockStep(360.dp, 720.dp, 10))
        assertEquals(86.dp, shelfDockStep(827.dp, 374.dp, 10))
        assertEquals(86.dp, shelfDockStep(374.dp, 827.dp, 0))
    }

    @Test fun theFirstPressOnARestingDashboardOnlyWakesIt() {
        val input = ShelfInput(true)
        input.rest()
        assertFalse(input.showFocus)
        assertNull(input.key(KeyEvent.KEYCODE_BUTTON_A))
        assertTrue(input.showFocus && input.woke)
        assertEquals(ShelfCue.CONFIRM, input.key(KeyEvent.KEYCODE_BUTTON_A))
        assertFalse(input.woke)
        input.rest()
        input.pointer(PointerEventType.Press, PointerType.Touch)
        input.key(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(input.woke)
    }

    @Test fun dashboardScalesForDistanceWithoutShrinkingCompactLayouts() {
        assertEquals(1f, dashboardScale(740f, 340f), 0.001f)
        assertEquals(1f, dashboardScale(1500f, 480f), 0.001f)
        assertEquals(2f, dashboardScale(2080f, 1200f), 0.001f)
        assertEquals(3f, dashboardScale(3200f, 1680f), 0.001f)
    }

    private fun entry(key: String, title: String) = LibraryEntry(key, "added", title, null, null, installed = true)

    @Test
    fun onlyFavoritesAreOnTheShelf() {
        val all = listOf(entry("a", "Alpha"), entry("b", "Bravo"), entry("c", "Charlie"))
        assertEquals(listOf("a", "c"), shelfEntries(all, setOf("a", "c")).map { it.key })
    }

    @Test
    fun shelfSortsByTitleIgnoringCasePunctuationAndThe() {
        val all = listOf(
            entry("1", "Metal Gear Solid V: Ground Zeroes"),
            entry("2", "Metal Gear Solid: Portable Ops Plus"),
            entry("3", "metroid Dread"),
            entry("4", "The Legend of Zelda"),
            entry("5", "MX vs. ATV Unleashed"),
            entry("6", "Kingdom Hearts"),
        )
        assertEquals(listOf("6", "4", "2", "1", "3", "5"), shelfEntries(all, all.map { it.key }.toSet()).map { it.key })
    }

    @Test
    fun installedOnlyShowsEveryInstalledEntryAndIgnoresFavorites() {
        val all = listOf(
            entry("a", "Alpha"),
            LibraryEntry("b", "epic", "Bravo", null, null, installed = false),
            entry("c", "Charlie"),
        )
        assertEquals(listOf("a", "c"), shelfEntries(all, setOf("b"), installedOnly = true).map { it.key })
    }

    @Test
    fun hiddenGamesStayOffTheShelfInBothModes() {
        val all = listOf(entry("a", "Alpha"), entry("b", "Beta"), entry("c", "Gamma"))
        val hidden: (LibraryEntry) -> Boolean = { it.key == "b" }
        assertEquals(listOf("a"), shelfEntries(all, setOf("a", "b"), hidden = hidden).map { it.key })
        assertEquals(listOf("a", "c"), shelfEntries(all, emptySet(), installedOnly = true, hidden = hidden).map { it.key })
    }

    @Test
    fun aFavoriteListedTwiceAppearsOnce() {
        val all = listOf(entry("a", "Alpha"), entry("a", "Alpha"))
        assertEquals(1, shelfEntries(all, setOf("a")).size)
    }

    @Test
    fun aFreshStartOpensTheShelfWhenItIsTheHomePage() {
        val shelf = com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_SHELF
        assertEquals(true, ShelfState.showingOnCreate(null, false, shelf, navigating = false))
        assertEquals(false, ShelfState.showingOnCreate(null, false, shelf, navigating = true))
        assertEquals(false, ShelfState.showingOnCreate(null, false, com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_STEAM, navigating = false))
    }

    @Test
    fun aRestartKeepsWhatTheShelfWasShowing() {
        val shelf = com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_SHELF
        assertEquals(false, ShelfState.showingOnCreate(false, false, shelf, navigating = false))
        assertEquals(true, ShelfState.showingOnCreate(true, false, com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_STEAM, navigating = false))
    }

    @Test
    fun returningFromTheShelfSurvivesAThrownAwayComposition() {
        ShelfState.showing = true
        ShelfState.leave("app:lib/androidrom:game.iso")
        assertEquals(false, ShelfState.showing)
        assertEquals("app:lib/androidrom:game.iso", ShelfState.takeReturn())
        assertEquals("app:lib/androidrom:game.iso", ShelfState.takeReturn())
        ShelfState.leave(null)
        assertEquals(null, ShelfState.takeReturn())
    }

    @Test
    fun componentsOpensItsOwnPageInsteadOfASection() {
        var opened = 0
        ShelfState.showing = true
        ShelfState.openTab("components") { opened++ }
        assertEquals(false, ShelfState.showing)
        assertEquals(null, ShelfState.takeReturn())
        assertEquals(1, opened)
    }

    @Test
    fun anotherTabIsTheSectionTheFrontEndReturnsTo() {
        var opened = 0
        ShelfState.showing = true
        ShelfState.openTab("games") { opened++ }
        assertEquals(false, ShelfState.showing)
        assertEquals("games", ShelfState.takeReturn())
        assertEquals(0, opened)
        ShelfState.leave(null)
    }

    @Test
    fun restoredSelectionWaitsForItsSourceUntilTheUserMoves() {
        val partial = listOf("a", "b")
        val all = partial + "rom"
        val loading = ShelfSelection(null, "rom").resolve(emptyList(), partial)
        assertEquals("a", loading.key)
        assertEquals(ShelfSelection("rom"), loading.resolve(partial, all))
        assertEquals(ShelfSelection("b"), ShelfSelection("b").resolve(partial, all))
    }

    @Test
    fun filtersAndRenamesPreferTheSameKeyThenItsNearestSurvivingNeighbour() {
        val previous = listOf("a", "b", "c", "d", "e")
        val selected = ShelfSelection("c")
        assertEquals(selected, selected.resolve(previous, previous.reversed()))
        assertEquals("d", selected.resolve(previous, listOf("b", "d")).key)
        assertEquals("b", selected.resolve(previous, listOf("b", "e")).key)
        assertEquals(null, selected.resolve(previous, emptyList()).key)
        assertEquals(selected, selected.resolve(previous, emptyList()).resolve(emptyList(), previous))
        assertEquals("x", selected.resolve(previous, listOf("x")).key)
    }

    @Test
    fun gridStepsWithinColumnsAndPreservesEveryRowAcrossViewSwitches() {
        val slots = DockPrefs.DEFAULT
        for (count in listOf(1, 2, 5, 301)) {
            for (index in 0 until count) {
                val grid = ShelfPosition(index, true)
                fun move(action: ShelfCommand) = grid.move(action, count, slots)
                assertEquals(ShelfPosition(index, false), move(ShelfCommand.BACK))
                assertEquals(grid, move(ShelfCommand.SWITCH).move(ShelfCommand.SWITCH, count, slots))
                assertEquals(if (index % 3 == 0) index else index - 1, move(ShelfCommand.UP).index)
                assertEquals(if (index % 3 == 2 || index == count - 1) index else index + 1, move(ShelfCommand.DOWN).index)
                assertEquals(if (index + 3 >= count) index else index + 3, move(ShelfCommand.RIGHT).index)
                assertEquals(if (index < 3) index else index - 3, move(ShelfCommand.LEFT).index)
            }
        }
    }

    @Test
    fun onlyDirectionsRepeatAndReleasesNeverRunCommands() {
        for (action in ShelfCommand.entries) {
            val repeats = action in listOf(ShelfCommand.LEFT, ShelfCommand.RIGHT, ShelfCommand.UP, ShelfCommand.DOWN)
            assertEquals(true, action.runOn(down = true, repeats = 0))
            assertEquals(repeats, action.runOn(down = true, repeats = 3))
            assertEquals(false, action.runOn(down = false, repeats = 0))
        }
    }

    @Test fun dashboardEditKeysDoNotLeakOrRepeat() {
        assertEquals(null, dashboardCommand(KeyEvent.KEYCODE_ESCAPE, false))
        assertEquals(ShelfCommand.BACK, dashboardCommand(KeyEvent.KEYCODE_ESCAPE, true))
        assertEquals(ShelfCommand.CONFIRM, dashboardCommand(KeyEvent.KEYCODE_ENTER, true))
        assertEquals(ShelfCommand.SETTINGS, dashboardCommand(KeyEvent.KEYCODE_BUTTON_Y, false))
        assertEquals(ShelfCommand.SWITCH, dashboardCommand(KeyEvent.KEYCODE_BUTTON_X, true))
        for (action in listOf(ShelfCommand.BACK, ShelfCommand.CONFIRM, ShelfCommand.SWITCH)) {
            assertEquals(false, action.runOn(true, 1))
            assertEquals(false, action.runOn(false, 0))
        }
    }
}
