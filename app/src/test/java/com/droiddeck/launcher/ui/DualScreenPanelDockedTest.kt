package com.droiddeck.launcher.ui

import android.app.ActivityManager
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.TvOutput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAppTask
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w640dp-h480dp-land", application = android.app.Application::class)
class DualScreenPanelDockedTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val setting = ReflectionHelpers.getStaticField<MutableState<Boolean?>>(TvOutput::class.java, "setting\$delegate")
    private val previous = setting.value
    private var tv: Int? = null

    @After fun clear() {
        CompanionQuit.clear()
        DualScreenPanel.hide()
        tv?.let { ShadowDisplayManager.removeDisplay(it) }
        setting.value = previous
    }

    private fun dock() {
        setting.value = true
        val id = ShadowDisplayManager.addDisplay("w1920dp-h1080dp")
        tv = id
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(id)
        shadowOf(display).setFlags(Display.FLAG_PRESENTATION)
        assertTrue(TvOutput.docked(app))
    }

    private fun showPanel(): ShadowAppTask {
        val task = ShadowAppTask.newInstance()
        shadowOf(task).setTaskInfo(ActivityManager.RecentTaskInfo().apply { taskId = 10 })
        shadowOf(app.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        DualScreenPanel.show(app, Display.DEFAULT_DISPLAY, 10)
        return shadowOf(task)
    }

    @Test fun aPanelTapDoesNotMoveAnOwnerThatHasNotYielded() {
        dock()
        val owner = showPanel()
        DualScreenPanel.bringOwnerToFront(app)
        assertFalse(owner.hasMovedToFront())
    }

    @Test fun aPanelTapDoesNotMoveAYieldedOwnerWithoutATv() {
        setting.value = true
        val owner = showPanel()
        DualScreenPanel.yieldTo(10, true)
        assertFalse(TvOutput.docked(app))
        DualScreenPanel.bringOwnerToFront(app)
        assertFalse(owner.hasMovedToFront())
    }

    private fun render(dimming: Boolean, onSelect: (String) -> Unit = {}) {
        CompanionQuit.launched(app, "example.video", "Video", game = false)
        assertEquals(false, CompanionQuit.app?.game)
        val model = DualPanelModel(listOf("steam", "games"), "steam", emptySet(), 0, null, "dark", 100, onSelect, {})
        compose.setContent {
            DroidDeckTheme {
                if (dimming) {
                    val context = LocalContext.current
                    DualPanelContent(model, remember { PhoneDim(checkNotNull(context.findActivity())) })
                } else DualPanelContent(model)
            }
        }
    }

    @Test fun aVideoAppGetsQuitAndDimOnThePhone() {
        dock()
        render(dimming = true)
        compose.onNodeWithTag("companion-quit").assertIsDisplayed()
        compose.onNodeWithTag("companion-dim").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w827dp-h374dp-land")
    fun theMusicBarFitsUnderTheGameAndLeavesTheTvAlone() {
        dock()
        val owner = showPanel()
        DualScreenPanel.yieldTo(10, true)
        val pressed = mutableListOf<String>()
        val music = Music(
            "Song (feat. A)", "Artist", true, 200_000, HomeApp.LaunchableApp("Player", "example.player", "Main", null), null, { 50_000 },
            { pressed += "toggle" }, { pressed += "previous" }, { pressed += "next" },
        )
        val running = mutableStateOf<String?>(null)
        val tile = CompanionTile("A Game With a Name Long Enough to Need a Second Line on the Phone", null, null, 1L, {}, {})
        compose.setContent {
            DroidDeckTheme {
                val model = DualPanelModel(listOf("steam", "games"), "steam", emptySet(), 0, running.value, "dark", 100, {}, {})
                ShelfCompanionPanel(model, tile, null, music)
            }
        }
        for (game in listOf(null, "Game")) {
            running.value = game
            compose.waitForIdle()
            compose.onNodeWithText("Song").assertIsDisplayed()
            compose.onNodeWithTag("companion-play").assertIsDisplayed().assertHeightIsEqualTo(56.dp)
            compose.onNodeWithTag("companion-tab-games").assertIsDisplayed()
        }
        compose.onNodeWithTag("companion-resume").assertIsDisplayed()
        for (label in listOf("Previous", "Pause", "Next")) compose.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
        compose.onNodeWithTag("phone-music-open").assertIsDisplayed().performClick()
        assertEquals(listOf("previous", "toggle", "next"), pressed)
        assertFalse(owner.hasMovedToFront())
    }

    @Test fun droidDecksOwnPlayerOpensItsPageOnTheTv() {
        dock()
        val owner = showPanel()
        DualScreenPanel.yieldTo(10, true)
        val opened = mutableListOf<String>()
        val model = DualPanelModel(listOf("steam"), "steam", emptySet(), 0, null, "dark", 100, { opened += it }, {})
        DualScreenPanel.openPlayer(app, model, Music("Song", null, true, 0, null, null, { 0 }, {}, {}, {}, own = true))
        assertEquals(listOf("soundtracks"), opened)
        assertTrue(owner.hasMovedToFront())
    }

    @Test
    @Config(qualifiers = "w827dp-h374dp-land")
    fun theMusicBarLeavesTheTabsTheirHeight() {
        dock()
        val keys = listOf("steam", "games", "stores", "downloads", "desktop", "android-apps", "settings", "updates", "storage")
        val music = Music("Song", "Artist", true, 200_000, null, null, { 0 }, {}, {}, {})
        compose.setContent {
            DroidDeckTheme { DualPanelContent(DualPanelModel(keys, "steam", emptySet(), 0, null, "dark", 100, {}, {}), null, music) }
        }
        compose.onNodeWithTag("phone-music").assertIsDisplayed()
        compose.onNodeWithTag("dual-agent-chat").assertIsDisplayed()
        for (key in keys) compose.onNodeWithTag("dual-rail-$key").assertIsDisplayed().assertHeightIsAtLeast(64.dp)
    }

    @Test fun quitStaysOfferedForAnAppLeftBehindTheFrontEnd() {
        dock()
        render(dimming = true)
        val video = CompanionQuit.app
        compose.runOnIdle { CompanionQuit.returned(app) }
        assertNull(CompanionQuit.app)
        assertEquals(video, CompanionQuit.behind)
        compose.onNodeWithTag("companion-quit").assertIsDisplayed()
        compose.runOnIdle { CompanionQuit.returned(app) }
        assertEquals(video, CompanionQuit.behind)
        CompanionQuit.launched(app, "example.other", "Other")
        assertNull(CompanionQuit.behind)
    }

    @Test fun leftoversAreOnlyTheAppsOwnProcesses() {
        val processes = "NAME\nexample.game\nexample.game:native\nexample.gameplus\ncom.example.game\n"
        assertEquals(listOf("example.game", "example.game:native"), CompanionQuit.leftovers(processes, "example.game"))
        assertEquals(emptyList<String>(), CompanionQuit.leftovers(processes, "example"))
    }

    @Test fun aPanelWithoutDimmingShowsNeitherPhoneControl() {
        dock()
        render(dimming = false)
        compose.onNodeWithTag("dual-rail-games").assertIsDisplayed()
        compose.onNodeWithTag("companion-quit").assertDoesNotExist()
        compose.onNodeWithTag("companion-dim").assertDoesNotExist()
    }

    @Test fun aTabSelectsItsPageBeforeBringingBackTheYieldedOwner() {
        dock()
        val owner = showPanel()
        DualScreenPanel.yieldTo(10, true)
        var selected: String? = null
        render(dimming = true) {
            assertFalse(owner.hasMovedToFront())
            selected = it
        }
        compose.onNodeWithTag("dual-rail-games").performClick()
        assertEquals("games", selected)
        assertTrue(owner.hasMovedToFront())
        assertNull(DualScreenPanel.focusTask(fromPanel = true))
    }
}
