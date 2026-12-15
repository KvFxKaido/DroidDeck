package com.droiddeck.launcher.ui

import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import com.droiddeck.launcher.TvOutput
import com.droiddeck.launcher.agent.AgentHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-port", application = android.app.Application::class)
class LabAgentReachTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val setting = state<Boolean?>(TvOutput::class.java, "setting")
    private val enabled = state<Boolean>(AgentPet::class.java, "enabled")
    private val allowed = state<Boolean>(AgentPet::class.java, "allowed")
    private val installed = state<Boolean>(AgentHost::class.java, "installed")
    private val restore = listOf(setting.keep(), enabled.keep(), allowed.keep(), installed.keep())
    private val companion = mutableStateOf(false)
    private var tv: Int? = null

    private fun <T> state(owner: Class<*>, name: String) = ReflectionHelpers.getStaticField<MutableState<T>>(owner, "$name\$delegate")
    private fun <T> MutableState<T>.keep(): () -> Unit = value.let { before -> { value = before } }

    @After fun clear() {
        CompanionQuit.clear()
        AgentPet.agentOnScreen = 0
        tv?.let { ShadowDisplayManager.removeDisplay(it) }
        restore.forEach { it() }
    }

    private fun dock() {
        setting.value = true
        val id = ShadowDisplayManager.addDisplay("w1920dp-h1080dp")
        tv = id
        shadowOf(app.getSystemService(DisplayManager::class.java).getDisplay(id)).setFlags(Display.FLAG_PRESENTATION)
        assertTrue(TvOutput.docked(app))
    }

    private fun pet(on: Boolean, mayFloat: Boolean = true) {
        enabled.value = on
        allowed.value = mayFloat
        installed.value = true
    }

    private fun render() {
        val model = DualPanelModel(listOf("steam", "games"), "steam", emptySet(), 0, null, "dark", 100, {}, {})
        compose.setContent {
            DroidDeckTheme {
                val context = LocalContext.current
                val dim = remember { PhoneDim(checkNotNull(context.findActivity())) }
                if (companion.value) ShelfCompanionPanel(model, null, dim) else DualPanelContent(model, dim)
            }
        }
    }

    private fun shows(button: Boolean, hint: Boolean) {
        for ((onCompanion, agent, float) in listOf(
            Triple(false, "dual-agent-chat", "dual-pet-float"), Triple(true, "companion-agent", "companion-pet-float"),
        )) {
            companion.value = onCompanion
            compose.waitForIdle()
            compose.onNodeWithTag(agent).run { if (button) assertIsDisplayed() else assertDoesNotExist() }
            compose.onNodeWithTag(float).run { if (hint) assertIsDisplayed() else assertDoesNotExist() }
        }
    }

    @Test fun aPetFloatingOnThePhoneNeedsNoButton() {
        dock()
        pet(on = true)
        render()
        shows(button = false, hint = false)
    }

    @Test fun theButtonStandsInWhileAnAgentPageHidesThePet() {
        dock()
        pet(on = true)
        render()
        AgentPet.agentOnScreen = 1
        shows(button = true, hint = false)
        AgentPet.agentOnScreen = 0
        shows(button = false, hint = false)
    }

    @Test fun aPetTurnedOffLeavesTheButtonWithoutAskingForThePermission() {
        dock()
        pet(on = false, mayFloat = false)
        render()
        shows(button = true, hint = false)
    }

    @Test fun aPetThatMayNotFloatLeavesTheButtonAndTheHint() {
        dock()
        pet(on = true, mayFloat = false)
        render()
        shows(button = true, hint = true)
    }

    @Test fun aPhoneWithoutATvShowsNeither() {
        setting.value = true
        pet(on = true, mayFloat = false)
        render()
        shows(button = false, hint = false)
    }

    private fun assertWhole(node: SemanticsNodeInteraction) {
        node.assertIsDisplayed()
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(checkNotNull(node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action)(results))
        val layout = results.single()
        val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue("${layout.layoutInput.text}: ${layout.size.width} of $needed", layout.size.width >= needed)
        assertEquals(1, layout.lineCount)
    }

    @Test fun everyChipAndTheClockFitAcrossAnUprightPhone() {
        dock()
        pet(on = true, mayFloat = false)
        CompanionQuit.launched(app, "example.game", "Game", game = true)
        companion.value = true
        render()
        for (tag in listOf("companion-quit", "companion-dim", "companion-pet-float", "companion-agent")) assertWhole(compose.onNodeWithTag(tag))
        assertWhole(compose.onNode(SemanticsMatcher("the clock") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("\\d{1,2}:\\d{2}.*").matches(it.text) }
        }))
    }
}
