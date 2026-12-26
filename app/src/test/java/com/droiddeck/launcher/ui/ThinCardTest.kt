package com.droiddeck.launcher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w411dp-h760dp-port-xxhdpi")
class ThinCardTest {
    @get:Rule val compose = createRobolectricComposeRule()

    private fun show(name: String, subtitle: String) = compose.setContent {
        Box(Modifier.size(320.dp, 280.dp)) { ThinCard("Now playing", name, subtitle, false, cover = { }) }
    }

    private fun layout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun words(text: String) = layout(text).let { result ->
        (0 until result.lineCount).map { text.substring(result.getLineStart(it), result.getLineEnd(it)).trim() }
    }

    @Test fun aSingleWordStaysOnOneLineInATallNarrowCard() {
        show("Activated", "Baby Money")
        assertEquals(listOf("ACTIVATED"), words("ACTIVATED"))
    }

    @Test fun theLineUnderTheNameShrinksInsteadOfBeingCut() {
        show("Activated", "Baby Money")
        assertFalse(layout("BABY MONEY").isLineEllipsized(0))
    }

    @Test fun aLongTitleBreaksOnlyBetweenWords() {
        show("Extraordinary Machine Uninterrupted", "Fiona Apple")
        val lines = words("EXTRAORDINARY MACHINE UNINTERRUPTED")
        assertFalse(layout("EXTRAORDINARY MACHINE UNINTERRUPTED").run { isLineEllipsized(lineCount - 1) })
        assertEquals("EXTRAORDINARY MACHINE UNINTERRUPTED", lines.joinToString(" "))
    }
}
