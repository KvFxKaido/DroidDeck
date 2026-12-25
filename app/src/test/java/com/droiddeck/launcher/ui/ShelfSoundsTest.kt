package com.droiddeck.launcher.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfSoundsTest {
    @Test fun initialPageAndSettlingAfterABumperAreSilent() {
        val cues = ShelfPageCues()
        assertNull(cues.turn(ShelfPage.DASHBOARD))
        assertEquals(ShelfCue.RIGHT, cues.turn(ShelfPage.GAMES))
        assertNull(cues.turn(ShelfPage.GAMES))
        assertEquals(ShelfCue.LEFT, cues.turn(ShelfPage.DASHBOARD))
        assertNull(cues.turn(ShelfPage.DASHBOARD))
    }

    @Test fun wrapAroundAndWatchBumpersFollowThePressedDirection() {
        val cues = ShelfPageCues()
        cues.turn(ShelfPage.DASHBOARD)
        assertEquals(ShelfCue.LEFT, cues.turn(ShelfPage.WATCH))
        assertNull(cues.turn(ShelfPage.GAMES))
        assertEquals(ShelfCue.LEFT, cues.turn(ShelfPage.GAMES, fromWatch = true))
        assertNull(cues.turn(ShelfPage.GAMES))
        assertEquals(ShelfCue.RIGHT, cues.turn(ShelfPage.WATCH))
        assertNull(cues.turn(ShelfPage.GAMES))
        assertEquals(ShelfCue.RIGHT, cues.turn(ShelfPage.DASHBOARD, fromWatch = true))
        assertNull(cues.turn(ShelfPage.DASHBOARD))
    }

    @Test fun onlyControllerMovementAndRealBackStepsMakeNavigationSounds() {
        assertEquals(ShelfCue.MOVE, stepCue(ShelfCommand.DOWN, changed = true))
        assertNull(stepCue(ShelfCommand.UP, changed = false))
        assertNull(stepCue(ShelfCommand.DOWN, changed = true, swipe = true))
        assertNull(stepCue(ShelfCommand.CONFIRM, changed = true))
        assertNull(stepCue(ShelfCommand.SWITCH, changed = true))
        assertEquals(ShelfCue.BACK, stepCue(ShelfCommand.BACK, changed = true))
        assertNull(stepCue(ShelfCommand.BACK, changed = false))
    }

    @Test fun aPressConfirmsOnceWithoutASelectionSound() {
        val input = ShelfInput(false)
        assertEquals(ShelfCue.CONFIRM, input.key(KeyEvent.KEYCODE_BUTTON_A))
        assertNull(input.focusArrived())
        assertNull(input.key(KeyEvent.KEYCODE_BUTTON_A, repeats = 1))
        assertNull(input.key(KeyEvent.KEYCODE_BUTTON_A, down = false))
        assertNull(input.key(KeyEvent.KEYCODE_BUTTON_B))
    }

    @Test fun menuMovementRequiresAFocusChangeDuringADirectionPress() {
        val input = ShelfInput(true)
        assertNull(input.focusArrived())
        assertNull(input.key(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(ShelfCue.MOVE, input.focusArrived())
        assertNull(input.focusArrived())
        input.key(KeyEvent.KEYCODE_DPAD_UP)
        input.key(KeyEvent.KEYCODE_DPAD_UP, down = false)
        assertNull(input.focusArrived())
        input.key(KeyEvent.KEYCODE_BUTTON_Y)
        assertNull(input.focusArrived())
    }
}
